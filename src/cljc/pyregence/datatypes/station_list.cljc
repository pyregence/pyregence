(ns pyregence.datatypes.station-list)

(defrecord StationList [^String first-page
               station-list-parser
               ^clojure.lang.IPersistentMap headers])

(defn ->station-list
  [^String first-page station-list-parser ^clojure.lang.IPersistentMap headers]
  (->StationList first-page station-list-parser headers))

(defn first-page
  [station-list]
  (:first-page station-list))

(defn station-list-parser
  [station-list]
  (:station-list-parser station-list))

(defn headers
  [station-list]
  (:headers station-list))
