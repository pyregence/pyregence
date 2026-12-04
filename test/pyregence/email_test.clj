(ns pyregence.email-test
  "What the mail route sends, with the database and the mail server stubbed."
  (:require [clojure.test        :refer [deftest is use-fixtures]]
            [pyregence.email     :as email]
            [triangulum.config   :as config]
            [triangulum.database :as database]
            [triangulum.email    :as mail]))

(def ^:private address "someone@example.test")
(def ^:private mailed  (atom [])) ; each mail handed to the mail server, as [to subject]

(use-fixtures :each
  (fn [run]
    (reset! mailed [])
    (with-redefs [config/get-config         (fn [& _] nil)
                  database/call-sql         (fn [sql-fn & _]
                                              (when (= "get_user_name_by_email" sql-fn)
                                                [{:get_user_name_by_email "Someone"}]))
                  email/dispatch-off-thread (fn [thunk] (thunk)) ; the reset mail, sent inline
                  mail/send-mail            (fn [to _ _ subject & _]
                                              (swap! mailed conj [to subject])
                                              {:error :SUCCESS})]
      (run))))

(deftest the-mail-route-mails-no-2fa-code
  (is (= 400 (:status (email/send-email! {} address :2fa))))
  (is (empty? @mailed)))

(deftest the-mail-route-still-mails-its-other-kinds
  (doseq [kind [:reset :new-user :match-drop :invite]]
    (email/send-email! {} address kind {}))
  (is (= [[address "PyreCast Password Reset"]
          [address "Welcome to PyreCast!"]
          [address "Match Drop Update"]
          [address "You're Invited to Join PyreCast"]]
         @mailed)))
