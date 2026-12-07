(ns pyregence.weather-stations.panel-test
  (:require [clojure.test                    :refer [deftest is]]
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
                          :readings           {:air-temperature   {:value 15.1 :unit "°C"}
                                               :relative-humidity {:value 100 :unit "%"}}}))))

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
                           :readings           {:air-temperature       {:value 6.8 :unit "°C"}
                                                :dew-point-temperature {:value 6.7 :unit "°C"}
                                                :wet-bulb-temperature  {:value 6.7 :unit "°C"}}})))))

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
                           :readings           {:wind-speed              {:value 19.4 :unit "km/h"}
                                                :wind-direction          {:value 150 :unit "°"}
                                                :mean-sea-level-pressure {:value 996.1 :unit "hPa"}
                                                :barometric-pressure     {:value 101080 :unit "Pa"}
                                                :precipitation-amount    {:value 6.3 :unit "mm"}
                                                :snow-depth              {:value 0 :unit "cm"}
                                                :visibility              {:value 16090 :unit "m"}
                                                :snow-water-equivalent   {:value 12 :unit "kg/m²"}
                                                :present-weather         {:value 3 :unit nil}}})))))
