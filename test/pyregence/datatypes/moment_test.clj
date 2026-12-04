(ns pyregence.datatypes.moment-test
  (:require [clojure.test               :refer [deftest is]]
            [pyregence.datatypes.moment :as moment]))

(deftest a-moment-written-in-iso-8601-is-the-moment-its-milliseconds-name
  (is (= (moment/->moment 1762448400000)
         (moment/from-iso-8601 "2025-11-06T17:00:00Z"))))

(deftest a-moment-written-with-milliseconds-is-the-same-moment
  (is (= (moment/from-iso-8601 "2025-11-06T17:00:00Z")
         (moment/from-iso-8601 "2025-11-06T17:00:00.000Z"))))

(deftest a-moment-starts-its-hour-at-the-hour
  (is (= (moment/from-iso-8601 "2025-11-06T17:00:00Z")
         (moment/start-of-hour (moment/from-iso-8601 "2025-11-06T17:42:13Z")))))

(deftest a-moment-hours-before-another-is-that-many-hours-earlier
  (is (= (moment/from-iso-8601 "2025-11-06T23:00:00Z")
         (moment/hours-before (moment/from-iso-8601 "2025-11-07T01:00:00Z") 2))))

(deftest a-moment-two-hours-old-is-no-older-than-two-hours
  (is (moment/no-older-than? (moment/from-iso-8601 "2025-11-06T15:00:00Z")
                             (moment/from-iso-8601 "2025-11-06T17:00:00Z")
                             (* 2 60 60 1000))))

(deftest a-moment-three-days-old-is-older-than-two-hours
  (is (not (moment/no-older-than? (moment/from-iso-8601 "2025-11-03T17:00:00Z")
                                  (moment/from-iso-8601 "2025-11-06T17:00:00Z")
                                  (* 2 60 60 1000)))))

(deftest a-moment-names-its-utc-calendar-date-and-time
  (let [a-moment (moment/from-iso-8601 "2025-11-06T07:05:00Z")]
    (is (= [2025 11 6 7 5]
           [(moment/utc-year a-moment)
            (moment/utc-month a-moment)
            (moment/utc-day a-moment)
            (moment/utc-hour a-moment)
            (moment/utc-minute a-moment)]))))

(deftest a-moment-writes-itself-in-iso-8601-as-it-was-read
  (is (= "2025-11-06T17:00:00Z"
         (moment/iso-8601 (moment/from-iso-8601 "2025-11-06T17:00:00Z")))))
