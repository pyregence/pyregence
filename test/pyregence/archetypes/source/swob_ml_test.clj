(ns pyregence.archetypes.source.swob-ml-test
  (:require [clojure.data.json                                    :as json]
            [clojure.test                                         :refer [deftest is]]
            [pyregence.api.partner-networks                       :as partner-networks]
            [pyregence.api.source                                 :as source]
            [pyregence.archetypes.observation-normalizer          :as arch.observation-normalizer]
            [pyregence.archetypes.observation-normalizer.registry :as arch.observation-normalizer.registry]
            [pyregence.archetypes.source                          :as arch.source]
            [pyregence.archetypes.source.swob-ml                  :as arch.source.swob-ml]
            [pyregence.archetypes.unit-normalizer                 :as arch.unit-normalizer]
            [pyregence.archetypes.unit-normalizer.registry        :as arch.unit-normalizer.registry]
            [pyregence.clock                                      :as clock]
            [pyregence.datatypes.agency                           :as agency]
            [pyregence.datatypes.observation                      :as observation]
            [pyregence.datatypes.quantity                         :as quantity]
            [pyregence.datatypes.station                          :as station]
            [pyregence.datatypes.unit                             :as unit]
            [pyregence.wiring                                     :as wiring])
  (:import [com.sun.net.httpserver HttpHandler HttpServer]
           [java.net InetSocketAddress]))

(deftest a-core-station-is-observed-through-its-latest-station-file
  ;; Mechanic Settlement: swob-stations gives its IATA id and that it reports
  ;; automatically, which name its file in the Datamart's latest/.
  (let [eccc (doto (HttpServer/create (InetSocketAddress. "127.0.0.1" 0) 0)
               (.createContext "/collections/swob-stations/items"
                               (reify
                                 HttpHandler
                                 (handle [_ exchange]
                                   (let [reply (.getBytes (json/write-str
                                                           {"type"     "FeatureCollection"
                                                            "features" (if (.contains (str (.getQuery (.getRequestURI exchange))) "msc_id=8102848")
                                                                         [{"id"         "8102848"
                                                                           "geometry"   {"type" "Point" "coordinates" [-65.165 45.693611 30.0]}
                                                                           "properties" {"iata_id"  "CAMS"
                                                                                         "name"     "MECHANIC SETTLEMENT"
                                                                                         "msc_id"   "8102848"
                                                                                         "auto_man" "AUTO"}}]
                                                                         [])})
                                                          "UTF-8")]
                                     (.sendResponseHeaders exchange 200 (alength reply))
                                     (with-open [body (.getResponseBody exchange)]
                                       (.write body reply))))))
               (.createContext "/today/observations/swob-ml/latest/CAMS-AUTO-swob.xml"
                               (reify
                                 HttpHandler
                                 (handle [_ exchange]
                                   (let [reply (.getBytes (str "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"no\"?>"
                                                               "<om:ObservationCollection xmlns:om=\"http://www.opengis.net/om/1.0\""
                                                               " xmlns=\"http://dms.ec.gc.ca/schema/point-observation/2.0\">"
                                                               "<om:member><om:Observation>"
                                                               "<om:metadata><set><identification-elements>"
                                                               "<element name=\"msc_id\" uom=\"unitless\" value=\"8102848\"/>"
                                                               "<element name=\"date_tm\" uom=\"datetime\" value=\"2026-11-30T20:00:00.000Z\"/>"
                                                               "</identification-elements></set></om:metadata>"
                                                               "<om:result><elements>"
                                                               "<element name=\"air_temp\" uom=\"°C\" value=\"6.8\"/>"
                                                               "<element name=\"rel_hum\" uom=\"%\" value=\"100\"/>"
                                                               "</elements></om:result>"
                                                               "</om:Observation></om:member>"
                                                               "</om:ObservationCollection>")
                                                          "UTF-8")]
                                     (.sendResponseHeaders exchange 200 (alength reply))
                                     (with-open [body (.getResponseBody exchange)]
                                       (.write body reply))))))
               (.start))
        uri  (str "http://127.0.0.1:" (.getPort (.getAddress eccc)))]
    (try
      (wiring/with-wiring
        (reify
          wiring/IWiring
          (-source [_ uri timeout-ms observation-normalizer]
            (arch.source.swob-ml/Source uri
                                        uri
                                        timeout-ms
                                        observation-normalizer
                                        (reify
                                          partner-networks/IPartnerNetworks
                                          (networks-of [_ _station-directory] #{}))
                                        (reify
                                          clock/IClock
                                          (now-ms [_] 1796070600000))))
          (-observation-normalizer [_ unit-normalizer]
            (arch.observation-normalizer.registry/ObservationNormalizer unit-normalizer))
          (-unit-normalizer [_]
            (arch.unit-normalizer.registry/UnitNormalizer)))
        (is (= (observation/->observation "2026-11-30T20:00:00.000Z"
                                          {:air-temperature   (quantity/->quantity 6.8 unit/degrees-celsius)
                                           :relative-humidity (quantity/->quantity 100 unit/percent)})
               (source/retrieve! (arch.source/=>Source uri
                                                       1000
                                                       (arch.observation-normalizer/=>ObservationNormalizer (arch.unit-normalizer/=>UnitNormalizer)))
                                 (station/->station agency/environment-canada "8102848")))))
      (finally
        (.stop eccc 0)))))

(deftest a-partner-station-is-observed-through-this-hours-station-file
  ;; FIVE MILE, a BC Wildfire station: swob-partner-stations gives its IATA
  ;; id, which names its directory, and its MSC id, which names its files,
  ;; filed under bc-forestry and the hour each was observed.
  (let [eccc (doto (HttpServer/create (InetSocketAddress. "127.0.0.1" 0) 0)
               (.createContext "/collections/swob-stations/items"
                               (reify
                                 HttpHandler
                                 (handle [_ exchange]
                                   (let [reply (.getBytes (json/write-str {"type" "FeatureCollection" "features" []}) "UTF-8")]
                                     (.sendResponseHeaders exchange 200 (alength reply))
                                     (with-open [body (.getResponseBody exchange)]
                                       (.write body reply))))))
               (.createContext "/collections/swob-partner-stations/items"
                               (reify
                                 HttpHandler
                                 (handle [_ exchange]
                                   (let [reply (.getBytes (json/write-str
                                                           {"type"     "FeatureCollection"
                                                            "features" (if (.contains (str (.getQuery (.getRequestURI exchange))) "msc_id=BC_WMB_1029")
                                                                         [{"id"         "BC_WMB_1029"
                                                                           "geometry"   {"type" "Point" "coordinates" [-122.68889 50.91089 1295.0]}
                                                                           "properties" {"iata_id"  "1029"
                                                                                         "name_en"  "FIVE MILE"
                                                                                         "msc_id"   "BC_WMB_1029"
                                                                                         "auto_man" "AUTO"}}]
                                                                         [])})
                                                          "UTF-8")]
                                     (.sendResponseHeaders exchange 200 (alength reply))
                                     (with-open [body (.getResponseBody exchange)]
                                       (.write body reply))))))
               (.createContext "/20261130/WXO-DD/observations/swob-ml/partners/bc-forestry/20261130/1029/2026-11-30-2000-bc-wmb-1029-AUTO-swob.xml"
                               (reify
                                 HttpHandler
                                 (handle [_ exchange]
                                   (let [reply (.getBytes (str "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"no\"?>"
                                                               "<om:ObservationCollection xmlns:om=\"http://www.opengis.net/om/1.0\""
                                                               " xmlns=\"http://dms.ec.gc.ca/schema/point-observation/2.0\">"
                                                               "<om:member><om:Observation>"
                                                               "<om:metadata><set><identification-elements>"
                                                               "<element name=\"msc_id\" uom=\"unitless\" value=\"BC_WMB_1029\"/>"
                                                               "<element name=\"date_tm\" uom=\"datetime\" value=\"2026-11-30T20:00:00.000Z\"/>"
                                                               "</identification-elements></set></om:metadata>"
                                                               "<om:result><elements>"
                                                               "<element name=\"air_temp\" uom=\"°C\" value=\"-3.2\"/>"
                                                               "<element name=\"rel_hum\" uom=\"%\" value=\"88\"/>"
                                                               "</elements></om:result>"
                                                               "</om:Observation></om:member>"
                                                               "</om:ObservationCollection>")
                                                          "UTF-8")]
                                     (.sendResponseHeaders exchange 200 (alength reply))
                                     (with-open [body (.getResponseBody exchange)]
                                       (.write body reply))))))
               (.start))
        uri  (str "http://127.0.0.1:" (.getPort (.getAddress eccc)))]
    (try
      (wiring/with-wiring
        (reify
          wiring/IWiring
          (-source [_ uri timeout-ms observation-normalizer]
            (arch.source.swob-ml/Source uri
                                        uri
                                        timeout-ms
                                        observation-normalizer
                                        (reify
                                          partner-networks/IPartnerNetworks
                                          (networks-of [_ station-directory]
                                            (get {"1029" #{"bc-forestry"}} station-directory #{})))
                                        (reify
                                          clock/IClock
                                          (now-ms [_] 1796070600000))))
          (-observation-normalizer [_ unit-normalizer]
            (arch.observation-normalizer.registry/ObservationNormalizer unit-normalizer))
          (-unit-normalizer [_]
            (arch.unit-normalizer.registry/UnitNormalizer)))
        (is (= (observation/->observation "2026-11-30T20:00:00.000Z"
                                          {:air-temperature   (quantity/->quantity -3.2 unit/degrees-celsius)
                                           :relative-humidity (quantity/->quantity 88 unit/percent)})
               (source/retrieve! (arch.source/=>Source uri
                                                       1000
                                                       (arch.observation-normalizer/=>ObservationNormalizer (arch.unit-normalizer/=>UnitNormalizer)))
                                 (station/->station agency/environment-canada "BC_WMB_1029")))))
      (finally
        (.stop eccc 0)))))

(deftest a-partner-station-whose-file-for-this-hour-is-not-yet-filed-is-observed-through-the-last-hours
  ;; At 00:30 on 2026-12-01 FIVE MILE's 00:00 file is not filed yet; its
  ;; 23:00 file is, under the day before.
  (let [eccc (doto (HttpServer/create (InetSocketAddress. "127.0.0.1" 0) 0)
               (.createContext "/collections/swob-stations/items"
                               (reify
                                 HttpHandler
                                 (handle [_ exchange]
                                   (let [reply (.getBytes (json/write-str {"type" "FeatureCollection" "features" []}) "UTF-8")]
                                     (.sendResponseHeaders exchange 200 (alength reply))
                                     (with-open [body (.getResponseBody exchange)]
                                       (.write body reply))))))
               (.createContext "/collections/swob-partner-stations/items"
                               (reify
                                 HttpHandler
                                 (handle [_ exchange]
                                   (let [reply (.getBytes (json/write-str
                                                           {"type"     "FeatureCollection"
                                                            "features" (if (.contains (str (.getQuery (.getRequestURI exchange))) "msc_id=BC_WMB_1029")
                                                                         [{"id"         "BC_WMB_1029"
                                                                           "geometry"   {"type" "Point" "coordinates" [-122.68889 50.91089 1295.0]}
                                                                           "properties" {"iata_id"  "1029"
                                                                                         "name_en"  "FIVE MILE"
                                                                                         "msc_id"   "BC_WMB_1029"
                                                                                         "auto_man" "AUTO"}}]
                                                                         [])})
                                                          "UTF-8")]
                                     (.sendResponseHeaders exchange 200 (alength reply))
                                     (with-open [body (.getResponseBody exchange)]
                                       (.write body reply))))))
               (.createContext "/20261130/WXO-DD/observations/swob-ml/partners/bc-forestry/20261130/1029/2026-11-30-2300-bc-wmb-1029-AUTO-swob.xml"
                               (reify
                                 HttpHandler
                                 (handle [_ exchange]
                                   (let [reply (.getBytes (str "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"no\"?>"
                                                               "<om:ObservationCollection xmlns:om=\"http://www.opengis.net/om/1.0\""
                                                               " xmlns=\"http://dms.ec.gc.ca/schema/point-observation/2.0\">"
                                                               "<om:member><om:Observation>"
                                                               "<om:metadata><set><identification-elements>"
                                                               "<element name=\"msc_id\" uom=\"unitless\" value=\"BC_WMB_1029\"/>"
                                                               "<element name=\"date_tm\" uom=\"datetime\" value=\"2026-11-30T23:00:00.000Z\"/>"
                                                               "</identification-elements></set></om:metadata>"
                                                               "<om:result><elements>"
                                                               "<element name=\"air_temp\" uom=\"°C\" value=\"-3.2\"/>"
                                                               "<element name=\"rel_hum\" uom=\"%\" value=\"88\"/>"
                                                               "</elements></om:result>"
                                                               "</om:Observation></om:member>"
                                                               "</om:ObservationCollection>")
                                                          "UTF-8")]
                                     (.sendResponseHeaders exchange 200 (alength reply))
                                     (with-open [body (.getResponseBody exchange)]
                                       (.write body reply))))))
               (.start))
        uri  (str "http://127.0.0.1:" (.getPort (.getAddress eccc)))]
    (try
      (wiring/with-wiring
        (reify
          wiring/IWiring
          (-source [_ uri timeout-ms observation-normalizer]
            (arch.source.swob-ml/Source uri
                                        uri
                                        timeout-ms
                                        observation-normalizer
                                        (reify
                                          partner-networks/IPartnerNetworks
                                          (networks-of [_ station-directory]
                                            (get {"1029" #{"bc-forestry"}} station-directory #{})))
                                        (reify
                                          clock/IClock
                                          (now-ms [_] 1796085000000))))
          (-observation-normalizer [_ unit-normalizer]
            (arch.observation-normalizer.registry/ObservationNormalizer unit-normalizer))
          (-unit-normalizer [_]
            (arch.unit-normalizer.registry/UnitNormalizer)))
        (is (= (observation/->observation "2026-11-30T23:00:00.000Z"
                                          {:air-temperature   (quantity/->quantity -3.2 unit/degrees-celsius)
                                           :relative-humidity (quantity/->quantity 88 unit/percent)})
               (source/retrieve! (arch.source/=>Source uri
                                                       1000
                                                       (arch.observation-normalizer/=>ObservationNormalizer (arch.unit-normalizer/=>UnitNormalizer)))
                                 (station/->station agency/environment-canada "BC_WMB_1029")))))
      (finally
        (.stop eccc 0)))))

(deftest a-partner-station-whose-network-is-not-yet-known-is-unavailable
  ;; Until the next refresh of partner networks learns it.
  (let [eccc (doto (HttpServer/create (InetSocketAddress. "127.0.0.1" 0) 0)
               (.createContext "/collections/swob-stations/items"
                               (reify
                                 HttpHandler
                                 (handle [_ exchange]
                                   (let [reply (.getBytes (json/write-str {"type" "FeatureCollection" "features" []}) "UTF-8")]
                                     (.sendResponseHeaders exchange 200 (alength reply))
                                     (with-open [body (.getResponseBody exchange)]
                                       (.write body reply))))))
               (.createContext "/collections/swob-partner-stations/items"
                               (reify
                                 HttpHandler
                                 (handle [_ exchange]
                                   (let [reply (.getBytes (json/write-str
                                                           {"type"     "FeatureCollection"
                                                            "features" (if (.contains (str (.getQuery (.getRequestURI exchange))) "msc_id=BC_WMB_1029")
                                                                         [{"id"         "BC_WMB_1029"
                                                                           "geometry"   {"type" "Point" "coordinates" [-122.68889 50.91089 1295.0]}
                                                                           "properties" {"iata_id"  "1029"
                                                                                         "name_en"  "FIVE MILE"
                                                                                         "msc_id"   "BC_WMB_1029"
                                                                                         "auto_man" "AUTO"}}]
                                                                         [])})
                                                          "UTF-8")]
                                     (.sendResponseHeaders exchange 200 (alength reply))
                                     (with-open [body (.getResponseBody exchange)]
                                       (.write body reply))))))
               (.createContext "/20261130/WXO-DD/observations/swob-ml/partners/bc-forestry/20261130/1029/2026-11-30-2000-bc-wmb-1029-AUTO-swob.xml"
                               (reify
                                 HttpHandler
                                 (handle [_ exchange]
                                   (let [reply (.getBytes (str "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"no\"?>"
                                                               "<om:ObservationCollection xmlns:om=\"http://www.opengis.net/om/1.0\""
                                                               " xmlns=\"http://dms.ec.gc.ca/schema/point-observation/2.0\">"
                                                               "<om:member><om:Observation>"
                                                               "<om:metadata><set><identification-elements>"
                                                               "<element name=\"msc_id\" uom=\"unitless\" value=\"BC_WMB_1029\"/>"
                                                               "<element name=\"date_tm\" uom=\"datetime\" value=\"2026-11-30T20:00:00.000Z\"/>"
                                                               "</identification-elements></set></om:metadata>"
                                                               "<om:result><elements>"
                                                               "<element name=\"air_temp\" uom=\"°C\" value=\"-3.2\"/>"
                                                               "<element name=\"rel_hum\" uom=\"%\" value=\"88\"/>"
                                                               "</elements></om:result>"
                                                               "</om:Observation></om:member>"
                                                               "</om:ObservationCollection>")
                                                          "UTF-8")]
                                     (.sendResponseHeaders exchange 200 (alength reply))
                                     (with-open [body (.getResponseBody exchange)]
                                       (.write body reply))))))
               (.start))
        uri  (str "http://127.0.0.1:" (.getPort (.getAddress eccc)))]
    (try
      (wiring/with-wiring
        (reify
          wiring/IWiring
          (-source [_ uri timeout-ms observation-normalizer]
            (arch.source.swob-ml/Source uri
                                        uri
                                        timeout-ms
                                        observation-normalizer
                                        (reify
                                          partner-networks/IPartnerNetworks
                                          (networks-of [_ station-directory]
                                            (get {} station-directory #{})))
                                        (reify
                                          clock/IClock
                                          (now-ms [_] 1796070600000))))
          (-observation-normalizer [_ unit-normalizer]
            (arch.observation-normalizer.registry/ObservationNormalizer unit-normalizer))
          (-unit-normalizer [_]
            (arch.unit-normalizer.registry/UnitNormalizer)))
        (is (= observation/unavailable
               (source/retrieve! (arch.source/=>Source uri
                                                       1000
                                                       (arch.observation-normalizer/=>ObservationNormalizer (arch.unit-normalizer/=>UnitNormalizer)))
                                 (station/->station agency/environment-canada "BC_WMB_1029")))))
      (finally
        (.stop eccc 0)))))

(deftest a-station-is-unavailable-while-ecccs-api-cannot-be-reached
  (let [eccc (doto (HttpServer/create (InetSocketAddress. "127.0.0.1" 0) 0)
               (.start))
        uri  (str "http://127.0.0.1:" (.getPort (.getAddress eccc)))]
    (.stop eccc 0)
    (wiring/with-wiring
      (reify
        wiring/IWiring
        (-source [_ uri timeout-ms observation-normalizer]
          (arch.source.swob-ml/Source uri
                                      uri
                                      timeout-ms
                                      observation-normalizer
                                      (reify
                                        partner-networks/IPartnerNetworks
                                        (networks-of [_ _station-directory] #{}))
                                      (reify
                                        clock/IClock
                                        (now-ms [_] 1796070600000))))
        (-observation-normalizer [_ unit-normalizer]
          (arch.observation-normalizer.registry/ObservationNormalizer unit-normalizer))
        (-unit-normalizer [_]
          (arch.unit-normalizer.registry/UnitNormalizer)))
      (is (= observation/unavailable
             (source/retrieve! (arch.source/=>Source uri
                                                     1000
                                                     (arch.observation-normalizer/=>ObservationNormalizer (arch.unit-normalizer/=>UnitNormalizer)))
                               (station/->station agency/environment-canada "8102848")))))))

(deftest the-datamart-is-told-who-is-asking
  ;; The MSC open-data usage policy asks for a meaningful User-Agent.
  (let [asked-by (atom nil)
        eccc     (doto (HttpServer/create (InetSocketAddress. "127.0.0.1" 0) 0)
                   (.createContext "/collections/swob-stations/items"
                                   (reify
                                     HttpHandler
                                     (handle [_ exchange]
                                       (let [reply (.getBytes (json/write-str
                                                               {"type"     "FeatureCollection"
                                                                "features" [{"id"         "8102848"
                                                                             "geometry"   {"type" "Point" "coordinates" [-65.165 45.693611 30.0]}
                                                                             "properties" {"iata_id" "CAMS" "msc_id" "8102848" "auto_man" "AUTO"}}]})
                                                              "UTF-8")]
                                         (.sendResponseHeaders exchange 200 (alength reply))
                                         (with-open [body (.getResponseBody exchange)]
                                           (.write body reply))))))
                   (.createContext "/today/observations/swob-ml/latest/CAMS-AUTO-swob.xml"
                                   (reify
                                     HttpHandler
                                     (handle [_ exchange]
                                       (reset! asked-by (.getFirst (.getRequestHeaders exchange) "User-Agent"))
                                       (.sendResponseHeaders exchange 404 -1)
                                       (.close exchange))))
                   (.start))
        uri      (str "http://127.0.0.1:" (.getPort (.getAddress eccc)))]
    (try
      (wiring/with-wiring
        (reify
          wiring/IWiring
          (-source [_ uri timeout-ms observation-normalizer]
            (arch.source.swob-ml/Source uri
                                        uri
                                        timeout-ms
                                        observation-normalizer
                                        (reify
                                          partner-networks/IPartnerNetworks
                                          (networks-of [_ _station-directory] #{}))
                                        (reify
                                          clock/IClock
                                          (now-ms [_] 1796070600000))))
          (-observation-normalizer [_ unit-normalizer]
            (arch.observation-normalizer.registry/ObservationNormalizer unit-normalizer))
          (-unit-normalizer [_]
            (arch.unit-normalizer.registry/UnitNormalizer)))
        (source/retrieve! (arch.source/=>Source uri
                                                1000
                                                (arch.observation-normalizer/=>ObservationNormalizer (arch.unit-normalizer/=>UnitNormalizer)))
                          (station/->station agency/environment-canada "8102848"))
        (is (= "(pyrecast.org, support@sig-gis.com)" @asked-by)))
      (finally
        (.stop eccc 0)))))
