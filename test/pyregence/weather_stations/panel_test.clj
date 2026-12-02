(ns pyregence.weather-stations.panel-test
  (:require [clojure.test                    :refer [deftest is]]
            [pyregence.datatypes.unit        :as unit]
            [pyregence.weather-stations.panel :as panel]))

(deftest an-observation-pyrecast-sent-is-shown-with-each-reading-named-and-in-its-unit
  (is (= {:station      {:id        "8102848"
                         :name      "Mechanic Settlement"
                         :timestamp "2026-11-06T17:00:00.000Z"}
          :observations {"Air Temperature"   "15.1 °C"
                         "Relative Humidity" "100 %"}}
         (panel/as-shown {:msc_id    "8102848"
                          :name_en   "MECHANIC SETTLEMENT"
                          :longitude -65.165
                          :latitude  45.693611}
                         {:observation-status "observed"
                          :observed-at        "2026-11-06T17:00:00.000Z"
                          :readings           {:air-temperature   {:value 15.1 :unit unit/degrees-celsius}
                                               :relative-humidity {:value 100 :unit unit/percent}}}))))

(deftest every-reading-pyrecast-sent-is-shown-by-its-name
  ;; Mechanic Settlement on 2026-11-30, as ECCC's realtime collection
  ;; published it.
  (is (= {"Air Temperature"       "6.8 °C"
          "Dew Point Temperature" "6.7 °C"
          "Wet Bulb Temperature"  "6.7 °C"}
         (:observations
          (panel/as-shown {:msc_id    "8102848"
                           :name_en   "MECHANIC SETTLEMENT"
                           :longitude -65.165
                           :latitude  45.693611}
                          {:observation-status "observed"
                           :observed-at        "2026-11-30T21:00:00.000Z"
                           :readings           {:air-temperature       {:value 6.8 :unit unit/degrees-celsius}
                                                :dew-point-temperature {:value 6.7 :unit unit/degrees-celsius}
                                                :wet-bulb-temperature  {:value 6.7 :unit unit/degrees-celsius}}})))))

(deftest every-reading-pyrecast-sent-is-shown-in-its-unit
  (is (= {"Wind Speed"                "19.4 km/h"
          "Wind Direction"            "150 °"
          "Mean Sea Level Pressure"   "996.1 hPa"
          "Barometric Pressure"       "101080 Pa"
          "Precipitation Amount"      "6.3 mm"
          "Snow Depth"                "0 cm"
          "Visibility"                "16090 m"
          "Snow Water Equivalent"     "12 kg/m²"
          "Present Weather"           "3"}
         (:observations
          (panel/as-shown {:msc_id    "8102848"
                           :name_en   "MECHANIC SETTLEMENT"
                           :longitude -65.165
                           :latitude  45.693611}
                          {:observation-status "observed"
                           :observed-at        "2026-11-30T21:00:00.000Z"
                           :readings           {:wind-speed              {:value 19.4 :unit unit/kilometres-per-hour}
                                                :wind-direction          {:value 150 :unit unit/degrees-of-arc}
                                                :mean-sea-level-pressure {:value 996.1 :unit unit/hectopascals}
                                                :barometric-pressure     {:value 101080 :unit unit/pascals}
                                                :precipitation-amount    {:value 6.3 :unit unit/millimetres}
                                                :snow-depth              {:value 0 :unit unit/centimetres}
                                                :visibility              {:value 16090 :unit unit/metres}
                                                :snow-water-equivalent   {:value 12 :unit unit/kilograms-per-square-metre}
                                                :present-weather         {:value 3 :unit unit/unrecognized}}})))))
