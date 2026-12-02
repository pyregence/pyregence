(ns pyregence.datatypes.observation
  "What a weather station reported at one moment."
  (:require [pyregence.datatypes.moment :as moment]))

(defrecord ^{:doc "READINGS, a map of each reading's Keyword to its quantity
                   (pyregence.datatypes.quantity), such as
                   {:air-temperature
                    (quantity/->quantity 15.1 unit/degrees-celsius)}, a
                   station took at OBSERVED-AT, a String in ISO 8601 with an
                   offset as the agency wrote it, e.g.
                   \"2026-11-06T17:00:00.000Z\" or
                   \"2026-11-09T21:10:00+00:00\"."}
  Observation [^String observed-at ^clojure.lang.IPersistentMap readings])

(defrecord ^{:doc "Stands in for an observation there is none of, saying by
                   REASON, a Keyword, why: :not-loaded, :unreadable or
                   :unavailable, as the stand-ins below give it."}
  NoObservation [^clojure.lang.Keyword reason])

(defn ->observation
  "READINGS, a map of each reading's Keyword to its quantity
   (pyregence.datatypes.quantity), such as
   {:air-temperature (quantity/->quantity 15.1 unit/degrees-celsius)}, a
   station took at OBSERVED-AT, a String in ISO 8601 with an offset as the
   agency wrote it, e.g. \"2026-11-06T17:00:00.000Z\" or
   \"2026-11-09T21:10:00+00:00\"."
  [^String observed-at ^clojure.lang.IPersistentMap readings]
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
  "When OBSERVATION, an observation (pyregence.datatypes.observation), was
   observed."
  [observation]
  (:observed-at observation))

(defn- observed-moment
  "The moment OBSERVATION, an observation (pyregence.datatypes.observation), was
   observed."
  [observation]
  (moment/from-iso-8601 (observed-at observation)))

(defn observed-within?
  "Whether OBSERVATION, an observation (pyregence.datatypes.observation), was
   observed no more than MAX-AGE-MS, a long count of milliseconds, before NOW,
   a moment (pyregence.datatypes.moment)."
  [observation now ^long max-age-ms]
  (moment/no-older-than? (observed-moment observation) now max-age-ms))

(defn readings
  "OBSERVATION's readings, each a quantity under the reading it is,
   OBSERVATION being an observation (pyregence.datatypes.observation)."
  [observation]
  (:readings observation))

(defn observation?
  "Whether X is an observation, or stands in for one."
  [x]
  (or (instance? Observation x)
      (instance? NoObservation x)))