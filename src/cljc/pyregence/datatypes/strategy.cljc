(ns pyregence.datatypes.strategy
  "How a source is tried, each named once, so a source group can be told how
   persistent to be, and what to accept, without being told how."
  (:require [pyregence.datatypes.observation :as observation]))

(defrecord ^{:doc "One attempt, and whatever it brings back."} Once [])

(defrecord ^{:doc "One attempt, accepting only an observation made no more than
                   MAX-AGE-MS before NOW-MS."}
  OnceIfCurrent [now-ms max-age-ms])

(def once
  "One attempt, and whatever it brings back."
  (->Once))

(defn once-if-current-at
  "One attempt, accepting only an observation made no more than MAX-AGE-MS
   before NOW-MS."
  [now-ms max-age-ms]
  (->OnceIfCurrent now-ms max-age-ms))

(defn- current? [{:keys [now-ms max-age-ms]} an-observation]
  (observation/observed-within? an-observation now-ms max-age-ms))

(defn accepts?
  "Whether STRATEGY takes AN-OBSERVATION as the source's answer."
  [strategy an-observation]
  (and (observation/observed? an-observation)
       (or (instance? Once strategy)
           (current? strategy an-observation))))
