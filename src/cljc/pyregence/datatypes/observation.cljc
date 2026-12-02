(ns pyregence.datatypes.observation
  "What a weather station reported at one moment."
  (:require [pyregence.datatypes.moment :as moment]))

(defrecord ^{:doc "READINGS a station took at OBSERVED-AT."}
  Observation [observed-at readings])

(defrecord ^{:doc "Stands in for an observation there is none of, saying by REASON why."}
  NoObservation [reason])

(defn ->observation
  "READINGS a station took at OBSERVED-AT."
  [observed-at readings]
  (->Observation observed-at readings))

(def not-loaded
  "Stands in for the observation of a station nothing has been heard from."
  (->NoObservation :not-loaded))

(def unreadable
  "Stands in for an observation an agency published in a shape PyreCast cannot read."
  (->NoObservation :unreadable))

(def unavailable
  "Stands in for the observation of a station no source could bring in."
  (->NoObservation :unavailable))

(defn observed?
  "Whether X is what a station reported, rather than a stand-in saying why
   there is nothing."
  [x]
  (instance? Observation x))

(defn observed-at
  "When OBSERVATION was observed."
  [observation]
  (:observed-at observation))

(defn- observed-moment
  "The moment OBSERVATION was observed."
  [observation]
  (moment/from-iso-8601 (observed-at observation)))

(defn observed-within?
  "Whether OBSERVATION was observed no more than MAX-AGE-MS, a long count of
   milliseconds, before NOW, a moment."
  [observation now ^long max-age-ms]
  (moment/no-older-than? (observed-moment observation) now max-age-ms))

(defn readings
  "OBSERVATION's readings, each a quantity under the reading it is."
  [observation]
  (:readings observation))

(defn observation?
  "Whether X is an observation, or stands in for one."
  [x]
  (or (instance? Observation x)
      (instance? NoObservation x)))