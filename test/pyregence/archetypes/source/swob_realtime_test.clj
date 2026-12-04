(ns pyregence.archetypes.source.swob-realtime-test
  (:require [clojure.data.json                                    :as json]
            [clojure.string                                       :as str]
            [clojure.test                                         :refer [deftest is use-fixtures]]
            [pyregence.api.source                                 :as source]
            [pyregence.archetypes.observation-normalizer          :as arch.observation-normalizer]
            [pyregence.archetypes.observation-normalizer.registry :as arch.observation-normalizer.registry]
            [pyregence.archetypes.source                          :as arch.source]
            [pyregence.archetypes.source.swob-realtime            :as arch.source.swob-realtime]
            [pyregence.archetypes.unit-normalizer                 :as arch.unit-normalizer]
            [pyregence.archetypes.unit-normalizer.registry        :as arch.unit-normalizer.registry]
            [pyregence.datatypes.agency                           :as agency]
            [pyregence.datatypes.observation                      :as observation]
            [pyregence.datatypes.quantity                         :as quantity]
            [pyregence.datatypes.station                          :as station]
            [pyregence.datatypes.unit                             :as unit]
            [pyregence.wiring                                     :as wiring])
  (:import [com.sun.net.httpserver HttpHandler HttpServer]
           [java.net InetSocketAddress]))

(use-fixtures :each (fn [f]
                      (wiring/with-wiring
                        (reify
                          wiring/IWiring
                          (-source [_ uri timeout-ms observation-normalizer]
                            (arch.source.swob-realtime/Source uri timeout-ms observation-normalizer))
                          (-observation-normalizer [_ unit-normalizer]
                            (arch.observation-normalizer.registry/ObservationNormalizer unit-normalizer))
                          (-unit-normalizer [_]
                            (arch.unit-normalizer.registry/UnitNormalizer)))
                        (f))))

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
      (is (= (observation/->observation "2026-11-06T17:00:00.000Z"
                                        {:air-temperature   (quantity/->quantity 15.1 unit/degrees-celsius)
                                         :relative-humidity (quantity/->quantity 100 unit/percent)})
             (source/retrieve! (arch.source/=>Source (str "http://127.0.0.1:" (.getPort (.getAddress eccc)))
                                                     1000
                                                     (arch.observation-normalizer/=>ObservationNormalizer (arch.unit-normalizer/=>UnitNormalizer)))
                               (station/->station agency/environment-canada "8102848"))))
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
      (source/retrieve! (arch.source/=>Source (str "http://127.0.0.1:" (.getPort (.getAddress eccc)))
                                              1000
                                              (arch.observation-normalizer/=>ObservationNormalizer (arch.unit-normalizer/=>UnitNormalizer)))
                        (station/->station agency/environment-canada "8102848"))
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
      (is (= observation/unavailable
             (source/retrieve! (arch.source/=>Source (str "http://127.0.0.1:" (.getPort (.getAddress eccc)))
                                                     1000
                                                     (arch.observation-normalizer/=>ObservationNormalizer (arch.unit-normalizer/=>UnitNormalizer)))
                               (station/->station agency/environment-canada "8102848"))))
      (finally
        (.stop eccc 0)))))

(deftest a-station-is-unavailable-while-ecccs-realtime-collection-cannot-be-reached
  (let [eccc (doto (HttpServer/create (InetSocketAddress. "127.0.0.1" 0) 0)
               (.start))
        uri  (str "http://127.0.0.1:" (.getPort (.getAddress eccc)))]
    (.stop eccc 0)
    (is (= observation/unavailable
           (source/retrieve! (arch.source/=>Source uri
                                                   1000
                                                   (arch.observation-normalizer/=>ObservationNormalizer (arch.unit-normalizer/=>UnitNormalizer)))
                             (station/->station agency/environment-canada "8102848"))))))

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
      (source/retrieve! (arch.source/=>Source (str "http://127.0.0.1:" (.getPort (.getAddress eccc)))
                                              1000
                                              (arch.observation-normalizer/=>ObservationNormalizer (arch.unit-normalizer/=>UnitNormalizer)))
                        (station/->station agency/environment-canada "8102848"))
      (is (= "(pyrecast.org, support@sig-gis.com)" @asked-by))
      (finally
        (.stop eccc 0)))))
