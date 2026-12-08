(ns pyregence.archetypes.station-list-parser.national-weather-service-test
  (:require [clojure.data.json                                                 :as json]
            [clojure.test                                                      :refer [deftest is use-fixtures]]
            [pyregence.api.station-list-parser                                 :as station-list-parser]
            [pyregence.archetypes.station-list-parser                          :as arch.station-list-parser]
            [pyregence.archetypes.station-list-parser.national-weather-service :as arch.station-list-parser.national-weather-service]
            [pyregence.datatypes.agency                                        :as agency]
            [pyregence.datatypes.station                                       :as station]
            [pyregence.datatypes.station-listing                               :as station-listing]
            [pyregence.wiring                                                  :as wiring]))

(use-fixtures :each (fn [f]
                      (wiring/with-wiring
                        (reify
                          wiring/IWiring
                          (-station-list-parser [_]
                            (arch.station-list-parser.national-weather-service/StationListParser #{"ASOS"} #{})))
                        (f))))

(deftest each-station-the-national-weather-service-lists-is-listed-by-its-name-and-place
  (is (= [(station-listing/->station-listing (station/->station agency/national-weather-service "KSAC")
                                             "Sacramento Executive Airport"
                                             -121.49
                                             38.51)]
         (station-list-parser/parse-station-list
          (arch.station-list-parser/=>StationListParser)
          (json/write-str
           {"features"   [{"id"         "https://api.weather.gov/stations/KSAC"
                           "geometry"   {"type" "Point" "coordinates" [-121.49 38.51]}
                           "properties" {"stationIdentifier" "KSAC"
                                         "name"              "Sacramento Executive Airport"
                                         "provider"          "ASOS"}}]
            "pagination" {"next" "https://api.weather.gov/stations?cursor=2"}})))))

(deftest a-station-from-a-provider-pyrecast-does-not-show-is-not-listed
  (is (= []
         (station-list-parser/parse-station-list
          (arch.station-list-parser/=>StationListParser)
          (json/write-str
           {"features"   [{"id"         "https://api.weather.gov/stations/KXYZ"
                           "geometry"   {"type" "Point" "coordinates" [-120.0 39.0]}
                           "properties" {"stationIdentifier" "KXYZ"
                                         "name"              "Some Cooperative Station"
                                         "provider"          "COOP"}}]
            "pagination" {"next" "https://api.weather.gov/stations?cursor=2"}})))))

(deftest a-station-pyrecast-leaves-off-its-map-is-not-listed
  (wiring/with-wiring
    (reify
      wiring/IWiring
      (-station-list-parser [_]
        (arch.station-list-parser.national-weather-service/StationListParser #{"MesoWest"} #{"0007W"})))
    (is (= []
           (station-list-parser/parse-station-list
            (arch.station-list-parser/=>StationListParser)
            (json/write-str
             {"features"   [{"id"         "https://api.weather.gov/stations/0007W"
                             "geometry"   {"type" "Point" "coordinates" [-84.0 30.0]}
                             "properties" {"stationIdentifier" "0007W"
                                           "name"              "Montford Middle"
                                           "provider"          "MesoWest"}}]
              "pagination" {"next" "https://api.weather.gov/stations?cursor=2"}}))))))

(deftest the-national-weather-service-says-where-its-next-page-of-stations-is
  (is (= "https://api.weather.gov/stations?cursor=2"
         (station-list-parser/next-page
          (arch.station-list-parser/=>StationListParser)
          (json/write-str
           {"features"   [{"id"         "https://api.weather.gov/stations/KSAC"
                           "geometry"   {"type" "Point" "coordinates" [-121.49 38.51]}
                           "properties" {"stationIdentifier" "KSAC"
                                         "name"              "Sacramento Executive Airport"
                                         "provider"          "ASOS"}}]
            "pagination" {"next" "https://api.weather.gov/stations?cursor=2"}})))))

(deftest the-national-weather-service-has-no-page-after-one-with-no-stations
  ;; api.weather.gov names a next page even past the last station, and ends
  ;; its list with a page that has none.
  (is (nil? (station-list-parser/next-page
             (arch.station-list-parser/=>StationListParser)
             (json/write-str
              {"features"   []
               "pagination" {"next" "https://api.weather.gov/stations?cursor=9"}})))))

(deftest a-page-of-the-national-weather-services-stations-is-a-station-list
  (is (station-list-parser/station-list?
       (arch.station-list-parser/=>StationListParser)
       (json/write-str
        {"features"   [{"id"         "https://api.weather.gov/stations/KSAC"
                        "geometry"   {"type" "Point" "coordinates" [-121.49 38.51]}
                        "properties" {"stationIdentifier" "KSAC"
                                      "name"              "Sacramento Executive Airport"
                                      "provider"          "ASOS"}}]
         "pagination" {"next" "https://api.weather.gov/stations?cursor=2"}}))))

(deftest an-error-page-served-in-place-of-the-national-weather-services-stations-is-not-a-station-list
  (is (not (station-list-parser/station-list?
            (arch.station-list-parser/=>StationListParser)
            "<html><body><h1>Service temporarily unavailable</h1></body></html>"))))
