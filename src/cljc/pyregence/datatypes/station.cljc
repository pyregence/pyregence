(ns pyregence.datatypes.station
  "One weather station, known by the id the agency that runs it gave it.")

(defrecord ^{:doc "The station AGENCY knows by ID."}
  Station [agency id])

(defn ->station
  "The station AGENCY knows by ID."
  [agency id]
  (->Station agency id))

(defn station?
  "Whether X is a station."
  [x]
  (instance? Station x))

(defn id
  "The id STATION's agency knows it by."
  [station]
  (:id station))

(defn agency
  "The agency that runs STATION."
  [station]
  (:agency station))