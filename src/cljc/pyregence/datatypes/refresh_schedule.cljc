(ns pyregence.datatypes.refresh-schedule
  (:require [pyregence.datatypes.moment :as moment]))

(defrecord RefreshSchedule [^long period-ms ^long retry-ms last-refreshed ^long wait-ms])

(defn ->refresh-schedule
  [^long period-ms ^long retry-ms]
  (->RefreshSchedule period-ms retry-ms nil period-ms))

(defn refreshed
  [schedule at]
  (assoc schedule :last-refreshed at :wait-ms (:period-ms schedule)))

(defn fell-short
  [schedule at]
  (assoc schedule :last-refreshed at :wait-ms (:retry-ms schedule)))

(defn- refreshed-later-than?
  [schedule now]
  (not (moment/no-older-than? now (:last-refreshed schedule) 0)))

(defn- refreshed-yet?
  [schedule]
  (some? (:last-refreshed schedule)))

(defn- refreshed-within-its-wait?
  [schedule now]
  (moment/no-older-than? (:last-refreshed schedule) now (:wait-ms schedule)))

(defn due?
  [schedule now]
  (or (not (refreshed-yet? schedule))
      (not (refreshed-within-its-wait? schedule now))))

(defn set-back-to
  [schedule now]
  (if (and (refreshed-yet? schedule) (refreshed-later-than? schedule now))
    (assoc schedule :last-refreshed now)
    schedule))
