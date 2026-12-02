(ns pyregence.datatypes.station-listing-test
  (:require [clojure.test                        :refer [deftest is]]
            [pyregence.datatypes.agency          :as agency]
            [pyregence.datatypes.station         :as station]
            [pyregence.datatypes.station-listing :as station-listing]))

(deftest can-create-a-station-listing
  (is (station-listing/station-listing?
       (station-listing/->station-listing (station/->station agency/environment-canada "8102848")
                                          "MECHANIC SETTLEMENT"
                                          -65.165
                                          45.693611))))

(deftest a-listing-is-called-what-its-agency-calls-the-station
  (is (= "MECHANIC SETTLEMENT"
         (station-listing/station-name
          (station-listing/->station-listing (station/->station agency/environment-canada "8102848")
                                             "MECHANIC SETTLEMENT"
                                             -65.165
                                             45.693611)))))

(deftest a-listing-stands-at-the-longitude-its-agency-gives-the-station
  (is (= -65.165
         (station-listing/longitude
          (station-listing/->station-listing (station/->station agency/environment-canada "8102848")
                                             "MECHANIC SETTLEMENT"
                                             -65.165
                                             45.693611)))))

(deftest a-listing-stands-at-the-latitude-its-agency-gives-the-station
  (is (= 45.693611
         (station-listing/latitude
          (station-listing/->station-listing (station/->station agency/environment-canada "8102848")
                                             "MECHANIC SETTLEMENT"
                                             -65.165
                                             45.693611)))))

(deftest a-listing-lists-the-station-it-was-made-for
  (is (= (station/->station agency/environment-canada "8102848")
         (station-listing/station
          (station-listing/->station-listing (station/->station agency/environment-canada "8102848")
                                             "MECHANIC SETTLEMENT"
                                             -65.165
                                             45.693611)))))
