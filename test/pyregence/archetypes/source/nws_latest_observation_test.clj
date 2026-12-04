(ns pyregence.archetypes.source.nws-latest-observation-test
  (:require [clojure.data.json                                    :as json]
            [clojure.test                                         :refer [deftest is use-fixtures]]
            [pyregence.api.source                                 :as source]
            [pyregence.archetypes.observation-normalizer          :as arch.observation-normalizer]
            [pyregence.archetypes.observation-normalizer.registry :as arch.observation-normalizer.registry]
            [pyregence.archetypes.source                          :as arch.source]
            [pyregence.archetypes.source.nws-latest-observation   :as arch.source.nws-latest-observation]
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
                            (arch.source.nws-latest-observation/Source uri timeout-ms observation-normalizer))
                          (-observation-normalizer [_ unit-normalizer]
                            (arch.observation-normalizer.registry/ObservationNormalizer unit-normalizer))
                          (-unit-normalizer [_]
                            (arch.unit-normalizer.registry/UnitNormalizer)))
                        (f))))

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
      (is (= (observation/->observation "2026-11-09T21:10:00+00:00"
                                        {:air-temperature   (quantity/->quantity 22 unit/degrees-celsius)
                                         :relative-humidity (quantity/->quantity 46.465665330029 unit/percent)})
             (source/retrieve! (arch.source/=>Source (str "http://127.0.0.1:" (.getPort (.getAddress nws)))
                                                     1000
                                                     (arch.observation-normalizer/=>ObservationNormalizer (arch.unit-normalizer/=>UnitNormalizer)))
                               (station/->station agency/national-weather-service "KSAC"))))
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
      (is (= observation/unavailable
             (source/retrieve! (arch.source/=>Source (str "http://127.0.0.1:" (.getPort (.getAddress nws)))
                                                     1000
                                                     (arch.observation-normalizer/=>ObservationNormalizer (arch.unit-normalizer/=>UnitNormalizer)))
                               (station/->station agency/national-weather-service "KSAC"))))
      (finally
        (.stop nws 0)))))

(deftest a-station-is-unavailable-while-the-national-weather-service-cannot-be-reached
  (let [nws (doto (HttpServer/create (InetSocketAddress. "127.0.0.1" 0) 0)
              (.start))
        uri (str "http://127.0.0.1:" (.getPort (.getAddress nws)))]
    (.stop nws 0)
    (is (= observation/unavailable
           (source/retrieve! (arch.source/=>Source uri
                                                   1000
                                                   (arch.observation-normalizer/=>ObservationNormalizer (arch.unit-normalizer/=>UnitNormalizer)))
                             (station/->station agency/national-weather-service "KSAC"))))))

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
      (source/retrieve! (arch.source/=>Source (str "http://127.0.0.1:" (.getPort (.getAddress nws)))
                                              1000
                                              (arch.observation-normalizer/=>ObservationNormalizer (arch.unit-normalizer/=>UnitNormalizer)))
                        (station/->station agency/national-weather-service "KSAC"))
      (is (= "(pyrecast.org, support@sig-gis.com)" @asked-by))
      (finally
        (.stop nws 0)))))
