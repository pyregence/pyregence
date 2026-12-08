(ns pyregence.datatypes.refresh-schedule-test
  (:require [clojure.test                         :refer [deftest is]]
            [pyregence.datatypes.moment           :as moment]
            [pyregence.datatypes.refresh-schedule :as refresh-schedule]))

(deftest a-refresh-is-due-before-any-has-run
  (is (-> (refresh-schedule/->refresh-schedule (* 24 60 60 1000))
          (refresh-schedule/due? (moment/from-iso-8601 "2026-12-08T12:00:00Z")))))

(deftest a-refresh-is-not-due-within-a-period-of-the-last
  (is (not (-> (refresh-schedule/->refresh-schedule (* 24 60 60 1000))
               (refresh-schedule/refreshed (moment/from-iso-8601 "2026-12-08T12:00:00Z"))
               (refresh-schedule/due? (moment/from-iso-8601 "2026-12-09T12:00:00Z"))))))

(deftest a-refresh-is-due-once-more-than-a-period-has-passed-since-the-last
  (is (-> (refresh-schedule/->refresh-schedule (* 24 60 60 1000))
          (refresh-schedule/refreshed (moment/from-iso-8601 "2026-12-08T12:00:00Z"))
          (refresh-schedule/due? (moment/from-iso-8601 "2026-12-09T12:00:01Z")))))
