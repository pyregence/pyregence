(ns pyregence.weather-stations.catalogue-test
  (:require [clojure.data.json                    :as json]
            [clojure.test                         :refer [deftest is]]
            [pyregence.weather-stations.catalogue :as catalogue])
  (:import [com.sun.net.httpserver HttpHandler HttpServer]
           [java.net InetSocketAddress]))

(def ^:private mechanic-settlement
  {"id"         "8102848"
   "geometry"   {"type" "Point" "coordinates" [-65.165 45.693611 30.0]}
   "properties" {"iata_id" "CAMS" "name" "MECHANIC SETTLEMENT" "msc_id" "8102848" "auto_man" "AUTO"}})

(def ^:private shearwater
  {"id"         "8205090"
   "geometry"   {"type" "Point" "coordinates" [-63.50 44.64 51.0]}
   "properties" {"iata_id" "CYAW" "name" "Shearwater" "msc_id" "8205090" "auto_man" "MAN"}})

(defn- serving
  "A local server answering each path in REPLIES with what its function of the
   query string returns: a body to serve with 200, or nil for 503."
  [replies]
  (let [server (HttpServer/create (InetSocketAddress. "127.0.0.1" 0) 0)]
    (doseq [[path reply] replies]
      (.createContext server path (reify
                                    HttpHandler
                                    (handle [_ exchange]
                                      (if-let [body (reply (str (.getQuery (.getRequestURI exchange))))]
                                        (let [bytes (.getBytes ^String body "UTF-8")]
                                          (.sendResponseHeaders exchange 200 (alength bytes))
                                          (with-open [out (.getResponseBody exchange)]
                                            (.write out bytes)))
                                        (do (.sendResponseHeaders exchange 503 -1)
                                            (.close exchange)))))))
    (.start server)
    server))

(defn- services-at [server]
  (let [uri (str "http://127.0.0.1:" (.getPort (.getAddress server)))]
    {:eccc-api-uri uri :nws-api-uri uri :request-timeout-ms 1000}))

(deftest each-station-eccc-lists-is-listed-by-its-name-and-place
  (is (= [{:agency :eccc :id "8205092" :name "SHEARWATER RCS" :longitude -63.51489 :latitude 44.63592}]
         (:stations (catalogue/eccc-page
                     (json/write-str
                      {"features" [{"geometry"   {"type" "Point" "coordinates" [-63.51489 44.63592 46.655]}
                                    "properties" {"name" "SHEARWATER RCS" "msc_id" "8205092"}}]}))))))

(deftest each-partner-station-eccc-lists-is-listed-by-its-english-name
  (is (= [{:agency :eccc :id "DFO_AZMP-HLX" :name "Halifax" :longitude -63.317 :latitude 44.267}]
         (:stations (catalogue/eccc-page
                     (json/write-str
                      {"features" [{"geometry"   {"type" "Point" "coordinates" [-63.317 44.267 0.0]}
                                    "properties" {"name_en" "Halifax" "name_fr" "Halifax" "msc_id" "DFO_AZMP-HLX"}}]}))))))

(deftest eccc-says-where-its-next-page-of-stations-is
  (is (= "https://api.weather.gc.ca/collections/swob-stations/items?offset=2&lang=en&limit=2"
         (:next (catalogue/eccc-page
                 (json/write-str
                  {"features" []
                   "links"    [{"rel" "self" "href" "https://api.weather.gc.ca/collections/swob-stations/items?lang=en&limit=2"}
                               {"rel" "next" "href" "https://api.weather.gc.ca/collections/swob-stations/items?offset=2&lang=en&limit=2"}]}))))))

(deftest the-nws-lists-only-stations-from-providers-pyrecast-shows-and-not-left-off
  (is (= [{:agency :nws :id "KSAC" :name "Sacramento Executive Airport" :longitude -121.49 :latitude 38.51}]
         (:stations (catalogue/nws-page
                     (json/write-str
                      {"features"   [{"geometry"   {"type" "Point" "coordinates" [-121.49 38.51]}
                                      "properties" {"stationIdentifier" "KSAC" "name" "Sacramento Executive Airport" "provider" "ASOS"}}
                                     {"geometry"   {"type" "Point" "coordinates" [-120.0 39.0]}
                                      "properties" {"stationIdentifier" "KXYZ" "name" "Some Cooperative Station" "provider" "COOP"}}
                                     {"geometry"   {"type" "Point" "coordinates" [-84.0 30.0]}
                                      "properties" {"stationIdentifier" "0007W" "name" "Montford Middle" "provider" "MesoWest"}}]
                       "pagination" {"next" "https://api.weather.gov/stations?cursor=2"}}))))))

(deftest the-nws-says-where-its-next-page-of-stations-is-until-a-page-has-none
  ;; api.weather.gov names a next page even past the last station.
  (is (= "https://api.weather.gov/stations?cursor=2"
         (:next (catalogue/nws-page
                 (json/write-str {"features"   [{"geometry"   {"type" "Point" "coordinates" [-121.49 38.51]}
                                                 "properties" {"stationIdentifier" "KSAC" "provider" "ASOS"}}]
                                  "pagination" {"next" "https://api.weather.gov/stations?cursor=2"}})))))
  (is (nil? (:next (catalogue/nws-page
                    (json/write-str {"features"   []
                                     "pagination" {"next" "https://api.weather.gov/stations?cursor=9"}}))))))

(deftest a-refreshed-catalogue-lists-the-stations-on-every-page
  (let [server (atom nil)]
    (reset! server (serving {"/collections/swob-stations/items"
                             (fn [query]
                               (json/write-str
                                (if (.contains ^String query "offset=1")
                                  {"features" [shearwater]}
                                  {"features" [mechanic-settlement]
                                   "links"    [{"rel"  "next"
                                                "href" (str (:eccc-api-uri (services-at @server))
                                                            "/collections/swob-stations/items?offset=1")}]})))}))
    (try
      (let [stations (atom {})]
        (catalogue/refresh! stations (services-at @server))
        (is (= [{:agency :eccc :id "8102848" :name "MECHANIC SETTLEMENT" :longitude -65.165 :latitude 45.693611}
                {:agency :eccc :id "8205090" :name "Shearwater" :longitude -63.50 :latitude 44.64}]
               (catalogue/stations stations))))
      (finally
        (.stop ^HttpServer @server 0)))))

(deftest a-station-list-that-cannot-be-read-keeps-the-stations-it-last-listed
  ;; Until the next refresh that reads them, which is a day away. The NWS and
  ;; partner lists, never served here, list nothing.
  (let [down?  (atom false)
        server (serving {"/collections/swob-stations/items"
                         (fn [_] (when-not @down? (json/write-str {"features" [mechanic-settlement]})))})]
    (try
      (let [stations (atom {})]
        (catalogue/refresh! stations (services-at server))
        (reset! down? true)
        (catalogue/refresh! stations (services-at server))
        (is (= [{:agency :eccc :id "8102848" :name "MECHANIC SETTLEMENT" :longitude -65.165 :latitude 45.693611}]
               (catalogue/stations stations))))
      (finally
        (.stop server 0)))))

(deftest the-nws-is-asked-to-name-each-stations-provider
  (let [asked  (atom nil)
        server (HttpServer/create (InetSocketAddress. "127.0.0.1" 0) 0)]
    (.createContext server "/stations" (reify
                                         HttpHandler
                                         (handle [_ exchange]
                                           (reset! asked (.getFirst (.getRequestHeaders exchange) "Feature-Flags"))
                                           (.sendResponseHeaders exchange 503 -1)
                                           (.close exchange))))
    (.start server)
    (try
      (catalogue/refresh! (atom {}) (services-at server))
      (is (= "obs_station_provider" @asked))
      (finally
        (.stop server 0)))))
