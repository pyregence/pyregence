(ns pyregence.datatypes.observation-test
  (:require [clojure.test                    :refer [deftest is]]
            [pyregence.datatypes.moment      :as moment]
            [pyregence.datatypes.observation :as observation]))

(deftest can-create-observation
  (is (observation/observation?
       (observation/->observation "2026-11-06T17:00:00.000Z"
                                  {:air-temperature   {:value 15.1 :unit "°C"}
                                   :relative-humidity {:value 100 :unit "%"}}))))

(deftest what-a-station-reported-was-observed
  (is (observation/observed?
       (observation/->observation "2026-11-06T17:00:00.000Z"
                                  {:air-temperature   {:value 15.1 :unit "°C"}
                                   :relative-humidity {:value 100 :unit "%"}}))))

(deftest an-unavailable-observation-was-not-observed
  (is (not (observation/observed? observation/unavailable))))

(deftest an-observation-made-an-hour-ago-was-observed-within-two-hours
  (is (observation/observed-within?
       (observation/->observation "2026-11-06T16:00:00Z"
                                  {:air-temperature {:value 15.1 :unit "°C"}})
       (moment/from-iso-8601 "2026-11-06T17:00:00Z")
       (* 2 60 60 1000))))

(deftest an-observation-made-three-days-ago-was-not-observed-within-two-hours
  (is (not (observation/observed-within?
            (observation/->observation "2026-11-03T17:00:00Z"
                                       {:air-temperature {:value 9.0 :unit "°C"}})
            (moment/from-iso-8601 "2026-11-06T17:00:00Z")
            (* 2 60 60 1000)))))

(deftest an-observation-says-when-it-was-observed
  (is (= "2026-11-06T17:00:00.000Z"
         (observation/observed-at
          (observation/->observation "2026-11-06T17:00:00.000Z"
                                     {:air-temperature {:value 15.1 :unit "°C"}})))))

(deftest an-observation-holds-the-readings-it-was-made-with
  (is (= {:air-temperature {:value 15.1 :unit "°C"}}
         (observation/readings
          (observation/->observation "2026-11-06T17:00:00.000Z"
                                     {:air-temperature {:value 15.1 :unit "°C"}})))))