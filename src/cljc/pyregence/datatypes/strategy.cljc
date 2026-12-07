(ns pyregence.datatypes.strategy
  "How a source is tried, each named once, so a source group can be told how
   persistent to be, and what to accept, without being told how."
  (:require [pyregence.datatypes.moment :as moment]))

(defrecord ^{:doc "One attempt, and whatever it brings back."} Once [])

(defrecord ^{:doc "One attempt, accepting only an observation made no more than
                   MAX-AGE-MS, a long count of milliseconds, before NOW, a
                   moment (pyregence.datatypes.moment)."}
 OnceIfCurrent [now ^long max-age-ms])

(def once
  "One attempt, and whatever it brings back."
  (->Once))

(defn once-if-current-at
  "One attempt, accepting only an observation made no more than MAX-AGE-MS, a
   long count of milliseconds, before NOW, a moment
   (pyregence.datatypes.moment)."
  [now ^long max-age-ms]
  (->OnceIfCurrent now max-age-ms))

(defn- current?
  "Whether AN-OBSERVATION, an observation (pyregence.datatypes.observation),
   was made within the MAX-AGE-MS before the NOW of the once-if-current
   strategy given first."
  [{:keys [now max-age-ms]} an-observation]
  (moment/no-older-than? (moment/from-iso-8601 (:observed-at an-observation)) now max-age-ms))

(defn accepts?
  "Whether STRATEGY, a strategy (pyregence.datatypes.strategy), takes
   AN-OBSERVATION, an observation (pyregence.datatypes.observation) or the
   stand-in for one, as the source's answer."
  [strategy an-observation]
  (and (some? an-observation)
       (or (instance? Once strategy)
           (current? strategy an-observation))))
