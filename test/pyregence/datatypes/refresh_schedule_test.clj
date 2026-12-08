(ns pyregence.datatypes.refresh-schedule-test
  (:require [clojure.test                         :refer [deftest is]]
            [pyregence.datatypes.moment           :as moment]
            [pyregence.datatypes.refresh-schedule :as refresh-schedule]))

(deftest a-refresh-is-due-before-any-has-run
  (is (-> (refresh-schedule/->refresh-schedule (* 24 60 60 1000) (* 60 60 1000))
          (refresh-schedule/due? (moment/from-iso-8601 "2026-12-08T12:00:00Z")))))

(deftest a-refresh-is-not-due-within-a-period-of-the-last
  (is (not (-> (refresh-schedule/->refresh-schedule (* 24 60 60 1000) (* 60 60 1000))
               (refresh-schedule/refreshed (moment/from-iso-8601 "2026-12-08T12:00:00Z"))
               (refresh-schedule/due? (moment/from-iso-8601 "2026-12-09T12:00:00Z"))))))

(deftest a-refresh-is-due-once-more-than-a-period-has-passed-since-the-last
  (is (-> (refresh-schedule/->refresh-schedule (* 24 60 60 1000) (* 60 60 1000))
          (refresh-schedule/refreshed (moment/from-iso-8601 "2026-12-08T12:00:00Z"))
          (refresh-schedule/due? (moment/from-iso-8601 "2026-12-09T12:00:01Z")))))

(deftest a-schedule-whose-clock-is-set-back-before-its-last-refresh-counts-the-period-from-there
  (is (-> (refresh-schedule/->refresh-schedule (* 24 60 60 1000) (* 60 60 1000))
          (refresh-schedule/refreshed (moment/from-iso-8601 "2026-12-09T12:00:00Z"))
          (refresh-schedule/set-back-to (moment/from-iso-8601 "2026-12-08T12:00:00Z"))
          (refresh-schedule/due? (moment/from-iso-8601 "2026-12-09T12:00:01Z")))))

(deftest a-schedule-whose-clock-is-set-back-is-not-due-within-a-period-of-there
  (is (not (-> (refresh-schedule/->refresh-schedule (* 24 60 60 1000) (* 60 60 1000))
               (refresh-schedule/refreshed (moment/from-iso-8601 "2026-12-09T12:00:00Z"))
               (refresh-schedule/set-back-to (moment/from-iso-8601 "2026-12-08T12:00:00Z"))
               (refresh-schedule/due? (moment/from-iso-8601 "2026-12-09T11:00:00Z"))))))

(deftest a-schedule-whose-clock-is-not-set-back-past-its-last-refresh-keeps-counting-from-it
  (is (-> (refresh-schedule/->refresh-schedule (* 24 60 60 1000) (* 60 60 1000))
          (refresh-schedule/refreshed (moment/from-iso-8601 "2026-12-08T12:00:00Z"))
          (refresh-schedule/set-back-to (moment/from-iso-8601 "2026-12-08T13:00:00Z"))
          (refresh-schedule/due? (moment/from-iso-8601 "2026-12-09T12:00:01Z")))))

(deftest a-schedule-set-back-before-any-refresh-is-still-due
  (is (-> (refresh-schedule/->refresh-schedule (* 24 60 60 1000) (* 60 60 1000))
          (refresh-schedule/set-back-to (moment/from-iso-8601 "2026-12-08T12:00:00Z"))
          (refresh-schedule/due? (moment/from-iso-8601 "2026-12-08T12:00:00Z")))))

(deftest a-refresh-that-fell-short-is-due-again-once-more-than-the-retry-has-passed
  (is (-> (refresh-schedule/->refresh-schedule (* 24 60 60 1000) (* 60 60 1000))
          (refresh-schedule/fell-short (moment/from-iso-8601 "2026-12-08T12:00:00Z"))
          (refresh-schedule/due? (moment/from-iso-8601 "2026-12-08T13:00:01Z")))))

(deftest a-refresh-that-fell-short-is-not-due-again-within-the-retry
  (is (not (-> (refresh-schedule/->refresh-schedule (* 24 60 60 1000) (* 60 60 1000))
               (refresh-schedule/fell-short (moment/from-iso-8601 "2026-12-08T12:00:00Z"))
               (refresh-schedule/due? (moment/from-iso-8601 "2026-12-08T13:00:00Z"))))))

(deftest a-full-refresh-after-one-that-fell-short-waits-a-period-again
  (is (not (-> (refresh-schedule/->refresh-schedule (* 24 60 60 1000) (* 60 60 1000))
               (refresh-schedule/fell-short (moment/from-iso-8601 "2026-12-08T12:00:00Z"))
               (refresh-schedule/refreshed (moment/from-iso-8601 "2026-12-08T13:00:01Z"))
               (refresh-schedule/due? (moment/from-iso-8601 "2026-12-08T14:30:00Z"))))))

(deftest a-refresh-that-fell-short-is-retried-from-a-clock-that-is-set-back
  (is (-> (refresh-schedule/->refresh-schedule (* 24 60 60 1000) (* 60 60 1000))
          (refresh-schedule/fell-short (moment/from-iso-8601 "2026-12-09T12:00:00Z"))
          (refresh-schedule/set-back-to (moment/from-iso-8601 "2026-12-08T12:00:00Z"))
          (refresh-schedule/due? (moment/from-iso-8601 "2026-12-08T13:00:01Z")))))
