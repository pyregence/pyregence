(ns pyregence.datatypes.strategy-test
  (:require [clojure.test                    :refer [deftest is]]
            [pyregence.datatypes.moment      :as moment]
            [pyregence.datatypes.observation :as observation]
            [pyregence.datatypes.strategy    :as strategy]))

(deftest once-accepts-whatever-observation-it-brings-back
  (is (strategy/accepts? strategy/once
                         (observation/->observation "2026-11-03T17:00:00Z"
                                                    {:air-temperature {:value 9.0 :unit "°C"}}))))

(deftest once-does-not-accept-an-unavailable-observation
  (is (not (strategy/accepts? strategy/once observation/unavailable))))

(deftest once-if-current-accepts-an-observation-made-within-its-window
  (is (strategy/accepts? (strategy/once-if-current-at (moment/from-iso-8601 "2026-11-06T17:00:00Z")
                                                      (* 2 60 60 1000))
                         (observation/->observation "2026-11-06T16:00:00Z"
                                                    {:air-temperature {:value 15.1 :unit "°C"}}))))

(deftest once-if-current-does-not-accept-an-observation-made-before-its-window
  (is (not (strategy/accepts? (strategy/once-if-current-at (moment/from-iso-8601 "2026-11-06T17:00:00Z")
                                                           (* 2 60 60 1000))
                              (observation/->observation "2026-11-03T17:00:00Z"
                                                         {:air-temperature {:value 9.0 :unit "°C"}})))))

(deftest once-if-current-does-not-accept-an-unavailable-observation
  (is (not (strategy/accepts? (strategy/once-if-current-at (moment/from-iso-8601 "2026-11-06T17:00:00Z")
                                                           (* 2 60 60 1000))
                              observation/unavailable))))
