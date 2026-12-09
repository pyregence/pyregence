(ns pyregence.datatypes.strategy
  (:require [pyregence.datatypes.observation :as observation]))

(defrecord Once [])

(defrecord OnceIfCurrent [now ^long max-age-ms])

(def once
  (->Once))

(defn once-if-current-at
  [now ^long max-age-ms]
  (->OnceIfCurrent now max-age-ms))

(defn- current?
  [{:keys [now max-age-ms]} an-observation]
  (observation/observed-within? an-observation now max-age-ms))

(defn accepts?
  [strategy an-observation]
  (and (observation/observed? an-observation)
       (or (instance? Once strategy)
           (current? strategy an-observation))))
