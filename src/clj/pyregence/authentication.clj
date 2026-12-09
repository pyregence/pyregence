(ns pyregence.authentication
  (:require [clojure.string             :as str]
            [pyregence.clock            :as clock]
            [pyregence.email            :as email]
            [pyregence.marketplace      :as marketplace]
            [pyregence.sentry           :as sentry]
            [pyregence.session          :as session]
            [pyregence.session-cookie   :as session-cookie]
            [pyregence.session-ended    :as session-ended]
            [pyregence.throttle         :as throttle]
            [pyregence.totp             :as totp]
            [pyregence.utils            :refer [nil-on-error ->uuid]]
            [pyregence.validation       :as v]
            [ring.util.codec            :refer [form-encode]]
            [triangulum.config          :refer [get-config]]
            [triangulum.logging         :refer [log-str]]
            [triangulum.database        :refer [call-sql sql-primitive insert-rows!]]
            [triangulum.type-conversion :as tc]
            [triangulum.response        :refer [data-response]])
  (:import  [java.util Base64]
            [java.security SecureRandom]
            [java.text SimpleDateFormat]))

(defn- normalize-email
  "Lower-cases and trims an email so throttle lookups match the identity the
   DB authenticates against (verify_user_login uses lower_trim)."
  [email]
  (-> email str/lower-case str/trim))

;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;
;;; Helper Functions
;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;

(defn- create-session-from-user-data
  "Creates a session response from user data returned by SQL functions.
   This is the single source of truth for session structure."
  [user-data]
  (when user-data
    (let [now (clock/now)]
      (data-response "" {:session (merge {:match-drop-access?    (:match_drop_access user-data)
                                          :user-email            (:user_email user-data)
                                          :user-id               (:user_id user-data)
                                          :user-name             (:user_name user-data)
                                          :user-role             (:user_role user-data)
                                          :organization-id       (:organization_rid user-data)
                                          :org-membership-status (:org_membership_status user-data)
                                          :subscription-tier     (:subscription_tier user-data)
                                          :marketplace-status    (:marketplace_status user-data)
                                          :created-at            now
                                          :last-active           now}
                                         (get-config :app :client-keys))}))))

(defn- parse-user-settings
  "Safely parses user settings from EDN string, returning empty map on error."
  [settings-str]
  (or (nil-on-error
       (when settings-str
         (read-string settings-str)))
      {}))

(defn- get-user-settings
  "Retrieves and parses user settings."
  [user-id]
  (-> (call-sql "get_user_settings" user-id)
      first
      :settings
      parse-user-settings))

(defn- save-user-settings!
  "Saves user settings to the database."
  [user-id settings]
  (call-sql "update_user_settings" user-id (pr-str settings)))

(defn- generate-password
  ([] (generate-password 32))         ;; 32 bytes → 43-char Base64 password
  ([n-bytes]
   (let [bytes (byte-array n-bytes)
         _     (.nextBytes (SecureRandom.) bytes)]
     (.encodeToString (Base64/getEncoder) bytes))))

;; Signup-time field rules (email shape, password policy, name/org whitelists)
;; are single-sourced in the cljc `pyregence.validation` namespace so the
;; frontend renders the same conditions it will be held to. The steps below are
;; login-only: deliberately looser than the signup rules, because a check that
;; a *new* password must satisfy may not hold for a grandfathered account, and
;; login validation must never lock out an existing user.

(def ^:private login-email-steps
  "Login-time email checks: non-blank, bounded, and free of markup-capable
   characters (the XSS/injection guard) -- but no shape matching, so any
   address that ever managed to register can still authenticate."
  [v/required
   (v/max-length 254)
   (v/forbids #"[<>\"]" "angle brackets or double quotes")])

(def ^:private login-password-steps
  "Login-time password checks: presence and an upper bound only (a DoS guard,
   not a policy -- policy is enforced when passwords are *set*, not used)."
  [v/required
   (v/max-length 256)])

(defn- validate-login!
  "Validates login credentials, throwing a `pyregence.validation` exception
   whose data (every failed condition, in prose) is propagated to the client
   by `clj-handler`."
  [email password]
  (v/validate-all!
   [[:email    "Email"    login-email-steps    email]
    [:password "Password" login-password-steps password]]))

^:rct/test
(comment
  ;; Well-formed credentials pass through untouched (no lockout risk).
  (validate-login! "grandfathered@weird-but-real" "old password with spaces")
  ;=>> map?

  ;; Both fields' failures are collected into one exception, as data.
  (try (validate-login! "" "")
       (catch Exception e (:errors (ex-data e))))
  ;=> ["Email must not be blank" "Password must not be blank"]

  ;; Markup-capable characters are rejected and quoted back precisely.
  (try (validate-login! "<img src=x>@evil.com" "Fine password 1A")
       (catch Exception e (first (:errors (ex-data e)))))
  ;=> "Email must not contain angle brackets or double quotes (found: '<' '>')"
  )

;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;
;;; Authentication & Session Management
;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;

(defn- successful-login
  ([user] (successful-login user nil))
  ([{:keys [user_id user_email] :as user} request-session]
   (call-sql "set_users_last_login_date_to_now" user_id)
   (marketplace/complete-signup! request-session user_email)
   ;; A new login invalidates the user's prior sessions (single active session)
   (call-sql "set_user_session_invalidated_at" user_id (clock/now))
   (create-session-from-user-data user)))

(defn- owed-second-factor
  "The second factor account `user-id` uses, :totp or :email, or nil."
  [user-id]
  (#{:totp :email} (:two-factor (get-user-settings user-id))))

(defn- spend-authenticator-code!
  "Whether `code` is `user-id`'s authenticator code now and its time step was not spent yet. Spends
   it, so the same code is refused everywhere for the rest of its 30 seconds."
  [user-id secret code]
  (if-let [step (totp/code-step secret code (clock/now))]
    (sql-primitive (call-sql "spend_totp_step" user-id step))
    false))

^:rct/test
(comment
  ;; The same code is accepted once, and refused the second time.
  (let [user-id 24
        secret  "JBSWY3DPEHPK3PXP"
        _       (call-sql "delete_totp_setup" user-id)
        _       (call-sql "create_totp_setup" user-id secret)
        _       (call-sql "mark_totp_verified" user-id)
        code    (str (totp/get-current-totp-code secret))]
    [(spend-authenticator-code! user-id secret code)
     (spend-authenticator-code! user-id secret code)])
  ;=> [true false]
  )

(defn- second-factor-user
  "The user, when `code` holds up against whichever second factor they configured, else nil."
  [{:keys [user-id user-email]} code]
  (case (owed-second-factor user-id)
    :totp  (when-let [{:keys [secret] :as user} (first (call-sql "get_user_with_totp" user-id))]
             (when (or (spend-authenticator-code! user-id secret code)
                       (sql-primitive (call-sql "use_backup_code" {:log? false} user-id code)))
               user))
    :email (first (call-sql "verify_user_2fa" {:log? false} user-email code))
    nil))

(defn- last-password-set-ms [user-id]
  (sql-primitive (call-sql "get_password_set_ms" user-id)))

(defn- password-changed?
  "Whether `user-id`'s password changed since the one a session marker was made against."
  [{:keys [user-id password-set-ms]}]
  (not= password-set-ms (last-password-set-ms user-id)))

(defn- check-code
  "Spends a try from `user`'s code budget, then answers 429 once it is gone, 403 for a wrong code, or
   what `on-pass` makes of the verified user. Every rejection answers alike, so the response says
   nothing about how the account is set up."
  [{:keys [user-id] :as user} code on-pass]
  (if (throttle/over-budget? (throttle/spend! [:2fa user-id]))
    (data-response "Too many attempts" {:status 429})
    (if-let [verified (second-factor-user user code)]
      (do (throttle/forgive! [:2fa user-id])
          (on-pass verified))
      (data-response "Invalid code" {:status 403}))))

(defn- mail-code!
  "Mails a 2FA code and says whether it went. A failure is only logged, since the page can resend."
  [user-email]
  (try (not= 400 (:status (email/send-2fa-code user-email)))
       (catch Exception e
         (sentry/report-exception! e)
         (log-str "Sending the 2FA code failed: " (ex-message e))
         false)))

(defn- code-mailed
  "Mails `user-email` a code and answers whether it went, so the page can offer it again."
  [user-email]
  (let [sent? (mail-code! user-email)]
    (data-response {:sent? sent?} {:status (if sent? 200 502)})))

(defn- await-second-factor!
  "Marks `session` as waiting, from `now`, for `user`'s second factor, mailing the code for :email."
  [session {:keys [user_id user_email] :as user} method now]
  ;; Read before the slow send, so a reset meanwhile still ends this login.
  (let [password-set-ms (last-password-set-ms user_id)]
    (when (= :email method) (mail-code! user_email))
    (session/awaiting-2fa session user password-set-ms now)))

(defn- second-factor-url [user-email method]
  (str "/verify-2fa?email=" (form-encode user-email) "&method=" (name method)))

(defn- log-in-or-await-second-factor
  "Logs `user` in, or answers with the code page's path when a second factor is owed."
  [session user now]
  (if-let [method (owed-second-factor (:user_id user))]
    (data-response {:second-factor-url (second-factor-url (:user_email user) method)}
                   {:session (await-second-factor! session user method now)})
    (successful-login user session)))

(defn log-in
  "Authenticates user and determines 2FA requirements.

   Throws a `pyregence.validation` exception (rendered to the client as a 400
   with `{:message ... :errors [...]}` by `clj-handler`) when the submitted
   credentials are malformed; see `validate-login!` for what that means."
  [session email password]
  (validate-login! email password)
  (let [normalized-email (normalize-email email)]
    (if (throttle/over-budget? (throttle/spend! [:password normalized-email]))
      (data-response "Too many attempts" {:status 429})
      (if-let [user (first (call-sql "verify_user_login" {:log? false} email password))]
        (do
          (throttle/forgive! [:password normalized-email])
          (log-in-or-await-second-factor session user (clock/now)))
        (data-response "Invalid login credentials" {:status 403})))))

(defn marketplace-sso-login
  "Marketplace SSO entry point. Validates JWT, auto-logs in or redirects to 2FA.
  Falls back to /login on error or unknown user."
  [request]
  (try
    (if-let [{:keys [user session]} (marketplace/sso-login request)]
      (if-let [method (owed-second-factor (:user_id user))]
        {:status  302
         :headers {"Location" (second-factor-url (:user_email user) method)}
         :session (await-second-factor! session user method (clock/now))}
        (assoc (successful-login user session) :status 302 :headers {"Location" "/"}))
      {:status  302
       :headers {"Location" "/login?marketplace=1"}})
    (catch Exception e
      (sentry/report-exception! e)
      (log-str "Marketplace SSO login error: " (.getMessage e))
      {:status  302
       :headers {"Location" "/login?marketplace=1"}})))

^:rct/test
(comment
  ;; Test invalid credentials
  (log-in nil "invalid@example.com" "wrongpass")
  ;=>> {:status 403}

  ;; Test valid login without 2FA
  (do
    (save-user-settings! 2 {})
    (log-in nil "user@pyr.dev" "user"))
  ;=>> {:status 200 :session some?}

  ;; Test login with TOTP 2FA
  (log-in nil "totp-2fa@pyr.dev" "totp2fa")
  ;=>> {:status 200 :body string?}
  )

;; Integration test: sends a real 2FA code via SMTP, so it is intentionally
;; left out of the automated rct suite (no ^:rct/test metadata). Run manually.
(comment
  ;; Test login with email 2FA
  (log-in nil "email-2fa@pyr.dev" "email2fa")
  ;=>> {:status 200 :body string?}
  )

(defn log-out
  "Logs the user out: invalidates all of their sessions server-side,
   clears the session cookie, and asks the browser to drop client-side state."
  [{:keys [user-id]}]
  (when user-id
    (call-sql "set_user_session_invalidated_at" user-id (clock/now)))
  ;; Re-seal an empty session and expire it: overwrite and deletion are both deliberate.
  (-> (data-response "")
      (session-cookie/expire)
      (assoc-in [:headers "Clear-Site-Data"] "\"cache\", \"cookies\", \"storage\"")))

^:rct/test
(comment
  ;; Logout drops the cookie (:session nil), sends Clear-Site-Data, and stamps the cutoff at now
  ;; for that user. A zero or stale stamp would silently stop invalidating anything.
  (let [calls  (atom [])
        before (System/currentTimeMillis)]
    (with-redefs [call-sql (fn [& args] (swap! calls conj (vec args)) nil)]
      (let [resp       (log-out {:user-id 7})
            [f uid ts] (first @calls)]
        [(contains? resp :session)
         (:session resp)
         (:session-cookie-attrs resp)
         (get-in resp [:headers "Clear-Site-Data"])
         f
         uid
         (>= ts before)])))
  ;=> [true nil {:max-age 0} "\"cache\", \"cookies\", \"storage\"" "set_user_session_invalidated_at" 7 true]

  ;; A guest logout still clears client state but writes nothing (no user-id).
  (let [calls (atom [])]
    (with-redefs [call-sql (fn [& args] (swap! calls conj (vec args)) nil)]
      (let [resp (log-out {})]
        [(get-in resp [:headers "Clear-Site-Data"]) (count @calls)])))
  ;=> ["\"cache\", \"cookies\", \"storage\"" 0]
  )

(defn- invalid-reset-link
  "410, unlike a wrong code's 403, so the page can say the link is gone."
  []
  (data-response "Invalid or expired reset token" {:status 410}))

(defn- same-email? [a b]
  (boolean (and a b (= (normalize-email a) (normalize-email b)))))

(defn- link-user
  "The user an emailed link names, while its token is valid."
  [email token]
  (when-let [{:keys [user_id user_email]}
             (first (call-sql "get_user_by_link_token" {:log? false} email token))]
    {:user-id user_id :user-email user_email}))

(defn- code-pending?
  "Whether a mailed code is waiting for `user-id`, so the page can show its entry box again."
  [user-id]
  (sql-primitive (call-sql "emailed_code_pending" user-id)))

(defn- clearance
  "What this session's passed second factor allows for a reset of `email`'s password, or nil once
   the password changed since."
  [session email now]
  (let [{:keys [user-email] :as cleared} (session/reset-clearance session now)]
    (when (and (same-email? email user-email) (not (password-changed? cleared)))
      cleared)))

(defn check-reset-link
  "Says what a reset link needs next: the code step for an account with a second factor, or the form.
   It changes nothing and mails nothing, since mail scanners open links too."
  [session email token]
  (let [{:keys [user-id] :as user} (link-user email token)]
    (cond
      (clearance session email (clock/now)) (data-response {:step :form})
      (nil? user)                           (invalid-reset-link)
      :else                                 (if-let [method (owed-second-factor user-id)]
                                              (data-response {:step   :code
                                                              :method method
                                                              :sent?  (and (= :email method) (code-pending? user-id))})
                                              (data-response {:step :form})))))

(defn send-reset-code
  "Mails an emailed-code account the code for this reset, when the user asks for it."
  [_ email token]
  (let [{:keys [user-id user-email] :as user} (link-user email token)]
    (if (and user (= :email (owed-second-factor user-id)))
      (code-mailed user-email)
      (invalid-reset-link))))

(defn verify-reset-code
  "Checks the second factor for a reset. When it holds up, this session may set the new password once,
   while the password is still the one the code was entered against."
  [session email token code]
  (if-let [{:keys [user-id] :as user} (link-user email token)]
    (let [password-set-ms (last-password-set-ms user-id)]
      (check-code user code
                  (fn [_]
                    (data-response {:step :form}
                                   {:session (session/cleared-for-reset session user password-set-ms (clock/now))}))))
    (invalid-reset-link)))

(defn- log-in-after-reset
  "Logs in the user whose new password `rows` show saved, or refuses the link when none was."
  [session email rows]
  (if-let [user (first rows)]
    (do (throttle/forgive! [:password (normalize-email email)])
        (successful-login user session))
    (invalid-reset-link)))

(defn set-user-password
  "Sets a new password from a reset link and logs the user in. An account with a second factor sets it
   only after its code passed in this session, and only once.

   Throws a `pyregence.validation` exception carrying every violated policy
   condition when the new password is unacceptable; `clj-handler` propagates
   it to the client as data."
  [session email password token]
  (v/normalize-password password)
  (if-let [{:keys [user-id password-set-ms]} (clearance session email (clock/now))]
    (log-in-after-reset session email
                        (call-sql "set_user_password_by_id" {:log? false} user-id password password-set-ms))
    (if-let [user-id (:user-id (link-user email token))]
      (if (owed-second-factor user-id)
        (data-response "Code required" {:status 403})
        (log-in-after-reset session email (call-sql "set_user_password" {:log? false} email password token)))
      (invalid-reset-link))))

(defn verify-user-email
  "Verifies the user's email with the emailed token, then logs them in or asks for the second
   factor."
  [session email token]
  (if-let [user (first (call-sql "verify_user_email" {:log? false} email token))]
    (log-in-or-await-second-factor session user (clock/now))
    (data-response "Invalid or expired verification token" {:status 403})))

^:rct/test
(comment
  ;; An authenticator account: the password changes only after the code passes, and only once.
  (let [user-id  24
        email    "totp-2fa@pyr.dev"
        secret   "JBSWY3DPEHPK3PXP"
        original (:settings (first (call-sql "get_user_settings" user-id)))
        old-ok?  #(some? (first (call-sql "verify_user_login" email "totp2fa")))]
    (call-sql "update_user_settings" user-id (pr-str {:timezone :utc :two-factor :totp}))
    (call-sql "delete_totp_setup" user-id)
    (call-sql "create_totp_setup" user-id secret)
    (call-sql "mark_totp_verified" user-id)
    (call-sql "set_verification_token" email "rct-reset" nil)
    (try
      (let [opened  (check-reset-link {} email "rct-reset")
            blocked (set-user-password {} email "New password 1A" "rct-reset")
            kept?   (old-ok?)
            cleared (:session (verify-reset-code {} email "rct-reset" (str (totp/get-current-totp-code secret))))
            done    (set-user-password cleared email "New password 1A" "rct-reset")
            replay  (set-user-password cleared email "Other password 2B" "rct-reset")
            again   (call-sql "set_user_password_by_id" {:log? false} user-id "Other password 2B"
                              (get-in cleared [:reset-cleared :password-set-ms]))]
        [(:body opened) (:status blocked) kept? (:status done) (some? (get-in done [:session :user-id]))
         (:status replay) (count again)])
      (finally
        (call-sql "set_verification_token" email "rct-restore" nil)
        (call-sql "set_user_password" email "totp2fa" "rct-restore")
        (call-sql "update_user_settings" user-id original))))
  ;=> ["{:step :code, :method :totp, :sent? false}" 403 true 200 true 410 0]

  ;; An emailed-code account gets its code only when it asks. The link stays as it was, so another
  ;; browser opens it at the code entry and finishes the reset there.
  (let [user-id  23
        email    "email-2fa@pyr.dev"
        original (:settings (first (call-sql "get_user_settings" user-id)))
        printed  (atom "")]
    (call-sql "update_user_settings" user-id (pr-str {:timezone :utc :two-factor :email}))
    (call-sql "set_verification_token" email "rct-reset" nil)
    (try
      (let [opened  (check-reset-link {} email "rct-reset")
            _       (with-redefs [email/send-2fa-code (fn [to] (reset! printed (with-out-str (email/mock-send-2fa-code to))))]
                      (send-reset-code {} email "rct-reset"))
            other   (check-reset-link {} email "rct-reset")
            code    (second (re-find #"2FA CODE for .* : (\d+)" @printed))
            cleared (:session (verify-reset-code {} email "rct-reset" code))
            done    (set-user-password cleared email "New password 1A" "rct-reset")]
        [(:body opened) (:body other) (:status done) (some? (get-in done [:session :user-id]))])
      (finally
        (call-sql "set_verification_token" email "rct-restore" nil)
        (call-sql "set_user_password" email "email2fa" "rct-restore")
        (call-sql "update_user_settings" user-id original))))
  ;=> ["{:step :code, :method :email, :sent? false}" "{:step :code, :method :email, :sent? true}" 200 true]

  ;; A login's emailed code leaves a pending reset link alone.
  (let [user-id  23
        email    "email-2fa@pyr.dev"
        original (:settings (first (call-sql "get_user_settings" user-id)))]
    (call-sql "update_user_settings" user-id (pr-str {:timezone :utc :two-factor :email}))
    (call-sql "set_verification_token" email "rct-reset" nil)
    (try
      (with-redefs [email/send-2fa-code (fn [to] (with-out-str (email/mock-send-2fa-code to)))]
        (log-in {} email "email2fa"))
      (:status (check-reset-link {} email "rct-reset"))
      (finally
        (call-sql "set_emailed_code" email nil nil)
        (call-sql "set_verification_token" email nil nil)
        (call-sql "update_user_settings" user-id original))))
  ;=> 200

  ;; A wrong link is refused before anything about the account shows.
  (check-reset-link {} "totp-2fa@pyr.dev" "not-a-token")
  ;=>> {:status 410}

  ;; A token with an expiry, as emailed codes were once stored, is not a link, so no link route takes it.
  (do (call-sql "set_verification_token" "user@pyr.dev" "123456"
                (java.sql.Timestamp. (+ (System/currentTimeMillis) 600000)))
      (try [(:status (check-reset-link {} "user@pyr.dev" "123456"))
            (:status (verify-reset-code {} "user@pyr.dev" "123456" "000000"))
            (:status (set-user-password {} "user@pyr.dev" "New password 1A" "123456"))
            (:status (verify-user-email {} "user@pyr.dev" "123456"))
            (count (call-sql "set_user_password" {:log? false} "user@pyr.dev" "New password 1A" "123456"))]
           (finally (call-sql "set_verification_token" "user@pyr.dev" "rct-restore" nil)
                    (call-sql "set_user_password" "user@pyr.dev" "user" "rct-restore"))))
  ;=> [410 410 410 403 0]

  ;; A real verification link still verifies and logs in.
  (do (call-sql "set_verification_token" "user@pyr.dev" "rct-verify" nil)
      (verify-user-email {} "user@pyr.dev" "rct-verify"))
  ;=>> {:status 200 :session some?}
  )

;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;
;;; 2FA Core Functions
;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;

(defn- pending-login
  "Who the session's marker awaits a code from, or nil without a live marker or once their password
   changed since its password step."
  [session]
  (let [pending (session/pending-user session (clock/now))]
    (when (and pending (not (password-changed? pending)))
      pending)))

(defn verify-2fa
  "Verifies the second factor for whoever the session's marker names, then logs them in. A marker
   whose password changed since its password step counts as none.

   The `email` argument is ignored. The page still sends it and the marker decides who is verified."
  [session _email code]
  (if-let [{:keys [user-email] :as pending} (pending-login session)]
    (check-code pending code
                (fn [user]
                  ;; Cleared here, not at the password step, so a password alone can't lift the lockout.
                  (throttle/forgive! [:password (normalize-email user-email)])
                  (successful-login user session)))
    (data-response "Not authenticated" {:status 401})))

^:rct/test
(comment
  ;; Every way in leaves this marker when a code is owed, so each case mints it the same way.

  ;; No session, an anonymous one, and a marker past its fuse all answer alike: nobody to verify.
  (let [now   (clock/now)
        stale (update (session/awaiting-2fa {} {:user_id 24 :user_email "totp-2fa@pyr.dev"}
                                            (last-password-set-ms 24) now)
                      :pending-2fa assoc :expires-at now)]
    (mapv #(:status (verify-2fa % "totp-2fa@pyr.dev" "123456")) [nil {} stale]))
  ;=> [401 401 401]

  ;; A wrong code with a good marker is refused. Every rejection answers with this same body,
  ;; which says nothing about how the account is set up.
  (verify-2fa (session/awaiting-2fa {} {:user_id 24 :user_email "totp-2fa@pyr.dev"}
                                    (last-password-set-ms 24) (clock/now))
              "totp-2fa@pyr.dev"
              "wrong")
  ;=>> {:status 403 :body "\"Invalid code\""}

  ;; A valid TOTP code behind a marker still mints the session.
  (let [user-id           24
        original-settings (:settings (first (call-sql "get_user_settings" user-id)))
        _                 (call-sql "update_user_settings" user-id (pr-str {:timezone :utc :two-factor :totp}))
        _                 (call-sql "delete_totp_setup" user-id)
        _                 (call-sql "create_totp_setup" user-id "JBSWY3DPEHPK3PXP")
        _                 (call-sql "mark_totp_verified" user-id)
        secret            (:secret (first (call-sql "get_totp_setup" user-id)))
        marked            (session/awaiting-2fa {} {:user_id user-id :user_email "totp-2fa@pyr.dev"}
                                                (last-password-set-ms user-id) (clock/now))]
    (try
      (verify-2fa marked "totp-2fa@pyr.dev" (str (totp/get-current-totp-code secret)))
      (finally
        (call-sql "update_user_settings" user-id original-settings))))
  ;=>> {:status 200 :session some?}

  ;; So does a backup code.
  (let [user-id 24
        _       (call-sql "update_user_settings" user-id (pr-str {:timezone :utc :two-factor :totp}))
        _       (call-sql "delete_backup_codes" user-id)
        _       (call-sql "create_backup_codes" user-id (into-array ["TESTCODE"]))
        marked  (session/awaiting-2fa {} {:user_id user-id :user_email "totp-2fa@pyr.dev"}
                                      (last-password-set-ms user-id) (clock/now))]
    (try
      (verify-2fa marked "totp-2fa@pyr.dev" "TESTCODE")
      (finally
        (call-sql "delete_backup_codes" user-id))))
  ;=>> {:status 200 :session some?}

  ;; And so does an emailed code, on the account configured for that method.
  (let [_      (email/mock-send-2fa-code "email-2fa@pyr.dev")
        token  (with-out-str (email/mock-send-2fa-code "email-2fa@pyr.dev"))
        code   (second (re-find #"2FA CODE for .* : (\d+)" token))
        marked (session/awaiting-2fa {} {:user_id 23 :user_email "email-2fa@pyr.dev"}
                                     (last-password-set-ms 23) (clock/now))]
    (verify-2fa marked "email-2fa@pyr.dev" code))
  ;=>> {:status 200 :session some?}

  ;; An account with no second factor is refused exactly like a wrong code.
  (verify-2fa (session/awaiting-2fa {} {:user_id 2 :user_email "user@pyr.dev"}
                                    (last-password-set-ms 2) (clock/now))
              "user@pyr.dev"
              "123456")
  ;=>> {:status 403 :body "\"Invalid code\""}
  )

(defn send-2fa-code
  "Mails a code to whoever the session names: the login its marker awaits a mailed code from, or else
   its logged-in user. It takes no address, so nobody else can be mailed one. An ended login is told
   so here, since the gate leaves a :token route's session unread."
  [session]
  (let [{:keys [user-id user-email]} (pending-login session)]
    (cond
      (and user-id (= :email (owed-second-factor user-id)))
      (code-mailed user-email)

      (session/live? session)
      (code-mailed (:user-email session))

      (session/ended? session)
      (session-ended/refusal)

      :else
      (data-response "Not authenticated" {:status 401}))))

^:rct/test
(comment
  ;; A session that names nobody is mailed nothing.
  (mapv #(:status (send-2fa-code %)) [nil {}])
  ;=> [401 401]

  ;; The code a waiting login asks for is the one that finishes it.
  (let [printed (atom "")
        marked  (session/awaiting-2fa {} {:user_id 23 :user_email "email-2fa@pyr.dev"}
                                      (last-password-set-ms 23) (clock/now))
        asked   (with-redefs [email/send-2fa-code (fn [to] (reset! printed (with-out-str (email/mock-send-2fa-code to))))]
                  (send-2fa-code marked))
        code    (second (re-find #"2FA CODE for .* : (\d+)" @printed))]
    [(:status asked) (:status (verify-2fa marked "email-2fa@pyr.dev" code))])
  ;=> [200 200]
  )

;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;
;;; TOTP Management
;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;

(defn begin-totp-setup
  "Initiates TOTP setup for the authenticated user.
   Returns QR URI, secret, and backup codes for authenticator app setup."
  [{:keys [user-id user-email]}]
  (cond
    (nil? user-id)
    (data-response "Not authenticated" {:status 401})

    (sql-primitive (call-sql "has_verified_totp" user-id))
    (data-response "TOTP is already enabled for this account" {:status 400})

    :else
    (if-let [{:keys [secret verified]} (first (call-sql "get_totp_setup" user-id))]
      (when-not verified
        (let [existing-codes (call-sql "get_backup_codes" user-id)]
          (data-response {:backup-codes (mapv (fn [{:keys [code used]}]
                                                {:code code :used? used})
                                              existing-codes)
                          :qr-uri       (totp/generate-totp-uri user-email secret)
                          :resuming     true
                          :secret       secret})))

      (let [secret       (totp/generate-secret)
            backup-codes (totp/generate-backup-codes 10)]
        (call-sql "begin_totp_setup" {:log? false} user-id secret (into-array String backup-codes))
        (data-response {:backup-codes (mapv (fn [code] {:code code :used? false}) backup-codes)
                        :qr-uri       (totp/generate-totp-uri user-email secret)
                        :resuming     false
                        :secret       secret})))))

^:rct/test
(comment
  ;; Test unauthenticated access
  (begin-totp-setup {})
  ;=>> {:status 401}

  ;; Test user with already verified TOTP
  (begin-totp-setup {:user-id 24 :user-email "totp-2fa@pyr.dev"})
  ;=>> {:status 400}

  ;; First time setup returns all data needed
  (let [_ (call-sql "delete_totp_setup" 1) ; Clean any existing setup first
        response (begin-totp-setup {:user-id 1 :user-email "test@pyregence.com"})]
    (try
      (when (= 200 (:status response))
        (let [body (read-string (:body response))]
          [(set (keys body))
           (:resuming body)
           (= 10 (count (:backup-codes body)))]))
      (finally
        ;; Clean up
        (call-sql "delete_totp_setup" 1)
        (call-sql "delete_backup_codes" 1))))
  ;=> [#{:qr-uri :secret :backup-codes :resuming} false true]

  ;; Resuming returns same data structure
  (let [first-resp (begin-totp-setup {:user-id 1 :user-email "test@pyregence.com"})
        second-resp (begin-totp-setup {:user-id 1 :user-email "test@pyregence.com"})]
    (try
      (when (every? #(= 200 (:status %)) [first-resp second-resp])
        (let [first-body (read-string (:body first-resp))
              second-body (read-string (:body second-resp))]
          [(= (set (keys first-body)) (set (keys second-body)))
           (:resuming second-body)
           (= (:secret first-body) (:secret second-body))]))
      (finally
        ;; Clean up
        (call-sql "delete_totp_setup" 1)
        (call-sql "delete_backup_codes" 1)))))
  ;=> [true true true]

(defn complete-totp-setup
  "Completes TOTP setup by validating the provided code against the unverified setup."
  [{:keys [user-id]} code]
  (cond
    (nil? user-id)
    (data-response "Not authenticated" {:status 401})

    :else
    (if-let [{:keys [secret verified]} (first (call-sql "get_totp_setup" user-id))]
      (cond
        verified
        (data-response "TOTP is already verified" {:status 400})

        (not (spend-authenticator-code! user-id secret code))
        (data-response "Invalid verification code" {:status 400})

        :else
        (do
          (call-sql "mark_totp_verified" user-id)
          (save-user-settings! user-id
                               (assoc (get-user-settings user-id) :two-factor :totp))
          (data-response {:message "TOTP setup completed successfully"})))
      (data-response "No TOTP setup in progress" {:status 400}))))

^:rct/test
(comment
  ;; Test unauthenticated access
  (complete-totp-setup {} "123456")
  ;=>> {:status 401}

  ;; Test no TOTP setup exists
  (complete-totp-setup {:user-id 99} "123456")
  ;=>> {:status 400}

  ;; Test already verified TOTP
  (let [verified-user {:user-id 24}]
    (complete-totp-setup verified-user "123456"))
  ;=>> {:status 400}

  ;; Test invalid code
  (do
    (call-sql "delete_totp_setup" 1)
    (call-sql "create_totp_setup" 1 "TESTSECRET")
    (complete-totp-setup {:user-id 1} "wrong"))
  ;=>> {:status 400}

  ;; Test successful completion
  (do
    (call-sql "delete_totp_setup" 1)
    (call-sql "create_totp_setup" 1 "TESTSECRET")
    (let [valid-code (str (totp/get-current-totp-code "TESTSECRET"))]
      (complete-totp-setup {:user-id 1} valid-code))))
  ;=>> {:status 200}

(defn get-backup-codes
  "Returns the backup codes for the current user if TOTP is enabled."
  [{:keys [user-id]}]
  (cond
    (nil? user-id)
    (data-response "Not authenticated" {:status 401})

    (not (sql-primitive (call-sql "has_verified_totp" user-id)))
    (data-response {:backup-codes []})

    :else
    (->> (call-sql "get_backup_codes" user-id)
         (mapv (fn [{:keys [code used created_at]}]
                 {:code       code
                  :created-at created_at
                  :used?      used}))
         (hash-map :backup-codes)
         (data-response))))

^:rct/test
(comment
  ;; Test unauthenticated access
  (get-backup-codes {})
  ;=>> {:status 401, :body "\"Not authenticated\""}

  ;; Test user without TOTP
  (get-backup-codes {:user-id 2})
  ;=>> {:status 200, :body "{:backup-codes []}"}

  ;; Test user with TOTP
  (get-backup-codes {:user-id 24}))
  ;=>> {:status 200}

(defn regenerate-backup-codes
  "Regenerates backup codes for the current user. Requires current TOTP code or backup code for security."
  [{:keys [user-id]} code]
  (cond
    (nil? user-id)
    (data-response "Not authenticated" {:status 401})

    :else
    (if-let [{:keys [secret verified]} (first (call-sql "get_totp_setup" user-id))]
      (cond
        (not verified)
        (data-response "TOTP is not enabled for this account" {:status 400})

        (not (or (spend-authenticator-code! user-id secret code)
                 (sql-primitive (call-sql "use_backup_code" {:log? false} user-id code))))
        (data-response "Invalid code" {:status 403})

        :else
        (do
          (let [new-codes (totp/generate-backup-codes 10)]
            (call-sql "regenerate_backup_codes" {:log? false} user-id (into-array String new-codes))
            (data-response {:backup-codes (mapv (fn [code] {:code code :used? false}) new-codes)}))))
      (data-response "TOTP is not enabled for this account" {:status 400}))))

^:rct/test
(comment
  ;; Test unauthenticated access
  (regenerate-backup-codes {} "123456")
  ;=>> {:status 401, :body "\"Not authenticated\""}

  ;; Test TOTP not enabled
  (regenerate-backup-codes {:user-id 2} "123456")
  ;=>> {:status 400, :body "\"TOTP is not enabled for this account\""}

  ;; Test invalid TOTP code
  (regenerate-backup-codes {:user-id 24} "wrong")
  ;=>> {:status 403, :body "\"Invalid code\""}

  ;; Test successful regeneration
  (let [user-id 24
        _ (call-sql "update_user_settings" user-id (pr-str {:timezone :utc :two-factor :totp}))
        _ (call-sql "delete_totp_setup" user-id)
        _ (call-sql "create_totp_setup" user-id "JBSWY3DPEHPK3PXP")
        _ (call-sql "mark_totp_verified" user-id)
        secret (:secret (first (call-sql "get_totp_setup" user-id)))
        valid-code (str (totp/get-current-totp-code secret))
        response (regenerate-backup-codes {:user-id user-id} valid-code)]
    (when (= 200 (:status response))
      (count (:backup-codes (read-string (:body response))))))
  ;=> 10
  )

(defn enable-email-2fa
  "Enables email-based 2FA after verifying the provided code."
  [{:keys [user-id user-email]} code]
  (cond
    (not user-id)
    (data-response "Not authenticated" {:status 401})

    (not code)
    (data-response "Verification code required" {:status 400})

    :else
    (let [settings (get-user-settings user-id)]
      (cond
        (= :email (:two-factor settings))
        (data-response "Email 2FA is already enabled" {:status 400})

        (empty? (call-sql "verify_user_2fa" {:log? false} user-email code))
        (data-response "Invalid verification code" {:status 403})

        :else
        (do
          (when (= :totp (:two-factor settings))
            (call-sql "cleanup_totp_data" user-id))
          (save-user-settings! user-id (assoc settings :two-factor :email))
          (data-response {:message "Email 2FA has been enabled"}))))))

^:rct/test
(comment
  ;; Test not authenticated
  (enable-email-2fa {} "123456")
  ;=>> {:status 401}

  ;; Test no code provided
  (enable-email-2fa {:user-id 2 :user-email "user@pyr.dev"} nil)
  ;=>> {:status 400}

  ;; Test invalid code
  (do
    (save-user-settings! 2 {})
    (enable-email-2fa {:user-id 2 :user-email "user@pyr.dev"} "wrong"))
  ;=>> {:status 403}

  ;; Test already has email 2FA
  (let [user-id 2
        _ (save-user-settings! user-id {:timezone :utc :two-factor :email})
        result (enable-email-2fa {:user-id user-id :user-email "user@pyr.dev"} "123456")]
    (save-user-settings! user-id {})
    result))
  ;=>> {:status 400}

(defn- remove-totp
  "Removes TOTP authentication for the current user. Requires current TOTP code for security."
  [{:keys [user-id]} code]
  (cond
    (nil? user-id)
    (data-response "Not authenticated" {:status 401})

    :else
    (if-let [{:keys [secret verified]} (first (call-sql "get_totp_setup" user-id))]
      (cond
        (not verified)
        (data-response "TOTP is not enabled for this account" {:status 400})

        (not (or (spend-authenticator-code! user-id secret code)
                 (sql-primitive (call-sql "use_backup_code" {:log? false} user-id code))))
        (data-response "Invalid code" {:status 403})

        :else
        (do
          (call-sql "cleanup_totp_data" user-id)
          (let [settings (dissoc (get-user-settings user-id) :two-factor)]
            (save-user-settings! user-id settings))
          (data-response {:message "Two-Factor authentication has been disabled"})))
      (data-response "TOTP is not enabled for this account" {:status 400}))))

^:rct/test
(comment
  ;; Test unauthenticated access
  (remove-totp {} "123456")
  ;=>> {:status 401, :body "\"Not authenticated\""}

  ;; Test TOTP not enabled
  (remove-totp {:user-id 2} "123456")
  ;=>> {:status 400, :body "\"TOTP is not enabled for this account\""}

  ;; Test invalid TOTP code
  (remove-totp {:user-id 24} "wrong")
  ;=>> {:status 403, :body "\"Invalid code\""}

  ;; Test successful removal
  (let [user-id 24
        _ (call-sql "delete_totp_setup" user-id)
        _ (call-sql "create_totp_setup" user-id "JBSWY3DPEHPK3PXP")
        _ (call-sql "mark_totp_verified" user-id)
        secret (:secret (first (call-sql "get_totp_setup" user-id)))
        valid-code (str (totp/get-current-totp-code secret))]
    (remove-totp {:user-id user-id} valid-code))
  ;=>> {:status 200, :body "{:message \"Two-Factor authentication has been disabled\"}"}
  )



(defn disable-2fa
  "Disables any 2FA method for the current user after verification."
  [{:keys [user-id user-email]} code]
  (if-not user-id
    (data-response "Not authenticated" {:status 401})
    (let [settings   (get-user-settings user-id)
          two-factor (:two-factor settings)]
      (cond
        (nil? two-factor)
        (data-response "2FA is not enabled" {:status 400})

        (= two-factor :totp)
        (remove-totp {:user-id user-id} code)

        (= two-factor :email)
        (if (first (call-sql "verify_user_2fa" {:log? false} user-email code))
          (do
            (save-user-settings! user-id (dissoc settings :two-factor))
            (data-response {:message "Two-factor authentication has been disabled"}))
          (data-response "Invalid verification code" {:status 403}))

        :else
        (data-response "Unknown 2FA method" {:status 400})))))

^:rct/test
(comment
  (disable-2fa {} "123456")
  ;=>> {:status 401, :body "\"Not authenticated\""}

  (do
    (save-user-settings! 1 {})
    (disable-2fa {:user-id 1} "123456"))
  ;=>> {:status 400, :body "\"2FA is not enabled\""}

  (let [user-id 14]
    (save-user-settings! user-id {:two-factor :email})
    (disable-2fa {:user-id user-id :user-email "email-2fa@pyr.dev"} "wrong"))
  ;=>> {:status 403, :body "\"Invalid verification code\""}

  (let [user-id 14
        email "email-2fa@pyr.dev"
        _ (require '[pyregence.email :as email])
        output (with-out-str (email/mock-send-2fa-code email))
        code (second (re-find #"2FA CODE for .* : (\d+)" output))]
    (save-user-settings! user-id {:two-factor :email})
    (disable-2fa {:user-id user-id :user-email email} code)))
  ;=>> {:status 200, :body "{:message \"Two-factor authentication has been disabled\"}"}

;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;
;;; User Management
;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;


(defn- can-admin-org?
  "True when `user-id` may administer `org-id`: super_admin and account_manager any org,
   organization_admin only their own. A nil user-id is refused without a query, and a nil
   org-id is refused here because SQL lets an account_manager through for a NULL org."
  [user-id org-id]
  (boolean (and user-id org-id (sql-primitive (call-sql "can_admin_org" user-id org-id)))))

(defn add-new-user
  "Creates a new user account and optionally associates them with an organization.

  Arguments:
  - `session`: The current user's session (used to enforce authorization)
  - `email`, `user-name`, `password`: User credentials and display name
  - `org-name-or-opts` (optional): Either a string org-name for marketplace provisioning,
    or a map with :org-id / :org-name keys (for admin/REPL use)

  Behavior:
  - If `:org-id` is provided, the caller must be able to administer that org. This is
    settled first, so a refusal is a 403 with no account created.
  - A new user is created and persisted to the database, and an `:org-id` given places
    it in that org with the role of 'organization_member'.

  - If `:org-id` is not provided, the system falls back to automatic domain-based
    organization assignment.
    This associates the user with an organization that matches their email domain
    to the `email_domains` column. The user's assigned role is:
    - 'organization_member' if the organization has `auto_accept = true` (auto-approved)
    - 'member' if `auto_accept = false`
    The users membership status is
    - 'accepted' if `auto_accept = true`
    - 'pending' if `auto_accept = false`

  Returns:
  - A 200 OK response if the user was successfully created and optionally assigned
  - A 403 Forbidden response if the caller may not assign to `:org-id`, or if user
    creation fails

  Validation:
  - Email, name, password, and (when present) organization name are validated
    and normalized by `pyregence.validation`. Invalid input throws a single
    aggregate exception carrying *every* failed condition in prose;
    `clj-handler` propagates it to the client as a 400 with
    `{:message ... :errors [...]}` so signup can explain exactly why it failed.

  Security:
  - Assigning via `:org-id` is gated on `can_admin_org`, so a super_admin or
    account_manager may target any org and an organization_admin only their own.
  - The caller comes from a live session, so a timed-out or revoked one cannot assign."
  [session email user-name password & [org-name-or-opts]]

  (let [raw-org-name (cond (string? org-name-or-opts)             org-name-or-opts
                           (map? org-name-or-opts) (or (:org-name org-name-or-opts)
                                                       (get org-name-or-opts "org-name"))
                           :else                                  nil)
        org-id       (when (map? org-name-or-opts)
                       (or (:org-id org-name-or-opts)
                           (get org-name-or-opts "org-id")))
        {:keys [email user-name password org-name]
         :or   {user-name ""}}
        (v/validate-all!
         ;; :user-name and :org-name are validated only when non-blank (the name
         ;; is auto-derived from the email and may come back empty, e.g. ___@x.com),
         ;; so a signup is never rejected for a name the user never typed.
         (into []
               (concat
                [[:email "Email" v/email-steps email]]
                (when (and (string? user-name) (not (str/blank? user-name)))
                  [[:user-name "Name" v/user-name-steps user-name]])
                [[:password "Password" v/password-steps password]]
                (when (and (string? raw-org-name) (seq raw-org-name))
                  [[:org-name "Organization name" v/org-name-steps raw-org-name]]))))
        ;; org-name is nil unless a non-blank name was provided and validated above.
        ;; Public signup too, so this can't be liveness-gated at the route.
        caller-id    (when (session/live? session) (:user-id session))]
    ;; Settled before anything is written, so a refusal leaves no orphan account behind.
    (if (and org-id (not (can-admin-org? caller-id org-id)))
      (data-response "User does not have permission to assign users to this organization."
                     {:status 403})
      (let [default-settings (pr-str {:timezone :utc})
            new-user-id      (nil-on-error
                              (sql-primitive (call-sql "add_new_user"
                                                       {:log? false}
                                                       email
                                                       user-name
                                                       password
                                                       default-settings)))
            response
            (if-not new-user-id
              (data-response (str "Failed to create the new user with name " user-name " and email " email)
                             {:status 403})
              (do
                (throttle/forgive! [:password (normalize-email email)])
                (if org-id
                  (do
                    (call-sql "add_org_user" org-id new-user-id)
                    (data-response "User created and added to organization."))
                  (let [domain (re-find #"@{1}.+" email)]
                    (if (call-sql "auto_add_org_user" new-user-id domain)
                      (data-response "User created and added to an organization by email domain (when auto_add is true for that organization).")
                      (data-response "User created successfully but something went wrong when calling auto_add_org_user."
                                     {:status 403}))))))]
        ;; Stash org-name in session for marketplace provisioning
        (cond-> response
          (and new-user-id org-name (:marketplace-signup session))
          (assoc :session (assoc-in session [:marketplace-signup :org-name] org-name)))))))

^:rct/test
(comment
  ;; `cutoff` is the user's invalidation stamp, 0 = never logged out. Only `can_admin_org`
  ;; reaches the database: user 1 administers org 1, user 3 is an account_manager of no org.
  (let [now           (System/currentTimeMillis)
        real-call-sql call-sql
        sql-calls     (fn [session cutoff opts]
                        (let [calls (atom [])]
                          (with-redefs [call-sql (fn [sql & args]
                                                   (swap! calls conj sql)
                                                   (case sql
                                                     "add_new_user"                    [{:add_new_user 42}]
                                                     "get_user_session_invalidated_at" [{:get_user_session_invalidated_at cutoff}]
                                                     "can_admin_org"                   (apply real-call-sql sql args)
                                                     nil))]
                            (add-new-user session "a@b.com" "A" "Abcdefgh1234" opts)
                            (set @calls))))
        assigns-org?  (fn [& args] (contains? (apply sql-calls args) "add_org_user"))
        creates-user? (fn [& args] (contains? (apply sql-calls args) "add_new_user"))
        live          (fn [user-id role] {:user-id user-id :user-role role
                                          :created-at (- now 1000) :last-active now})
        admin         (live 1 "organization_admin")]
    [;; timed out, logged out, then live: assigning at all needs a live session
     [(assigns-org? (assoc admin :last-active (- now 1000000000)) 0 {:org-id 1})
      (assigns-org? admin now {:org-id 1})
      (assigns-org? admin 0 {:org-id 1})
      ;; org 2 is someone else's, and a session claiming super_admin does not change that
      (assigns-org? admin 0 {:org-id 2})
      (assigns-org? (live 1 "super_admin") 0 {:org-id 2})
      (assigns-org? (live 3 "account_manager") 0 {:org-id 2})
      ;; anonymous signup takes the email-domain path instead
      (assigns-org? {} 0 {})]
     ;; a refusal writes nothing, so the denied caller leaves no account behind
     [(creates-user? admin 0 {:org-id 2})
      (creates-user? admin 0 {:org-id 1})]])
  ;=> [[false false true false false true false] [false true]]
  )

(defn get-current-user-settings
  "Returns settings for the current user."
  [{:keys [user-id user-email]}]
  (if-let [user-info (first (call-sql "get_user_settings" user-id))]
    (data-response (assoc user-info :email user-email))
    (data-response "User not found" {:status 403})))

;; TODO hook into UI
(defn update-current-user-settings [session new-settings]
  (let [user-id (:user-id session)]
    (if (call-sql "update_user_settings" user-id new-settings)
      (data-response "User settings successfully updated.")
      (data-response "User settings were not able to be updated." {:status 403}))))

(defn update-own-user-name
  "Allows a logged-in user to update their own display name.

   The new name is held to the *same* shared whitelist as signup
   (`v/user-name-steps`, plus a non-blank gate) rather than a second, stricter
   rule -- so a name that was accepted at registration (e.g. digits, '.', ','
   in an auto-derived `alice.smith2`) can always be saved again. An invalid name
   throws a `pyregence.validation` exception that `clj-handler` renders as a 400
   with per-condition explanations."
  [session new-name]
  (if-let [user-id (:user-id session)]
    (let [{:keys [user-name]} (v/validate-all!
                               [[:user-name "Name" (cons v/required v/user-name-steps) new-name]])]
      (call-sql "update_user_name" user-id user-name)
      (data-response (str "User's name successfully updated to " user-name)))
    (data-response "" {:status 403})))


;;TODO ideally this would be handled by the database but we should at the very least have a cljc file
;;for the fe and be to share.
(defn- can-upgrade-role?
  "True if `from` role is greater then `to`"
  [from to]
  (let [role->n
        {"member"              0
         "organization_member" 1
         "organization_admin"  2
         "account_manager"     3
         "super_admin"         4}]
    (<= (role->n to) (role->n from))))

(defn update-users-status
  "Updates users status"
  [{:keys [user-id]} requested-status requested-org-name users-to-update]
  (call-sql "update_users_status_by_email" user-id requested-status requested-org-name
            (into-array String users-to-update))
  (data-response "success"))

(defn update-users-roles
  "Updates users roles"
  [{:keys [user-id user-role]} requested-role requested-org-name users-to-update]
  (if (can-upgrade-role? user-role requested-role)
    (do
      (call-sql "update_users_roles_by_email" user-id requested-role requested-org-name
                (into-array String users-to-update))
      (data-response "success"))
    ;; TODO what should this failure message be.
    (data-response "" {:status 400})))

;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;
;;; Access Control
;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;

(defn get-current-user-name-by-email
  [{:keys [user-email]}]
  (if-let [user-name (sql-primitive (call-sql "get_user_name_by_email" user-email))]
    (data-response {:user-name user-name})
    ;; TODO is there a better way to handle failure here, why pass an empty string?
    (data-response "" {:status 403})))

(defn get-user-match-drop-access [session]
  (let [{:keys [user-id match-drop-access?]} session]
    (if match-drop-access?
      (data-response (str "The user with an id of " user-id " has Match Drop access."))
      (let [response-msg (if (nil? user-id)
                           "There is no user logged in. Match Drop will remain disabled."
                           (str "The user with an id of " user-id " does not have Match Drop access."))]
        (data-response response-msg {:status 403})))))

;; TODO hook into UI
(defn update-current-user-match-drop-access [session match-drop-access?]
  (let [user-id (:user-id session)]
    (if (call-sql "update_user_match_drop_access" user-id match-drop-access?)
      (data-response (str "Match drop access updated to " match-drop-access?))
      (data-response "Match drop access was not able to be updated." {:status 403}))))

(defn update-user-match-drop-access
  "Allows an admin to grant or revoke Match Drop access for a user by their email."
  [_ email match-drop-access?]
  (if-let [user-id-to-update (sql-primitive (call-sql "get_user_id_by_email" email))]
    (do (call-sql "update_user_match_drop_access" user-id-to-update match-drop-access?)
        (data-response (str "Match Drop access for " email " updated to " match-drop-access?)))
    (data-response (str "There is no user with the email " email)
                   {:status 403})))

;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;
;;; Organization Management
;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;

(defn get-all-organizations
  "Returns the list of all organizations in the database."
  [_]
  (->> (call-sql "get_all_organizations")
       (mapv (fn [{:keys [org_uuid org_name org_unique_id geoserver_credentials email_domains subscription_tier auto_add auto_accept archived created_date archived_date number_of_customers]}]
               {:org-uuid              org_uuid
                :org-name              org_name
                :org-unique-id         org_unique_id
                :geoserver-credentials geoserver_credentials
                :email-domains         email_domains
                :subscription-tier     subscription_tier
                :auto-add?             auto_add
                :auto-accept?          auto_accept
                :archived?             archived
                :created-date          created_date
                :archived-date         archived_date
                :number-of-customers   number_of_customers}))
       (data-response)))

(defn- org-uuid->id
  "Resolves an organization's browser-facing public uuid to its internal integer
   PK, or nil for a malformed or unknown uuid (so callers can respond 403 without
   revealing existence). The sequential PK is never exposed to the browser
   (PYR1-1512 enumeration hardening)."
  [org-uuid]
  (when-let [uuid (->uuid org-uuid)]
    (sql-primitive (call-sql "get_organization_id_by_uuid" uuid))))

(defn add-org-users [{:keys [user-role organization-id]} org-uuid users]
  ;; org-uuid is the org's public handle, or nil to create unaffiliated users. A
  ;; provided handle must resolve to a real org; an unknown/malformed one is ignored.
  (let [org-id (some-> org-uuid org-uuid->id)]
    ;; Prevent none SA&AM from changing other orgs.
    (when (and (or (nil? org-uuid) org-id)
               (or (#{"super_admin" "account_manager"} user-role)
                   (= organization-id org-id)))
      (->>
       users
       (map (fn [{:keys [email role]}]
              {:email                 email
               :user_role             (tc/str->pg role "user_role")
               :org_membership_status (tc/str->pg (if org-id "accepted" "none") "org_membership_status")
               :organization_rid      org-id
               :name                  ""
               :password              (generate-password)
               :email_verified        false
               :match_drop_access     false
               :settings              "{:timezone :utc}"}))
       (insert-rows! "users"))
      ;; TODO ideally `send-invite-email!` wouldn't need to make an additional db call to get the user name
      ;; as we already know it's blank.
      ;; TODO `send-invite-email` probably doesn't need to return a data response.
      (let [organization-name (sql-primitive (call-sql "get_organization_name" org-id))]
        (doseq [{:keys [email]} users]
          (email/send-invite-email! email {:organization-name organization-name}))))))

(defn get-current-user-organization
  "Given the current user by session, returns the list of organizations that
   they belong to and are an admin or a member of."
  [session]
  (if-let [user-id (:user-id session)]
    (->> (call-sql "get_user_organization" user-id)
         (mapv (fn [{:keys [org_uuid org_name org_unique_id geoserver_credentials user_role email_domains auto_add auto_accept number_of_customers]}]
                 {:org-uuid              org_uuid
                  :org-name              org_name
                  :org-unique-id         org_unique_id
                  :geoserver-credentials geoserver_credentials
                  :role                  user_role
                  :email-domains         email_domains
                  :auto-add?             auto_add
                  :auto-accept?          auto_accept
                  :number-of-customers   number_of_customers}))
         (data-response))
    (data-response "No user is logged in." {:status 403})))

(defn get-org-member-users
  "Returns a vector of member users for the given org-uuid, if the user is an
   admin of the given org."
  ([session]
   ;;TODO passing nil here his hacky but its to support admin.cljs which was previously ignoring
   ;; the session and the new setting page which calls get-org-member-users correct with just the session
   ;; in the end will probably need to different api calls.
   (get-org-member-users session nil))
  ([{:keys [organization-id user-role]} org-uuid]
   ;; super_admins pass a target org's public uuid (resolved to its internal PK);
   ;; everyone else is scoped to their own session org.
   (->> (call-sql "get_org_member_users" (if (= user-role "super_admin")
                                           (org-uuid->id org-uuid)
                                           organization-id))
        (mapv (fn [{:keys [full_name email user_role org_membership_status]}]
                {:full-name         full_name
                 :email             email
                 :user-role         user_role
                 :membership-status org_membership_status}))
        (data-response))))

(defn get-orgs-with-system-assets
  [{:keys [user-id]}]
  (->> user-id
       (call-sql "get_orgs_with_system_assets")
       data-response))

(defn get-all-users
  "Returns a vector of all users in the DB."
  [_]
  (->> (call-sql "get_all_users")
       (mapv (fn [{:keys [email name settings match_drop_access email_verified
                          last_login_date user_role org_membership_status organization_name
                         created_at updated_at]}]
               {:email                 email
                :name                  name
                :settings              settings
                :match-drop-access     match_drop_access
                :email-verified        email_verified
                :last-login-date       last_login_date
                :user-role             user_role
                :org-membership-status org_membership_status
                :organization-name     organization_name
                :created-at            created_at
                :updated-at            updated_at}))
       (data-response)))

^:rct/test
(comment
  ;; --- No sequential user PK reaches the browser (PYR1-1512) ---
  ;; Seed data: user 1 (admin@pyr.dev) is organization_admin of org 1;
  ;; user 2 (user@pyr.dev) is a member of org 1.

  ;; get-all-users returns every user keyed by email and never exposes the
  ;; sequential user PK.
  (let [users (-> (get-all-users {}) :body read-string)]
    [(some #(contains? % :user-id) users)
     (contains? (set (map :email users)) "admin@pyr.dev")])
  ;=> [nil true]

  ;; get-org-member-users lists an org's members keyed by email, never the PK.
  (let [members (-> (get-org-member-users {:organization-id 1 :user-role "organization_admin"})
                    :body read-string)]
    [(some #(contains? % :user-id) members)
     (contains? (set (map :email members)) "user@pyr.dev")])
  ;=> [nil true]
  )

(defn get-password-set-date
  [{:keys [user-id]}]
  (let [row         (sql-primitive (call-sql "get_password_set_date" user-id))
        format-date (fn [sql-time]
                      (.format (SimpleDateFormat. "yyyy-MM-dd")
                               sql-time))]
    (data-response (when row (format-date row)))))

(defn get-psps-organizations
  "Returns the list of all organizations that have PSPS layers (currently denoted
   by the presence of a value in the `geoserver_credentials` column)."
  [_]
  (->> (call-sql "get_psps_organizations")
       (mapv #(:org_unique_id %))
       (data-response)))

(defn update-org-info [{:keys [user-id]} org-uuid org-name email-domains auto-add? auto-accept? number-of-customers]
  (let [org-id (org-uuid->id org-uuid)]
    (cond
      (not (nat-int? number-of-customers))
      (data-response "Number of customers must be positive." {:status 403})

      (not (can-admin-org? user-id org-id))
      (data-response "You are not authorized to manage this organization." {:status 403})

      :else
      (do (call-sql "update_org_info" org-id org-name email-domains auto-add? auto-accept? number-of-customers)
          (data-response "")))))

(defn delete-users
  [{:keys [user-email user-role]} users-to-delete]
  (if-not (= user-role "super_admin")
    (data-response "forbidden" {:status 403})
    (do
      (call-sql "delete_users" user-email (into-array String users-to-delete))
      (data-response ""))))

^:rct/test
(comment
  ;; --- IDOR guards (PYR1-1512) ---
  ;; Seed data: user 1 (admin@pyr.dev) is organization_admin of org 1;
  ;; user 2 (user@pyr.dev) is a member of org 1; user 3 (account_manager@pyr.dev)
  ;; is an account_manager with no org; user 12 is an admin/member of org 2.

  ;; org admin may manage their own org, not another. AM manages any, but not a missing one
  (can-admin-org? 1 1)
  ;=> true
  (can-admin-org? 1 2)
  ;=> false
  (can-admin-org? 3 2)
  ;=> true
  (can-admin-org? 3 nil)
  ;=> false

  ;; Org handlers take the org's public uuid, never the sequential PK. An unknown
  ;; org (here a non-existent uuid) yields a uniform 403 without revealing existence,
  ;; and a malformed (non-uuid) id is rejected the same way -- no 500 and no mutation,
  ;; even for an account_manager, whom the SQL alone would let through.
  (update-org-info {:user-id 1} "00000000-0000-0000-0000-000000000000" "Hacked" "@hack.com" false false 0)
  ;=>> {:status 403}

  (update-org-info {:user-id 3} "not-a-uuid" "Hacked" "@hack.com" false false 0)
  ;=>> {:status 403}
  )
