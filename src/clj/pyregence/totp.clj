(ns pyregence.totp
  (:require [one-time.core  :as ot]
            [one-time.uri   :as uri])
  (:import [java.security SecureRandom]
           [java.util Date]))

(defn generate-secret
  "Generate a new TOTP secret key"
  []
  (ot/generate-secret-key))

(defn generate-totp-uri
  "Generate a TOTP URI for QR code generation.
  Returns a URI string like: otpauth://totp/PyreCast:user@example.com?secret=..."
  [user-email secret]
  (uri/totp-uri {:label "PyreCast"
                 :user user-email
                 :secret secret}))

(defn validate-totp-code
  "Validate a TOTP code against a secret.
  Returns true if valid, false otherwise."
  [secret code]
  (try
    (ot/is-valid-totp-token? (Long/parseLong code) secret)
    (catch NumberFormatException _
      false)))

(def ^:private step-ms
  "How long each authenticator code lasts, as RFC 6238 and one-time default it."
  30000)

(defn code-step
  "The time step `code` is `secret`'s authenticator code for at `now-ms`, or nil when it is not."
  [secret code now-ms]
  (try
    (when (ot/is-valid-totp-token? (Long/parseLong code) secret {:date (Date. (long now-ms))})
      (quot now-ms step-ms))
    (catch NumberFormatException _
      nil)))

(defn generate-backup-codes
  "Generate n random backup codes.
  Each code is 8 characters, alphanumeric."
  [n]
  (let [chars    "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
        random   (SecureRandom.)
        gen-code (fn []
                   (->> (repeatedly 8 #(.charAt chars (.nextInt random (count chars))))
                        (apply str)))]
    (vec (repeatedly n gen-code))))

(defn get-current-totp-code
  "Get the current TOTP code for a secret (useful for testing)"
  [secret]
  (ot/get-totp-token secret))
