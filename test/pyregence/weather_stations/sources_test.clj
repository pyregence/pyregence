(ns pyregence.weather-stations.sources-test
  (:require [clojure.data.json                  :as json]
            [clojure.string                     :as str]
            [clojure.test                       :refer [deftest is]]
            [pyregence.api.partner-networks     :as partner-networks]
            [pyregence.datatypes.moment         :as moment]
            [pyregence.weather-stations.sources :as sources])
  (:import [com.sun.net.httpserver HttpHandler HttpServer]
           [java.net InetSocketAddress]))

(deftest a-station-is-observed-as-ecccs-realtime-collection-last-published-it
  ;; Mechanic Settlement, New Brunswick, as api.weather.gc.ca's swob-realtime
  ;; holds its two latest observations: oldest first, the collection's default
  ;; order, served sorted and cut short only when the query asks.
  (let [observations [{"type"       "Feature"
                       "id"         "2026-11-06-1600-8102848-AUTO-swob.xml"
                       "geometry"   {"type" "Point" "coordinates" [-65.08 46.03 10]}
                       "properties" {"msc_id-value"  "8102848"
                                     "stn_nam-value" "MECHANIC SETTLEMENT"
                                     "date_tm-value" "2026-11-06T16:00:00.000Z"
                                     "air_temp"      14.2
                                     "air_temp-uom"  "°C"
                                     "rel_hum"       98
                                     "rel_hum-uom"   "%"}}
                      {"type"       "Feature"
                       "id"         "2026-11-06-1700-8102848-AUTO-swob.xml"
                       "geometry"   {"type" "Point" "coordinates" [-65.08 46.03 10]}
                       "properties" {"msc_id-value"  "8102848"
                                     "stn_nam-value" "MECHANIC SETTLEMENT"
                                     "date_tm-value" "2026-11-06T17:00:00.000Z"
                                     "air_temp"      15.1
                                     "air_temp-uom"  "°C"
                                     "rel_hum"       100
                                     "rel_hum-uom"   "%"}}]
        eccc         (doto (HttpServer/create (InetSocketAddress. "127.0.0.1" 0) 0)
                       (.createContext "/collections/swob-realtime/items"
                                       (reify
                                         HttpHandler
                                         (handle [_ exchange]
                                           (let [query  (into {}
                                                              (map (fn [parameter] (str/split parameter #"=" 2)))
                                                              (str/split (.getQuery (.getRequestURI exchange)) #"&"))
                                                 served (cond->> (filter (fn [observation]
                                                                           (= (get query "msc_id-value")
                                                                              (get-in observation ["properties" "msc_id-value"])))
                                                                         observations)
                                                          (= "-date_tm-value" (get query "sortby")) reverse
                                                          (contains? query "limit")                 (take (parse-long (get query "limit"))))
                                                 reply  (.getBytes (json/write-str {"type"     "FeatureCollection"
                                                                                    "features" served})
                                                                   "UTF-8")]
                                             (.sendResponseHeaders exchange 200 (alength reply))
                                             (with-open [body (.getResponseBody exchange)]
                                               (.write body reply))))))
                       (.start))]
    (try
      (is (= {:observed-at "2026-11-06T17:00:00.000Z"
              :readings {:air-temperature   {:value 15.1 :unit "°C"}
                         :relative-humidity {:value 100 :unit "%"}}}
             (sources/swob-realtime {:eccc-api-uri (str "http://127.0.0.1:" (.getPort (.getAddress eccc))) :request-timeout-ms 1000} {:agency :eccc :id "8102848"})))
      (finally
        (.stop eccc 0)))))

(deftest ecccs-realtime-collection-is-asked-for-a-stations-latest-observation-alone
  ;; The collection holds hundreds of observations a station: Mechanic
  ;; Settlement matched 707 on 2026-11-30.
  (let [asked (atom nil)
        eccc  (doto (HttpServer/create (InetSocketAddress. "127.0.0.1" 0) 0)
                (.createContext "/collections/swob-realtime/items"
                                (reify
                                  HttpHandler
                                  (handle [_ exchange]
                                    (reset! asked (into {}
                                                        (map (fn [parameter] (str/split parameter #"=" 2)))
                                                        (str/split (.getQuery (.getRequestURI exchange)) #"&")))
                                    (let [reply (.getBytes (json/write-str {"type"     "FeatureCollection"
                                                                            "features" []})
                                                           "UTF-8")]
                                      (.sendResponseHeaders exchange 200 (alength reply))
                                      (with-open [body (.getResponseBody exchange)]
                                        (.write body reply))))))
                (.start))]
    (try
      (sources/swob-realtime {:eccc-api-uri (str "http://127.0.0.1:" (.getPort (.getAddress eccc))) :request-timeout-ms 1000} {:agency :eccc :id "8102848"})
      (is (= "1" (get @asked "limit")))
      (finally
        (.stop eccc 0)))))

(deftest a-station-is-unavailable-while-ecccs-realtime-collection-cannot-serve-it
  (let [eccc (doto (HttpServer/create (InetSocketAddress. "127.0.0.1" 0) 0)
               (.createContext "/collections/swob-realtime/items"
                               (reify
                                 HttpHandler
                                 (handle [_ exchange]
                                   (.sendResponseHeaders exchange 503 -1)
                                   (.close exchange))))
               (.start))]
    (try
      (is (nil? (sources/swob-realtime {:eccc-api-uri (str "http://127.0.0.1:" (.getPort (.getAddress eccc))) :request-timeout-ms 1000} {:agency :eccc :id "8102848"})))
      (finally
        (.stop eccc 0)))))

(deftest a-station-is-unavailable-while-ecccs-realtime-collection-cannot-be-reached
  (let [eccc (doto (HttpServer/create (InetSocketAddress. "127.0.0.1" 0) 0)
               (.start))
        uri  (str "http://127.0.0.1:" (.getPort (.getAddress eccc)))]
    (.stop eccc 0)
    (is (nil? (sources/swob-realtime {:eccc-api-uri uri :request-timeout-ms 1000} {:agency :eccc :id "8102848"})))))

(deftest ecccs-realtime-collection-is-told-who-is-asking
  ;; The MSC open-data usage policy asks for a meaningful User-Agent.
  (let [asked-by (atom nil)
        eccc     (doto (HttpServer/create (InetSocketAddress. "127.0.0.1" 0) 0)
                   (.createContext "/collections/swob-realtime/items"
                                   (reify
                                     HttpHandler
                                     (handle [_ exchange]
                                       (reset! asked-by (.getFirst (.getRequestHeaders exchange) "User-Agent"))
                                       (.sendResponseHeaders exchange 404 -1)
                                       (.close exchange))))
                   (.start))]
    (try
      (sources/swob-realtime {:eccc-api-uri (str "http://127.0.0.1:" (.getPort (.getAddress eccc))) :request-timeout-ms 1000} {:agency :eccc :id "8102848"})
      (is (= "(pyrecast.org, support@sig-gis.com)" @asked-by))
      (finally
        (.stop eccc 0)))))

(deftest a-station-is-observed-as-the-national-weather-service-last-published-it
  ;; Sacramento Executive Airport, as api.weather.gov answers a request for a
  ;; station's latest observation. A station it does not know has no such path.
  (let [nws (doto (HttpServer/create (InetSocketAddress. "127.0.0.1" 0) 0)
              (.createContext "/stations/KSAC/observations/latest"
                              (reify
                                HttpHandler
                                (handle [_ exchange]
                                  (let [reply (.getBytes (json/write-str
                                                          {"type"       "Feature"
                                                           "geometry"   {"type" "Point" "coordinates" [-121.5 38.5]}
                                                           "properties" {"stationId"        "KSAC"
                                                                         "stationName"      "Sacramento Executive Airport"
                                                                         "timestamp"        "2026-11-09T21:10:00+00:00"
                                                                         "temperature"      {"unitCode"       "wmoUnit:degC"
                                                                                             "value"          22
                                                                                             "qualityControl" "V"}
                                                                         "relativeHumidity" {"unitCode"       "wmoUnit:percent"
                                                                                             "value"          46.465665330029
                                                                                             "qualityControl" "V"}}})
                                                         "UTF-8")]
                                    (.sendResponseHeaders exchange 200 (alength reply))
                                    (with-open [body (.getResponseBody exchange)]
                                      (.write body reply))))))
              (.start))]
    (try
      (is (= {:observed-at "2026-11-09T21:10:00+00:00"
              :readings {:air-temperature   {:value 22 :unit "°C"}
                         :relative-humidity {:value 46.465665330029 :unit "%"}}}
             (sources/nws-latest {:nws-api-uri (str "http://127.0.0.1:" (.getPort (.getAddress nws))) :request-timeout-ms 1000} {:agency :nws :id "KSAC"})))
      (finally
        (.stop nws 0)))))

(deftest a-station-is-unavailable-while-the-national-weather-service-cannot-serve-it
  (let [nws (doto (HttpServer/create (InetSocketAddress. "127.0.0.1" 0) 0)
              (.createContext "/stations/KSAC/observations/latest"
                              (reify
                                HttpHandler
                                (handle [_ exchange]
                                  (let [reply (.getBytes (json/write-str
                                                          {"type"   "https://api.weather.gov/problems/ServiceUnavailable"
                                                           "title"  "Service Unavailable"
                                                           "status" 503
                                                           "detail" "The service is temporarily unavailable."})
                                                         "UTF-8")]
                                    (.sendResponseHeaders exchange 503 (alength reply))
                                    (with-open [body (.getResponseBody exchange)]
                                      (.write body reply))))))
              (.start))]
    (try
      (is (nil? (sources/nws-latest {:nws-api-uri (str "http://127.0.0.1:" (.getPort (.getAddress nws))) :request-timeout-ms 1000} {:agency :nws :id "KSAC"})))
      (finally
        (.stop nws 0)))))

(deftest a-station-is-unavailable-while-the-national-weather-service-cannot-be-reached
  (let [nws (doto (HttpServer/create (InetSocketAddress. "127.0.0.1" 0) 0)
              (.start))
        uri (str "http://127.0.0.1:" (.getPort (.getAddress nws)))]
    (.stop nws 0)
    (is (nil? (sources/nws-latest {:nws-api-uri uri :request-timeout-ms 1000} {:agency :nws :id "KSAC"})))))

(deftest the-national-weather-service-is-told-who-is-asking
  ;; api.weather.gov asks every client to name itself in its User-Agent, as
  ;; (website, contact), and may refuse one that does not.
  (let [asked-by (atom nil)
        nws      (doto (HttpServer/create (InetSocketAddress. "127.0.0.1" 0) 0)
                   (.createContext "/stations/KSAC/observations/latest"
                                   (reify
                                     HttpHandler
                                     (handle [_ exchange]
                                       (reset! asked-by (.getFirst (.getRequestHeaders exchange) "User-Agent"))
                                       (.sendResponseHeaders exchange 404 -1)
                                       (.close exchange))))
                   (.start))]
    (try
      (sources/nws-latest {:nws-api-uri (str "http://127.0.0.1:" (.getPort (.getAddress nws))) :request-timeout-ms 1000} {:agency :nws :id "KSAC"})
      (is (= "(pyrecast.org, support@sig-gis.com)" @asked-by))
      (finally
        (.stop nws 0)))))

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
      (is (= {:observed-at "2026-11-30T20:00:00.000Z"
              :readings {:air-temperature   {:value 6.8 :unit "°C"}
                         :relative-humidity {:value 100 :unit "%"}}}
             (sources/swob-ml {:eccc-api-uri uri :eccc-datamart-uri uri :request-timeout-ms 1000}
                              (reify
                                partner-networks/IPartnerNetworks
                                (networks-of [_ _station-directory] #{}))
                              {:agency :eccc :id "8102848"}
                              (moment/->moment 1796070600000))))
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
      (is (= {:observed-at "2026-11-30T20:00:00.000Z"
              :readings {:air-temperature   {:value -3.2 :unit "°C"}
                         :relative-humidity {:value 88 :unit "%"}}}
             (sources/swob-ml {:eccc-api-uri uri :eccc-datamart-uri uri :request-timeout-ms 1000}
                              (reify
                                partner-networks/IPartnerNetworks
                                (networks-of [_ station-directory]
                                  (get {"1029" #{"bc-forestry"}} station-directory #{})))
                              {:agency :eccc :id "BC_WMB_1029"}
                              (moment/->moment 1796070600000))))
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
      (is (= {:observed-at "2026-11-30T23:00:00.000Z"
              :readings {:air-temperature   {:value -3.2 :unit "°C"}
                         :relative-humidity {:value 88 :unit "%"}}}
             (sources/swob-ml {:eccc-api-uri uri :eccc-datamart-uri uri :request-timeout-ms 1000}
                              (reify
                                partner-networks/IPartnerNetworks
                                (networks-of [_ station-directory]
                                  (get {"1029" #{"bc-forestry"}} station-directory #{})))
                              {:agency :eccc :id "BC_WMB_1029"}
                              (moment/->moment 1796085000000))))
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
      (is (nil? (sources/swob-ml {:eccc-api-uri uri :eccc-datamart-uri uri :request-timeout-ms 1000}
                                 (reify
                                   partner-networks/IPartnerNetworks
                                   (networks-of [_ station-directory]
                                     (get {} station-directory #{})))
                                 {:agency :eccc :id "BC_WMB_1029"}
                                 (moment/->moment 1796070600000))))
      (finally
        (.stop eccc 0)))))

(deftest a-station-is-unavailable-while-ecccs-api-cannot-be-reached
  (let [eccc (doto (HttpServer/create (InetSocketAddress. "127.0.0.1" 0) 0)
               (.start))
        uri  (str "http://127.0.0.1:" (.getPort (.getAddress eccc)))]
    (.stop eccc 0)
    (is (nil? (sources/swob-ml {:eccc-api-uri uri :eccc-datamart-uri uri :request-timeout-ms 1000}
                               (reify
                                 partner-networks/IPartnerNetworks
                                 (networks-of [_ _station-directory] #{}))
                               {:agency :eccc :id "8102848"}
                               (moment/->moment 1796070600000))))))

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
      (do (sources/swob-ml {:eccc-api-uri uri :eccc-datamart-uri uri :request-timeout-ms 1000}
                           (reify
                             partner-networks/IPartnerNetworks
                             (networks-of [_ _station-directory] #{}))
                           {:agency :eccc :id "8102848"}
                           (moment/->moment 1796070600000))
          (is (= "(pyrecast.org, support@sig-gis.com)" @asked-by)))
      (finally
        (.stop eccc 0)))))

(def ^:private now (moment/from-iso-8601 "2026-11-06T17:00:00Z"))

(defn- latest-observation-with
  "STATION's latest observation as of `now`, each source answering as
   ANSWERS says: {:swob-realtime ... :swob-ml ... :nws-latest ...}."
  [answers station]
  (with-redefs [sources/swob-realtime (fn [_ _] (:swob-realtime answers))
                sources/swob-ml       (fn [_ _ _ _] (:swob-ml answers))
                sources/nws-latest    (fn [_ _] (:nws-latest answers))]
    (sources/latest-observation {} nil station now)))

(deftest a-canadian-station-with-a-current-realtime-observation-is-observed-through-it
  (let [realtime {:observed-at "2026-11-06T16:00:00Z" :readings {:air-temperature {:value 15.1 :unit "°C"}}}]
    (is (= realtime
           (latest-observation-with {:swob-realtime realtime
                                     :swob-ml       {:observed-at "2026-11-06T15:00:00Z" :readings {}}}
                                    {:agency :eccc :id "8102848"})))))

(deftest a-canadian-station-without-a-realtime-observation-is-observed-through-its-station-file
  (let [station-file {:observed-at "2026-11-06T17:00:00.000Z" :readings {:air-temperature {:value 15.1 :unit "°C"}}}]
    (is (= station-file
           (latest-observation-with {:swob-realtime nil :swob-ml station-file}
                                    {:agency :eccc :id "8102848"})))))

(deftest a-canadian-station-whose-realtime-observation-is-days-old-is-observed-through-its-station-file
  (let [station-file {:observed-at "2026-11-06T16:00:00Z" :readings {:air-temperature {:value 15.1 :unit "°C"}}}]
    (is (= station-file
           (latest-observation-with {:swob-realtime {:observed-at "2026-11-03T16:00:00Z"
                                                     :readings    {:air-temperature {:value 9.0 :unit "°C"}}}
                                     :swob-ml       station-file}
                                    {:agency :eccc :id "8205090"})))))

(deftest a-canadian-station-no-source-observes-has-no-observation
  (is (nil? (latest-observation-with {} {:agency :eccc :id "8102848"}))))

(deftest a-us-station-is-observed-through-the-national-weather-service
  (let [from-the-nws {:observed-at "2026-11-06T17:00:00.000Z" :readings {:air-temperature {:value 15.1 :unit "°C"}}}]
    (is (= from-the-nws
           (latest-observation-with {:nws-latest from-the-nws} {:agency :nws :id "KSAC"})))))
