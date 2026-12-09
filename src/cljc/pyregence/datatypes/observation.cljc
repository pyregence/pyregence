(ns pyregence.datatypes.observation
  (:require [pyregence.datatypes.moment :as moment]))

(defrecord Observation [^String observed-at ^clojure.lang.IPersistentMap readings])

(defrecord NoObservation [^clojure.lang.Keyword reason])

(defn ->observation
  [^String observed-at ^clojure.lang.IPersistentMap readings]
  (->Observation observed-at readings))

(def not-loaded
  (->NoObservation :not-loaded))

(def unreadable
  (->NoObservation :unreadable))

(def unavailable
  (->NoObservation :unavailable))

(defn observed?
  [x]
  (instance? Observation x))

(defn observed-at
  [observation]
  (:observed-at observation))

(defn- observed-moment
  [observation]
  (moment/from-iso-8601 (observed-at observation)))

(defn observed-within?
  [observation now ^long max-age-ms]
  (moment/no-older-than? (observed-moment observation) now max-age-ms))

(defn readings
  [observation]
  (:readings observation))

(defn observation?
  [x]
  (or (instance? Observation x)
      (instance? NoObservation x)))