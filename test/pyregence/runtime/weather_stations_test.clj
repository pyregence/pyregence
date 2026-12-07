(ns pyregence.runtime.weather-stations-test
  (:require [clojure.test                                     :refer [deftest is]]
            [pyregence.api.partner-networks                   :as partner-networks]
            [pyregence.api.source                             :as source]
            [pyregence.api.source-registry                    :as source-registry]
            [pyregence.api.station-catalogue                  :as station-catalogue]
            [pyregence.archetypes.source-registry             :as arch.source-registry]
            [pyregence.archetypes.source-registry.in-memory   :as arch.source-registry.in-memory]
            [pyregence.archetypes.station-catalogue           :as arch.station-catalogue]
            [pyregence.archetypes.station-catalogue.in-memory :as arch.station-catalogue.in-memory]
            [pyregence.clock                                  :as clock]
            [pyregence.datatypes.agency                       :as agency]
            [pyregence.datatypes.moment                       :as moment]
            [pyregence.datatypes.observation                  :as observation]
            [pyregence.datatypes.quantity                     :as quantity]
            [pyregence.datatypes.source-type                  :as source-type]
            [pyregence.datatypes.station                      :as station]
            [pyregence.datatypes.station-listing              :as station-listing]
            [pyregence.datatypes.unit                         :as unit]
            [pyregence.runtime.weather-stations               :as weather-stations]
            [pyregence.wiring                                 :as wiring]))

(deftest the-page-is-sent-each-canadian-station-in-the-catalogue
  (wiring/with-wiring
    (reify
      wiring/IWiring
      (-station-catalogue [_]
        (arch.station-catalogue.in-memory/StationCatalogue
         [(station-listing/->station-listing (station/->station agency/environment-canada "8102848")
                                             "MECHANIC SETTLEMENT"
                                             -65.165
                                             45.693611)])))
    (is (= {:type     "FeatureCollection"
            :features [{:type       "Feature"
                        :geometry   {:type "Point" :coordinates [-65.165 45.693611]}
                        :properties {:msc_id    "8102848"
                                     :name_en   "MECHANIC SETTLEMENT"
                                     :longitude -65.165
                                     :latitude  45.693611}}]}
           (weather-stations/stations-on-the-map (arch.station-catalogue/=>StationCatalogue))))))

(deftest the-page-is-sent-each-us-station-in-the-catalogue
  (wiring/with-wiring
    (reify
      wiring/IWiring
      (-station-catalogue [_]
        (arch.station-catalogue.in-memory/StationCatalogue
         [(station-listing/->station-listing (station/->station agency/national-weather-service "KSAC")
                                             "Sacramento Executive Airport"
                                             -121.49
                                             38.51)])))
    (is (= {:type     "FeatureCollection"
            :features [{:type       "Feature"
                        :geometry   {:type "Point" :coordinates [-121.49 38.51]}
                        :properties {:stationIdentifier "KSAC"
                                     :name              "Sacramento Executive Airport"
                                     :longitude         -121.49
                                     :latitude          38.51}}]}
           (weather-stations/stations-on-the-map (arch.station-catalogue/=>StationCatalogue))))))

(deftest a-canadian-station-the-page-sends-is-known-by-its-msc-id
  (is (= (station/->station agency/environment-canada "8102848")
         (weather-stations/station-sent-by-the-page {:msc_id    "8102848"
                                                     :name_en   "MECHANIC SETTLEMENT"
                                                     :longitude -65.165
                                                     :latitude  45.693611}))))

(deftest a-us-station-the-page-sends-is-known-by-its-station-identifier
  (is (= (station/->station agency/national-weather-service "KSAC")
         (weather-stations/station-sent-by-the-page {:stationIdentifier "KSAC"
                                                     :name              "Sacramento Executive Airport"
                                                     :longitude         -121.49
                                                     :latitude          38.51}))))

(deftest a-canadian-station-without-a-realtime-observation-is-observed-through-its-station-file
  (wiring/with-wiring
    (reify
      wiring/IWiring
      (-source-registry [_]
        (arch.source-registry.in-memory/SourceRegistry)))
    (let [from-the-station-file (observation/->observation "2026-11-06T17:00:00.000Z"
                                                           {:air-temperature (quantity/->quantity 15.1 unit/degrees-celsius)})
          mechanic-settlement   (station/->station agency/environment-canada "8102848")
          source-registry       (-> (arch.source-registry/=>SourceRegistry)
                                    (source-registry/register! source-type/swob-realtime
                                                               (reify
                                                                 source/ISource
                                                                 (retrieve! [_ _station]
                                                                   observation/unavailable)))
                                    (source-registry/register! source-type/swob-ml
                                                               (reify
                                                                 source/ISource
                                                                 (retrieve! [_ _station]
                                                                   from-the-station-file))))]
      (is (= from-the-station-file
             (source/retrieve! (weather-stations/station-sources source-registry
                                                                 mechanic-settlement
                                                                 (moment/from-iso-8601 "2026-11-06T17:00:00Z"))
                               mechanic-settlement))))))

(deftest a-canadian-station-whose-realtime-observation-is-days-old-is-observed-through-its-station-file
  (wiring/with-wiring
    (reify
      wiring/IWiring
      (-source-registry [_]
        (arch.source-registry.in-memory/SourceRegistry)))
    (let [from-the-station-file (observation/->observation "2026-11-06T16:00:00Z"
                                                           {:air-temperature (quantity/->quantity 15.1 unit/degrees-celsius)})
          shearwater            (station/->station agency/environment-canada "8205090")
          source-registry       (-> (arch.source-registry/=>SourceRegistry)
                                    (source-registry/register! source-type/swob-realtime
                                                               (reify
                                                                 source/ISource
                                                                 (retrieve! [_ _station]
                                                                   (observation/->observation "2026-11-03T16:00:00Z"
                                                                                              {:air-temperature (quantity/->quantity 9.0 unit/degrees-celsius)}))))
                                    (source-registry/register! source-type/swob-ml
                                                               (reify
                                                                 source/ISource
                                                                 (retrieve! [_ _station]
                                                                   from-the-station-file))))]
      (is (= from-the-station-file
             (source/retrieve! (weather-stations/station-sources source-registry
                                                                 shearwater
                                                                 (moment/from-iso-8601 "2026-11-06T17:00:00Z"))
                               shearwater))))))

(deftest a-us-station-is-observed-through-the-national-weather-service
  (wiring/with-wiring
    (reify
      wiring/IWiring
      (-source-registry [_]
        (arch.source-registry.in-memory/SourceRegistry)))
    (let [from-the-nws         (observation/->observation "2026-11-06T17:00:00.000Z"
                                                          {:air-temperature (quantity/->quantity 15.1 unit/degrees-celsius)})
          sacramento-executive (station/->station agency/national-weather-service "KSAC")
          source-registry      (-> (arch.source-registry/=>SourceRegistry)
                                   (source-registry/register! source-type/nws-latest-observation
                                                              (reify
                                                                source/ISource
                                                                (retrieve! [_ _station]
                                                                  from-the-nws))))]
      (is (= from-the-nws
             (source/retrieve! (weather-stations/station-sources source-registry
                                                                 sacramento-executive
                                                                 (moment/from-iso-8601 "2026-11-06T17:00:00Z"))
                               sacramento-executive))))))

(deftest a-station-observation-is-sent-to-the-page-with-when-and-what-it-observed
  (is (= {:observation-status "observed"
          :observed-at        "2026-11-06T17:00:00.000Z"
          :readings           {:air-temperature   {:value 15.1 :unit unit/degrees-celsius}
                               :relative-humidity {:value 100 :unit unit/percent}}}
         (weather-stations/latest-observation-for-the-page
          (reify
            clock/IClock
            (now-ms [_]
              1796070600000))
          (reify
            source/ISource
            (retrieve! [_ _station]
              (observation/->observation "2026-11-06T17:00:00.000Z"
                                         {:air-temperature   (quantity/->quantity 15.1 unit/degrees-celsius)
                                          :relative-humidity (quantity/->quantity 100 unit/percent)})))
          (station/->station agency/environment-canada "8102848")))))

(deftest a-station-whose-weather-service-is-down-is-sent-to-the-page-as-unavailable
  (is (= {:observation-status "service-unavailable"}
         (weather-stations/latest-observation-for-the-page
          (reify
            clock/IClock
            (now-ms [_]
              1796070600000))
          (reify
            source/ISource
            (retrieve! [_ _station]
              observation/unavailable))
          (station/->station agency/environment-canada "8102848")))))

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
    (weather-stations/refresh-weather-stations!
     (reify
       station-catalogue/IStationCatalogue
       (refresh-stations! [_]
         (swap! refreshed conj :station-catalogue)))
     (reify
       partner-networks/IPartnerNetworks
       (refresh-networks! [_]
         (swap! refreshed conj :partner-networks))))
    (is (= #{:station-catalogue :partner-networks} @refreshed))))
