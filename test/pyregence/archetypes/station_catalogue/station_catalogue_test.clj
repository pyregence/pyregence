(ns pyregence.archetypes.station-catalogue.station-catalogue-test
  (:require [clojure.test                                     :refer [deftest is use-fixtures]]
            [pyregence.api.station-catalogue                  :as station-catalogue]
            [pyregence.archetypes.station-catalogue           :as arch.station-catalogue]
            [pyregence.archetypes.station-catalogue.in-memory :as arch.station-catalogue.in-memory]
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
  (let [mechanic-settlement {:agency :eccc :id "8102848" :name "MECHANIC SETTLEMENT" :longitude -65.165 :latitude 45.693611}]
    (wiring/with-wiring
      (reify
        wiring/IWiring
        (-station-catalogue [_]
          (arch.station-catalogue.in-memory/StationCatalogue [mechanic-settlement])))
      (is (= [mechanic-settlement]
             (station-catalogue/get-stations!
              (arch.station-catalogue/=>StationCatalogue)))))))