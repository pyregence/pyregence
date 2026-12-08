(ns pyregence.datatypes.refresh-schedule
  "When the weather stations are next due to be read again: every period, the
   first time at once."
  (:require [pyregence.datatypes.moment :as moment]))

(defrecord ^{:doc "Refreshes every PERIOD-MS, a long count of milliseconds, the last made at LAST-REFRESHED, a moment (pyregence.datatypes.moment), or nil before the first."}
  RefreshSchedule [^long period-ms last-refreshed])

(defn ->refresh-schedule
  "Refreshes every PERIOD-MS, a long count of milliseconds, none made yet."
  [^long period-ms]
  (->RefreshSchedule period-ms nil))

(defn refreshed
  "SCHEDULE, its last refresh made AT, a moment (pyregence.datatypes.moment)."
  [schedule at]
  (assoc schedule :last-refreshed at))

(defn- refreshed-later-than?
  "Whether SCHEDULE's last refresh was made after NOW, a moment
   (pyregence.datatypes.moment): the clock that reckons now has been set
   back past it."
  [schedule now]
  (not (moment/no-older-than? now (:last-refreshed schedule) 0)))

(defn- refreshed-yet?
  "Whether any refresh has been made on SCHEDULE."
  [schedule]
  (some? (:last-refreshed schedule)))

(defn- refreshed-within-a-period?
  "Whether SCHEDULE's last refresh was made no more than a period before NOW,
   a moment (pyregence.datatypes.moment)."
  [schedule now]
  (moment/no-older-than? (:last-refreshed schedule) now (:period-ms schedule)))

(defn due?
  "Whether a refresh is due on SCHEDULE at NOW, a moment
   (pyregence.datatypes.moment): before the first, and once more than a
   period has passed since the last."
  [schedule now]
  (or (not (refreshed-yet? schedule))
      (not (refreshed-within-a-period? schedule now))))

(defn set-back-to
  "SCHEDULE as it stands once its clock is set back to NOW, a moment
   (pyregence.datatypes.moment): a last refresh made after NOW counts as made
   at NOW, so the next is due a period from there rather than a period from
   a moment the clock has not reached. Anything else is left as it is."
  [schedule now]
  (if (and (refreshed-yet? schedule) (refreshed-later-than? schedule now))
    (refreshed schedule now)
    schedule))
