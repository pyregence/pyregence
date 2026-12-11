(ns pyregence.totp-test
  (:require [clojure.test :refer [deftest is]]
            [one-time.core :as ot]
            [pyregence.totp :as totp])
  (:import [java.util Date]))

(deftest a-code-belongs-to-the-time-step-it-was-made-for
  (let [secret "JBSWY3DPEHPK3PXP"
        now-ms 1764700815000
        code   (str (ot/get-totp-token secret {:date (Date. now-ms)}))]
    (is (= 58823360 (totp/code-step secret code now-ms)))))

(deftest a-code-belongs-to-no-other-time-step
  (let [secret    "JBSWY3DPEHPK3PXP"
        now-ms    1764700815000
        code      (str (ot/get-totp-token secret {:date (Date. now-ms)}))
        next-step (+ now-ms 30000)]
    (is (nil? (totp/code-step secret code next-step)))))

(deftest what-is-not-a-number-is-no-code
  (is (nil? (totp/code-step "JBSWY3DPEHPK3PXP" "wrong" 1764700815000))))
