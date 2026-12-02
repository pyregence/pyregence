(ns pyregence.datatypes.station-list
  "One agency's list of its stations as PyreCast asks for it: where its first
   page is, what reads its pages, and what PyreCast tells the agency when it
   asks.")

(defrecord ^{:doc "An agency's station list, starting at FIRST-PAGE, read by STATION-LIST-PARSER, asked for with HEADERS."}
  StationList [first-page station-list-parser headers])

(defn ->station-list
  "An agency's station list, starting at FIRST-PAGE, read by
   STATION-LIST-PARSER, asked for with HEADERS."
  [first-page station-list-parser headers]
  (->StationList first-page station-list-parser headers))

(defn first-page
  "Where STATION-LIST's first page is."
  [station-list]
  (:first-page station-list))

(defn station-list-parser
  "What reads STATION-LIST's pages."
  [station-list]
  (:station-list-parser station-list))

(defn headers
  "What PyreCast tells the agency when it asks for STATION-LIST's pages."
  [station-list]
  (:headers station-list))
