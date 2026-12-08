(ns pyregence.archetypes.station-catalogue.over-the-wire-test
  (:require [clojure.data.json                                           :as json]
            [clojure.test                                                :refer [deftest is]]
            [pyregence.api.station-catalogue                             :as station-catalogue]
            [pyregence.archetypes.station-catalogue                      :as arch.station-catalogue]
            [pyregence.archetypes.station-catalogue.over-the-wire        :as arch.station-catalogue.over-the-wire]
            [pyregence.archetypes.station-list-parser.environment-canada :as arch.station-list-parser.environment-canada]
            [pyregence.archetypes.station-list-parser.national-weather-service :as arch.station-list-parser.national-weather-service]
            [pyregence.datatypes.agency                                  :as agency]
            [pyregence.datatypes.station                                 :as station]
            [pyregence.datatypes.station-list                            :as station-list]
            [pyregence.datatypes.station-listing                         :as station-listing]
            [pyregence.wiring                                            :as wiring])
  (:import [com.sun.net.httpserver HttpHandler HttpServer]
           [java.net InetSocketAddress]))

(deftest a-refreshed-catalogue-lists-each-station-an-agency-lists
  ;; Mechanic Settlement, as api.weather.gc.ca's swob-stations lists it.
  (let [eccc (doto (HttpServer/create (InetSocketAddress. "127.0.0.1" 0) 0)
               (.createContext "/collections/swob-stations/items"
                               (reify
                                 HttpHandler
                                 (handle [_ exchange]
                                   (let [reply (.getBytes (json/write-str
                                                           {"type"     "FeatureCollection"
                                                            "features" [{"id"         "8102848"
                                                                         "geometry"   {"type" "Point" "coordinates" [-65.165 45.693611 30.0]}
                                                                         "properties" {"iata_id"  "CAMS"
                                                                                       "name"     "MECHANIC SETTLEMENT"
                                                                                       "msc_id"   "8102848"
                                                                                       "auto_man" "AUTO"}}]
                                                            "links"    []})
                                                          "UTF-8")]
                                     (.sendResponseHeaders exchange 200 (alength reply))
                                     (with-open [body (.getResponseBody exchange)]
                                       (.write body reply))))))
               (.start))]
    (try
      (wiring/with-wiring
        (reify
          wiring/IWiring
          (-station-catalogue [_]
            (arch.station-catalogue.over-the-wire/StationCatalogue
             [(station-list/->station-list (str "http://127.0.0.1:" (.getPort (.getAddress eccc))
                                                "/collections/swob-stations/items?f=json&lang=en&limit=5000")
                                           (arch.station-list-parser.environment-canada/StationListParser)
                                           {"User-Agent" "(pyrecast.org, support@sig-gis.com)"})]
             1000)))
        (let [catalogue (arch.station-catalogue/=>StationCatalogue)]
          (station-catalogue/refresh-stations! catalogue)
          (is (= [(station-listing/->station-listing (station/->station agency/environment-canada "8102848")
                                                     "MECHANIC SETTLEMENT"
                                                     -65.165
                                                     45.693611)]
                 (station-catalogue/get-stations! catalogue)))))
      (finally
        (.stop eccc 0)))))

(deftest a-refreshed-catalogue-lists-the-stations-on-every-page
  ;; swob-stations, two stations a page, links to its next page until the last.
  (let [eccc (doto (HttpServer/create (InetSocketAddress. "127.0.0.1" 0) 0))
        uri  (str "http://127.0.0.1:" (.getPort (.getAddress eccc)))]
    (.createContext eccc "/collections/swob-stations/items"
                    (reify
                      HttpHandler
                      (handle [_ exchange]
                        (let [second-page? (.contains (str (.getQuery (.getRequestURI exchange))) "offset=1")
                              reply        (.getBytes (json/write-str
                                                       (if second-page?
                                                         {"type"     "FeatureCollection"
                                                          "features" [{"id"         "8205090"
                                                                       "geometry"   {"type" "Point" "coordinates" [-63.50 44.64 51.0]}
                                                                       "properties" {"iata_id" "CYAW" "name" "Shearwater" "msc_id" "8205090" "auto_man" "MAN"}}]
                                                          "links"    []}
                                                         {"type"     "FeatureCollection"
                                                          "features" [{"id"         "8102848"
                                                                       "geometry"   {"type" "Point" "coordinates" [-65.165 45.693611 30.0]}
                                                                       "properties" {"iata_id" "CAMS" "name" "MECHANIC SETTLEMENT" "msc_id" "8102848" "auto_man" "AUTO"}}]
                                                          "links"    [{"rel"  "next"
                                                                       "href" (str uri "/collections/swob-stations/items?f=json&lang=en&limit=1&offset=1")}]}))
                                                      "UTF-8")]
                          (.sendResponseHeaders exchange 200 (alength reply))
                          (with-open [body (.getResponseBody exchange)]
                            (.write body reply))))))
    (.start eccc)
    (try
      (wiring/with-wiring
        (reify
          wiring/IWiring
          (-station-catalogue [_]
            (arch.station-catalogue.over-the-wire/StationCatalogue
             [(station-list/->station-list (str uri "/collections/swob-stations/items?f=json&lang=en&limit=1")
                                           (arch.station-list-parser.environment-canada/StationListParser)
                                           {"User-Agent" "(pyrecast.org, support@sig-gis.com)"})]
             1000)))
        (let [catalogue (arch.station-catalogue/=>StationCatalogue)]
          (station-catalogue/refresh-stations! catalogue)
          (is (= [(station-listing/->station-listing (station/->station agency/environment-canada "8102848")
                                                     "MECHANIC SETTLEMENT"
                                                     -65.165
                                                     45.693611)
                  (station-listing/->station-listing (station/->station agency/environment-canada "8205090")
                                                     "Shearwater"
                                                     -63.50
                                                     44.64)]
                 (station-catalogue/get-stations! catalogue)))))
      (finally
        (.stop eccc 0)))))

(deftest an-agency-that-cannot-list-its-stations-leaves-the-others-listed
  (let [eccc (doto (HttpServer/create (InetSocketAddress. "127.0.0.1" 0) 0)
               (.createContext "/collections/swob-stations/items"
                               (reify
                                 HttpHandler
                                 (handle [_ exchange]
                                   (let [reply (.getBytes (json/write-str
                                                           {"type"     "FeatureCollection"
                                                            "features" [{"id"         "8102848"
                                                                         "geometry"   {"type" "Point" "coordinates" [-65.165 45.693611 30.0]}
                                                                         "properties" {"iata_id" "CAMS" "name" "MECHANIC SETTLEMENT" "msc_id" "8102848" "auto_man" "AUTO"}}]
                                                            "links"    []})
                                                          "UTF-8")]
                                     (.sendResponseHeaders exchange 200 (alength reply))
                                     (with-open [body (.getResponseBody exchange)]
                                       (.write body reply))))))
               (.start))
        nws  (doto (HttpServer/create (InetSocketAddress. "127.0.0.1" 0) 0)
               (.createContext "/stations"
                               (reify
                                 HttpHandler
                                 (handle [_ exchange]
                                   (.sendResponseHeaders exchange 503 -1)
                                   (.close exchange))))
               (.start))]
    (try
      (wiring/with-wiring
        (reify
          wiring/IWiring
          (-station-catalogue [_]
            (arch.station-catalogue.over-the-wire/StationCatalogue
             [(station-list/->station-list (str "http://127.0.0.1:" (.getPort (.getAddress eccc))
                                                "/collections/swob-stations/items?f=json&lang=en&limit=5000")
                                           (arch.station-list-parser.environment-canada/StationListParser)
                                           {"User-Agent" "(pyrecast.org, support@sig-gis.com)"})
              (station-list/->station-list (str "http://127.0.0.1:" (.getPort (.getAddress nws)) "/stations")
                                           (arch.station-list-parser.national-weather-service/StationListParser #{"ASOS"} #{})
                                           {"User-Agent" "(pyrecast.org, support@sig-gis.com)"})]
             1000)))
        (let [catalogue (arch.station-catalogue/=>StationCatalogue)]
          (station-catalogue/refresh-stations! catalogue)
          (is (= [(station-listing/->station-listing (station/->station agency/environment-canada "8102848")
                                                     "MECHANIC SETTLEMENT"
                                                     -65.165
                                                     45.693611)]
                 (station-catalogue/get-stations! catalogue)))))
      (finally
        (.stop eccc 0)
        (.stop nws 0)))))

(deftest an-agency-that-cannot-list-its-stations-keeps-the-stations-it-last-listed
  ;; Until the next refresh that reads them, which is a day away.
  (let [down? (atom false)
        eccc  (doto (HttpServer/create (InetSocketAddress. "127.0.0.1" 0) 0)
                (.createContext "/collections/swob-stations/items"
                                (reify
                                  HttpHandler
                                  (handle [_ exchange]
                                    (if @down?
                                      (do (.sendResponseHeaders exchange 503 -1)
                                          (.close exchange))
                                      (let [reply (.getBytes (json/write-str
                                                              {"type"     "FeatureCollection"
                                                               "features" [{"id"         "8102848"
                                                                            "geometry"   {"type" "Point" "coordinates" [-65.165 45.693611 30.0]}
                                                                            "properties" {"iata_id" "CAMS" "name" "MECHANIC SETTLEMENT" "msc_id" "8102848" "auto_man" "AUTO"}}]
                                                               "links"    []})
                                                             "UTF-8")]
                                        (.sendResponseHeaders exchange 200 (alength reply))
                                        (with-open [body (.getResponseBody exchange)]
                                          (.write body reply)))))))
                (.start))]
    (try
      (wiring/with-wiring
        (reify
          wiring/IWiring
          (-station-catalogue [_]
            (arch.station-catalogue.over-the-wire/StationCatalogue
             [(station-list/->station-list (str "http://127.0.0.1:" (.getPort (.getAddress eccc))
                                                "/collections/swob-stations/items?f=json&lang=en&limit=5000")
                                           (arch.station-list-parser.environment-canada/StationListParser)
                                           {"User-Agent" "(pyrecast.org, support@sig-gis.com)"})]
             1000)))
        (let [catalogue (arch.station-catalogue/=>StationCatalogue)]
          (station-catalogue/refresh-stations! catalogue)
          (reset! down? true)
          (station-catalogue/refresh-stations! catalogue)
          (is (= [(station-listing/->station-listing (station/->station agency/environment-canada "8102848")
                                                     "MECHANIC SETTLEMENT"
                                                     -65.165
                                                     45.693611)]
                 (station-catalogue/get-stations! catalogue)))))
      (finally
        (.stop eccc 0)))))

(deftest an-agency-that-lists-no-stations-at-all-keeps-the-stations-it-last-listed
  ;; api.weather.gov/stations ends its list with a page of no stations. A
  ;; first page with none lists nothing, which no agency PyreCast reads means.
  (let [emptied? (atom false)
        nws      (doto (HttpServer/create (InetSocketAddress. "127.0.0.1" 0) 0))
        uri      (str "http://127.0.0.1:" (.getPort (.getAddress nws)))]
    (.createContext nws "/stations"
                    (reify
                      HttpHandler
                      (handle [_ exchange]
                        (let [past-the-end? (.contains (str (.getQuery (.getRequestURI exchange))) "cursor=")
                              reply         (.getBytes (json/write-str
                                                        {"features"   (if (or @emptied? past-the-end?)
                                                                        []
                                                                        [{"id"         "https://api.weather.gov/stations/KSAC"
                                                                          "geometry"   {"type" "Point" "coordinates" [-121.49 38.51]}
                                                                          "properties" {"stationIdentifier" "KSAC"
                                                                                        "name"              "Sacramento Executive Airport"
                                                                                        "provider"          "ASOS"}}])
                                                         "pagination" {"next" (str uri "/stations?cursor=past-the-end")}})
                                                       "UTF-8")]
                          (.sendResponseHeaders exchange 200 (alength reply))
                          (with-open [body (.getResponseBody exchange)]
                            (.write body reply))))))
    (.start nws)
    (try
      (wiring/with-wiring
        (reify
          wiring/IWiring
          (-station-catalogue [_]
            (arch.station-catalogue.over-the-wire/StationCatalogue
             [(station-list/->station-list (str uri "/stations")
                                           (arch.station-list-parser.national-weather-service/StationListParser #{"ASOS"} #{})
                                           {"User-Agent" "(pyrecast.org, support@sig-gis.com)"})]
             1000)))
        (let [catalogue (arch.station-catalogue/=>StationCatalogue)]
          (station-catalogue/refresh-stations! catalogue)
          (reset! emptied? true)
          (station-catalogue/refresh-stations! catalogue)
          (is (= [(station-listing/->station-listing (station/->station agency/national-weather-service "KSAC")
                                                     "Sacramento Executive Airport"
                                                     -121.49
                                                     38.51)]
                 (station-catalogue/get-stations! catalogue)))))
      (finally
        (.stop nws 0)))))

(deftest a-refresh-that-reads-every-station-list-says-so
  (let [eccc (doto (HttpServer/create (InetSocketAddress. "127.0.0.1" 0) 0)
               (.createContext "/collections/swob-stations/items"
                               (reify
                                 HttpHandler
                                 (handle [_ exchange]
                                   (let [reply (.getBytes (json/write-str
                                                           {"type"     "FeatureCollection"
                                                            "features" [{"id"         "8102848"
                                                                         "geometry"   {"type" "Point" "coordinates" [-65.165 45.693611 30.0]}
                                                                         "properties" {"iata_id" "CAMS" "name" "MECHANIC SETTLEMENT" "msc_id" "8102848" "auto_man" "AUTO"}}]
                                                            "links"    []})
                                                          "UTF-8")]
                                     (.sendResponseHeaders exchange 200 (alength reply))
                                     (with-open [body (.getResponseBody exchange)]
                                       (.write body reply))))))
               (.start))]
    (try
      (wiring/with-wiring
        (reify
          wiring/IWiring
          (-station-catalogue [_]
            (arch.station-catalogue.over-the-wire/StationCatalogue
             [(station-list/->station-list (str "http://127.0.0.1:" (.getPort (.getAddress eccc))
                                                "/collections/swob-stations/items?f=json&lang=en&limit=5000")
                                           (arch.station-list-parser.environment-canada/StationListParser)
                                           {"User-Agent" "(pyrecast.org, support@sig-gis.com)"})]
             1000)))
        (is (true? (station-catalogue/refresh-stations! (arch.station-catalogue/=>StationCatalogue)))))
      (finally
        (.stop eccc 0)))))

(deftest a-refresh-that-cannot-read-a-station-list-says-it-fell-short
  (let [eccc (doto (HttpServer/create (InetSocketAddress. "127.0.0.1" 0) 0)
               (.createContext "/collections/swob-stations/items"
                               (reify
                                 HttpHandler
                                 (handle [_ exchange]
                                   (.sendResponseHeaders exchange 503 -1)
                                   (.close exchange))))
               (.start))]
    (try
      (wiring/with-wiring
        (reify
          wiring/IWiring
          (-station-catalogue [_]
            (arch.station-catalogue.over-the-wire/StationCatalogue
             [(station-list/->station-list (str "http://127.0.0.1:" (.getPort (.getAddress eccc))
                                                "/collections/swob-stations/items?f=json&lang=en&limit=5000")
                                           (arch.station-list-parser.environment-canada/StationListParser)
                                           {"User-Agent" "(pyrecast.org, support@sig-gis.com)"})]
             1000)))
        (is (false? (station-catalogue/refresh-stations! (arch.station-catalogue/=>StationCatalogue)))))
      (finally
        (.stop eccc 0)))))
