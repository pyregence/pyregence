(ns pyregence.runtime.weather-stations-test
  (:require [clojure.test                                     :refer [deftest is]]
            [pyregence.clock                                  :as clock]
            [pyregence.datatypes.moment                       :as moment]
            [pyregence.runtime.weather-stations               :as weather-stations]
            [pyregence.weather-stations.catalogue             :as catalogue]
            [pyregence.weather-stations.partner-networks      :as partner-networks]))

(deftest the-page-is-sent-each-canadian-station-in-the-catalogue
  (is (= {:type     "FeatureCollection"
          :features [{:type       "Feature"
                      :geometry   {:type "Point" :coordinates [-65.165 45.693611]}
                      :properties {:msc_id    "8102848"
                                   :name_en   "MECHANIC SETTLEMENT"
                                   :longitude -65.165
                                   :latitude  45.693611}}]}
         (weather-stations/stations-on-the-map (atom {:listed [{:agency :eccc :id "8102848" :name "MECHANIC SETTLEMENT" :longitude -65.165 :latitude 45.693611}]})))))

(deftest the-page-is-sent-each-us-station-in-the-catalogue
  (is (= {:type     "FeatureCollection"
          :features [{:type       "Feature"
                      :geometry   {:type "Point" :coordinates [-121.49 38.51]}
                      :properties {:stationIdentifier "KSAC"
                                   :name              "Sacramento Executive Airport"
                                   :longitude         -121.49
                                   :latitude          38.51}}]}
         (weather-stations/stations-on-the-map (atom {:listed [{:agency :nws :id "KSAC" :name "Sacramento Executive Airport" :longitude -121.49 :latitude 38.51}]})))))

(deftest a-canadian-station-the-page-sends-is-known-by-its-msc-id
  (is (= {:agency :eccc :id "8102848"}
         (weather-stations/station-sent-by-the-page {:msc_id    "8102848"
                                                     :name_en   "MECHANIC SETTLEMENT"
                                                     :longitude -65.165
                                                     :latitude  45.693611}))))

(deftest a-us-station-the-page-sends-is-known-by-its-station-identifier
  (is (= {:agency :nws :id "KSAC"}
         (weather-stations/station-sent-by-the-page {:stationIdentifier "KSAC"
                                                     :name              "Sacramento Executive Airport"
                                                     :longitude         -121.49
                                                     :latitude          38.51}))))

(deftest a-station-observation-is-sent-to-the-page-with-when-and-what-it-observed
  (is (= {:observation-status "observed"
          :observed-at        "2026-11-06T17:00:00.000Z"
          :readings           {:air-temperature   {:value 15.1 :unit "°C"}
                               :relative-humidity {:value 100 :unit "%"}}}
         (weather-stations/latest-observation-for-the-page
          (reify
            clock/IClock
            (now-ms [_]
              1796070600000))
          (constantly {:observed-at "2026-11-06T17:00:00.000Z"
                       :readings    {:air-temperature   {:value 15.1 :unit "°C"}
                                     :relative-humidity {:value 100 :unit "%"}}})))))

(deftest a-station-whose-weather-service-is-down-is-sent-to-the-page-as-unavailable
  (is (= {:observation-status "service-unavailable"}
         (weather-stations/latest-observation-for-the-page
          (reify
            clock/IClock
            (now-ms [_]
              1796070600000))
          (constantly nil)))))

(deftest an-observation-asked-for-has-not-missed-its-deadline-before-it-passes
  (is (not (weather-stations/deadline-passed? (moment/->moment 1796070600000)
                                              (moment/->moment (+ 1796070600000 10000))
                                              15000))))

(deftest an-observation-asked-for-has-missed-its-deadline-once-it-passes
  (is (weather-stations/deadline-passed? (moment/->moment 1796070600000)
                                         (moment/->moment (+ 1796070600000 16000))
                                         15000)))

(deftest refreshing-the-weather-stations-reads-the-catalogue-and-the-partner-networks-again
  (let [refreshed (atom #{})]
    (with-redefs [clock/clock               (constantly (reify clock/IClock (now-ms [_] 1796070600000)))
                  catalogue/refresh!        (fn [_ _] (swap! refreshed conj :station-catalogue))
                  partner-networks/refresh! (fn [_ _ _] (swap! refreshed conj :partner-networks))]
      (try
        (weather-stations/use-weather-services! {})
        (weather-stations/refresh-weather-stations!)
        (finally
          (reset! @#'weather-stations/weather-services nil))))
    (is (= #{:station-catalogue :partner-networks} @refreshed))))

(deftest refreshing-before-a-root-sets-the-weather-services-says-so
  (is (thrown-with-msg? clojure.lang.ExceptionInfo #"No weather services are set"
                        (weather-stations/refresh-weather-stations!))))

(deftest a-config-that-names-no-weather-services-stops-the-start
  (is (thrown-with-msg? clojure.lang.ExceptionInfo #":pyregence.weather-stations/weather-services"
                        (weather-stations/use-weather-services! nil))))
