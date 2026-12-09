(ns pyregence.datatypes.station)

(defrecord Station [agency ^String id])

(defn ->station
  [agency ^String id]
  (->Station agency id))

(defn station?
  [x]
  (instance? Station x))

(defn id
  [station]
  (:id station))

(defn agency
  [station]
  (:agency station))