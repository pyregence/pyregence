(ns pyregence.archetypes.station-list-parser.environment-canada-test
  (:require [clojure.data.json                                           :as json]
            [clojure.test                                                :refer [deftest is use-fixtures]]
            [pyregence.api.station-list-parser                           :as station-list-parser]
            [pyregence.archetypes.station-list-parser                    :as arch.station-list-parser]
            [pyregence.archetypes.station-list-parser.environment-canada :as arch.station-list-parser.environment-canada]
            [pyregence.datatypes.agency                                  :as agency]
            [pyregence.datatypes.station                                 :as station]
            [pyregence.datatypes.station-listing                         :as station-listing]
            [pyregence.wiring                                            :as wiring]))

(use-fixtures :each (fn [f]
                      (wiring/with-wiring
                        (reify
                          wiring/IWiring
                          (-station-list-parser [_]
                            (arch.station-list-parser.environment-canada/StationListParser)))
                        (f))))

(deftest each-station-eccc-lists-is-listed-by-its-name-and-place
  (is (= [(station-listing/->station-listing (station/->station agency/environment-canada "8205092")
                                             "SHEARWATER RCS"
                                             -63.51489
                                             44.63592)]
         (station-list-parser/parse-station-list
          (arch.station-list-parser/=>StationListParser)
          (json/write-str
           {"type"     "FeatureCollection"
            "features" [{"id"         "8205092"
                         "geometry"   {"type" "Point" "coordinates" [-63.51489 44.63592 46.655]}
                         "properties" {"iata_id"            "CAAW"
                                       "name"               "SHEARWATER RCS"
                                       "msc_id"             "8205092"
                                       "data_provider"      "MSC"
                                       "province_territory" "Nova Scotia"}}]
            "links"    [{"rel"  "next"
                         "href" "https://api.weather.gc.ca/collections/swob-stations/items?offset=2&lang=en&limit=2"}]})))))

(deftest eccc-says-where-its-next-page-of-stations-is
  (is (= "https://api.weather.gc.ca/collections/swob-stations/items?offset=2&lang=en&limit=2"
         (station-list-parser/next-page
          (arch.station-list-parser/=>StationListParser)
          (json/write-str
           {"type"     "FeatureCollection"
            "features" [{"id"         "8205092"
                         "geometry"   {"type" "Point" "coordinates" [-63.51489 44.63592 46.655]}
                         "properties" {"iata_id"            "CAAW"
                                       "name"               "SHEARWATER RCS"
                                       "msc_id"             "8205092"
                                       "data_provider"      "MSC"
                                       "province_territory" "Nova Scotia"}}]
            "links"    [{"rel"  "self"
                         "href" "https://api.weather.gc.ca/collections/swob-stations/items?lang=en&limit=2"}
                        {"rel"  "next"
                         "href" "https://api.weather.gc.ca/collections/swob-stations/items?offset=2&lang=en&limit=2"}]})))))

(deftest each-partner-station-eccc-lists-is-listed-by-its-english-name
  (is (= [(station-listing/->station-listing (station/->station agency/environment-canada "DFO_AZMP-HLX")
                                             "Halifax"
                                             -63.317
                                             44.267)]
         (station-list-parser/parse-station-list
          (arch.station-list-parser/=>StationListParser)
          (json/write-str
           {"type"     "FeatureCollection"
            "features" [{"id"         "DFO_AZMP-HLX"
                         "geometry"   {"type" "Point" "coordinates" [-63.317 44.267 0.0]}
                         "properties" {"iata_id"            "AZMP-HLX"
                                       "name_fr"            "Halifax"
                                       "name_en"            "Halifax"
                                       "msc_id"             "DFO_AZMP-HLX"
                                       "province_territory" "NS"}}]
            "links"    [{"rel"  "next"
                         "href" "https://api.weather.gc.ca/collections/swob-partner-stations/items?offset=2&lang=en&limit=2"}]})))))

(deftest a-page-of-ecccs-stations-is-a-station-list
  (is (station-list-parser/station-list?
       (arch.station-list-parser/=>StationListParser)
       (json/write-str
        {"type"     "FeatureCollection"
         "features" [{"type"       "Feature"
                      "geometry"   {"type" "Point" "coordinates" [-63.5 44.64 4.0]}
                      "properties" {"msc_id" "8205090" "name" "Shearwater"}}]
         "links"    []}))))

(deftest an-error-page-served-in-place-of-ecccs-stations-is-not-a-station-list
  (is (not (station-list-parser/station-list?
            (arch.station-list-parser/=>StationListParser)
            "<html><body><h1>Service temporarily unavailable</h1></body></html>"))))
