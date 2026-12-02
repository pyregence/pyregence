(ns pyregence.datatypes.station-list
  "One agency's list of its stations as PyreCast asks for it: where its first
   page is, what reads its pages, and what PyreCast tells the agency when it
   asks.")

(defrecord ^{:doc "An agency's station list, starting at FIRST-PAGE, the
                   absolute String URL of its first page, query included, e.g.
                   \"https://api.weather.gov/stations\", read by
                   STATION-LIST-PARSER, an IStationListParser, asked for with
                   HEADERS, a map of HTTP header name to value, both Strings,
                   e.g. {\"User-Agent\" \"(pyrecast.org, support@sig-gis.com)\"
                   \"Feature-Flags\" \"obs_station_provider\"}."}
  StationList [^String first-page
               station-list-parser
               ^clojure.lang.IPersistentMap headers])

(defn ->station-list
  "An agency's station list, starting at FIRST-PAGE, the absolute String URL
   of its first page, query included, e.g.
   \"https://api.weather.gc.ca/collections/swob-stations/items?f=json&lang=en&limit=5000\",
   read by STATION-LIST-PARSER, an IStationListParser, asked for with HEADERS,
   a map of HTTP header name to value, both Strings, e.g.
   {\"User-Agent\" \"(pyrecast.org, support@sig-gis.com)\"
    \"Feature-Flags\" \"obs_station_provider\"}."
  [^String first-page station-list-parser ^clojure.lang.IPersistentMap headers]
  (->StationList first-page station-list-parser headers))

(defn first-page
  "Where STATION-LIST's first page is, STATION-LIST being
   a station list (pyregence.datatypes.station-list)."
  [station-list]
  (:first-page station-list))

(defn station-list-parser
  "What reads STATION-LIST's pages, STATION-LIST being
   a station list (pyregence.datatypes.station-list)."
  [station-list]
  (:station-list-parser station-list))

(defn headers
  "What PyreCast tells the agency when it asks for STATION-LIST's pages,
   STATION-LIST being a station list (pyregence.datatypes.station-list)."
  [station-list]
  (:headers station-list))
