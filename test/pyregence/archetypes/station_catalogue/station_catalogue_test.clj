(ns pyregence.archetypes.station-catalogue.station-catalogue-test
  (:require [clojure.test                                     :refer [deftest is use-fixtures]]
            [pyregence.api.station-catalogue                  :as station-catalogue]
            [pyregence.archetypes.station-catalogue           :as arch.station-catalogue]
            [pyregence.archetypes.station-catalogue.in-memory :as arch.station-catalogue.in-memory]
            [pyregence.datatypes.agency                       :as agency]
            [pyregence.datatypes.station                      :as station]
            [pyregence.datatypes.station-listing              :as station-listing]
            [pyregence.wiring                                 :as wiring]))

(use-fixtures :each (fn [f]
                      (wiring/with-wiring
                        (reify
                          wiring/IWiring
                          (-station-catalogue [_]
                            (arch.station-catalogue.in-memory/StationCatalogue [])))
                        (f))))

(deftest can-create-a-station-catalogue
  (is (station-catalogue/station-catalogue?
       (arch.station-catalogue/=>StationCatalogue))))

(deftest a-catalogue-lists-the-stations-it-was-given
  (let [mechanic-settlement (station-listing/->station-listing (station/->station agency/environment-canada "8102848")
                                                               "MECHANIC SETTLEMENT"
                                                               -65.165
                                                               45.693611)]
    (wiring/with-wiring
      (reify
        wiring/IWiring
        (-station-catalogue [_]
          (arch.station-catalogue.in-memory/StationCatalogue [mechanic-settlement])))
      (is (= [mechanic-settlement]
             (station-catalogue/get-stations!
              (arch.station-catalogue/=>StationCatalogue)))))))