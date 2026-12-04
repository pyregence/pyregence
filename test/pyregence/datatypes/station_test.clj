(ns pyregence.datatypes.station-test
  (:require [clojure.test                :refer [deftest is]]
            [pyregence.datatypes.agency  :as agency]
            [pyregence.datatypes.station :as station]))

(deftest can-create-station
  (is (station/station?
       (station/->station agency/environment-canada "8102848"))))

(deftest a-station-is-known-by-the-id-its-agency-gave-it
  (is (= "8102848"
         (station/id (station/->station agency/environment-canada "8102848")))))

(deftest a-station-is-run-by-its-agency
  (is (= agency/national-weather-service
         (station/agency (station/->station agency/national-weather-service "KSAC")))))