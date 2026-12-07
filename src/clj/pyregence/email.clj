(ns pyregence.email
  (:import java.util.UUID)
  (:require [clojure.string           :as str]
            [pyregence.email.messages :as messages]
            [pyregence.sentry         :as sentry]
            [triangulum.config        :refer [get-config]]
            [triangulum.database      :refer [call-sql sql-primitive]]
            [triangulum.email         :refer [send-mail]]
            [triangulum.logging       :refer [log-str]]
            [triangulum.response      :refer [data-response]]))

;; Helper to get security email config
(defn- get-security-email-config
  "Returns email config map for security emails, or nil if not configured."
  []
  (let [{:keys [security-host security-user security-pass
                security-tls security-port security-from]} (get-config :mail)]
    (when (and security-host security-user security-pass)
      (cond-> {:host security-host
               :user security-user
               :pass security-pass
               :tls  security-tls
               :port security-port}
        security-from (assoc :from security-from)))))

(defn- get-email-format
  "Returns the email format preference for a user.
   Checks user settings first, then system config, then defaults to :html"
  [user-email]
  (let [user-settings (when user-email
                        (try
                          (read-string
                           (or (sql-primitive
                                (call-sql "get_user_settings_by_email" user-email))
                               "{}"))
                          (catch Exception _ {})))]
    (or (:email-format user-settings)
        (get-config :pyregence.email/default-format)
        :html)))

;; Message generation functions are now in pyregence.email.messages namespace
;; using multimethod dispatch on format type (:text or :html)

(defn- generate-numeric-token
  "Generate a 6-digit numeric token for verification purposes"
  []
  (format "%06d" (rand-int 1000000)))

(def ^:private generic-reset-response
  "If that email address is registered with PyreCast, we will send you an email to reset your password.")

(defn- dispatch-off-thread
  "Runs `thunk` off-thread, logging failures."
  [thunk]
  (future
    (try (thunk)
         (catch Exception e
           (sentry/report-exception! e)
           (log-str "Background task failed: " (.getMessage e))))))

(defn- send-verification-email!
  "Send a verification email with a token. config-type is :security (password reset) or :support (new user).
   The :security path responds identically and sends off-thread, so it can't enumerate accounts."
  [email subject message-fn config-type]
  (let [security? (= config-type :security)
        user-name (sql-primitive (call-sql "get_user_name_by_email" email))
        send!     (fn []
                    (let [verification-token (str (UUID/randomUUID))
                          base-url           (get-config :triangulum.email/base-url)
                          fmt                (get-email-format email)
                          body               (message-fn fmt base-url email user-name verification-token)
                          ;; nil for non-security, so send-mail uses its default config
                          email-config       (when security? (get-security-email-config))
                          from-name          (if security? "PyreCast Security" "PyreCast Support")
                          result             (send-mail email nil from-name subject body fmt email-config)]
                      (call-sql "set_verification_token" {:log? false} email verification-token nil)
                      result))]
    (if security?
      (do (when user-name (dispatch-off-thread send!))
          (data-response generic-reset-response {:status 200}))
      (data-response email {:status (when-not (= :SUCCESS (:error (send!))) 400)}))))

^:rct/test
(comment
  ;; identical 200 + generic body whether or not the account exists (no enumeration).
  (let [reset-resp (fn [user-name]
                     (with-redefs [dispatch-off-thread (fn [thunk] (thunk)) ; run the send inline
                                   call-sql            (fn [_ & _] [{:get_user_name_by_email user-name}])
                                   get-email-format    (fn [_] :text)
                                   send-mail           (fn [& _] {:error :SUCCESS})]
                       (select-keys (send-verification-email! "probe@x" "Reset"
                                                              messages/password-reset-email :security)
                                    [:status :body])))
        resp       (reset-resp "Existing User")]
    [(= resp (reset-resp nil))
     (:status resp)
     (str/includes? (:body resp) generic-reset-response)])
  ;=> [true 200 true]
  )

(defn send-2fa-code
  "Sends a time-limited 2FA code to the user's email"
  [email]
  (let [user-name     (sql-primitive (call-sql "get_user_name_by_email" email))
        expiry-mins   (or (get-config ::verification-token-expiry-minutes) 15)
        token         (generate-numeric-token)
        expiry-ms     (* expiry-mins 60 1000) ;; Convert minutes to milliseconds
        current-time  (System/currentTimeMillis)
        expiration    (java.sql.Timestamp. (+ current-time expiry-ms))
        fmt           (get-email-format email)
        body          (messages/two-fa-email fmt email user-name token expiry-mins)
        email-config  (get-security-email-config)  ; Get security config
        ;; Call send-mail with security config
        result        (send-mail email nil "PyreCast Security" "PyreCast Login Verification Code" body fmt email-config)
        sent?         (= :SUCCESS (:error result))]
    ;; Only a code that went out replaces the last one, which a failed send would otherwise kill.
    (when sent? (call-sql "set_emailed_code" {:log? false} email token expiration))
    (data-response email {:status (when-not sent? 400)})))

(defn- send-match-drop-email! [email match-drop-args]
  (let [user-name (sql-primitive (call-sql "get_user_name_by_email" email))
        base-url  (get-config :triangulum.email/base-url)
        fmt       (get-email-format email)
        status    (:status match-drop-args)
        subject   (case status
                    :completed "Match Drop Ready"
                    :failed    "Match Drop Failed"
                    "Match Drop Update")
        body      (messages/match-drop-email fmt base-url email user-name
                                             (:match-job-unique-id match-drop-args)
                                             (:display-name match-drop-args)
                                             status)
        result    (send-mail email nil "PyreCast Support" subject body fmt)]
    (if (= :SUCCESS (:error result))
      (data-response "Match Drop email successfully sent.")
      (data-response "There was an issue sending the Match Drop email." {:status 400}))))

(defn send-invite-email!
  "Send invitation email to admin-created user."
  [email invite-args]
  (let [user-name (sql-primitive (call-sql "get_user_name_by_email" email))
        token     (str (UUID/randomUUID))
        base-url  (get-config :triangulum.email/base-url)
        fmt       (get-email-format email)
        org-name  (:organization-name invite-args)
        org       (some-> org-name (str/trim) (not-empty))
        subject   (if org
                    (str "You're Invited to Join " org " on PyreCast")
                    "You're Invited to Join PyreCast")
        body      (messages/invite-email fmt base-url email user-name token org)
        result    (send-mail email nil "PyreCast Support" subject body fmt)]
    (call-sql "set_verification_token" {:log? false} email token nil)
    (data-response email {:status (when-not (= :SUCCESS (:error result)) 400)})))

;; Testing version of send-2fa-code that just prints the code
(defn mock-send-2fa-code
  "For testing only: generates a 2FA code and stores it, but doesn't send an email"
  [email]
  (let [user-name     (sql-primitive (call-sql "get_user_name_by_email" email))
        expiry-mins   (or (get-config ::verification-token-expiry-minutes) 15)
        token         (generate-numeric-token)
        expiry-ms     (* expiry-mins 60 1000) ;; Convert minutes to milliseconds
        current-time  (System/currentTimeMillis)
        expiration    (java.sql.Timestamp. (+ current-time expiry-ms))
        ;; Generate test message using the messages namespace
        body          (messages/two-fa-email :text email user-name token expiry-mins)]

    (println "=====================================")
    (println "TESTING MODE: NO EMAIL SENT")
    (println "2FA CODE for" email ":" token)
    (println "Expires at:" expiration)
    (println "Code will expire in" expiry-mins "minutes (from config)")
    (println "Email body would be:")
    (println body)
    (println "=====================================")

    (call-sql "set_emailed_code" {:log? false} email token expiration)
    (data-response email)))

(defn send-email!
  "Send an email of the specified type to the user.
   Automatically selects HTML or text format based on user preferences.

   A 2FA code is not one of the types: `authentication/send-2fa-code` mails it to the session's own user."
  [_ email email-type & [match-drop-args]]
  (condp = email-type
    :reset      (send-verification-email! email
                                          "PyreCast Password Reset"
                                          messages/password-reset-email
                                          :security)
    :new-user   (send-verification-email! email
                                          "Welcome to PyreCast!"
                                          messages/welcome-email
                                          :support)
    :match-drop (send-match-drop-email! email match-drop-args)
    :invite     (send-invite-email! email match-drop-args)
    (data-response "Invalid email type. Options are `:reset`, `:new-user`, `:match-drop`, or `:invite`."
                   {:status 400})))
