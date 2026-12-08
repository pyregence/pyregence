(ns pyregence.datatypes.refresh-schedule
  "When the weather stations are next due to be read again: at once, then a
   period after a refresh that read everything, and sooner, after a retry,
   when one fell short."
  (:require [pyregence.datatypes.moment :as moment]))

(defrecord ^{:doc "Refreshes every PERIOD-MS, or RETRY-MS after a refresh that fell short, each a long count of milliseconds; the last made at LAST-REFRESHED, a moment (pyregence.datatypes.moment), or nil before the first, and the next due once more than WAIT-MS has passed since it."}
  RefreshSchedule [^long period-ms ^long retry-ms last-refreshed ^long wait-ms])

(defn ->refresh-schedule
  "Refreshes every PERIOD-MS, or RETRY-MS after one that fell short, each a
   long count of milliseconds; none made yet."
  [^long period-ms ^long retry-ms]
  (->RefreshSchedule period-ms retry-ms nil period-ms))

(defn refreshed
  "SCHEDULE, a refresh that read everything made AT, a moment
   (pyregence.datatypes.moment): the next is due a period from it."
  [schedule at]
  (assoc schedule :last-refreshed at :wait-ms (:period-ms schedule)))

(defn fell-short
  "SCHEDULE, a refresh that could not read everything made AT, a moment
   (pyregence.datatypes.moment): the next is due a retry from it."
  [schedule at]
  (assoc schedule :last-refreshed at :wait-ms (:retry-ms schedule)))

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

(defn- refreshed-within-its-wait?
  "Whether SCHEDULE's last refresh was made no more than its wait, a period
   or a retry, before NOW, a moment (pyregence.datatypes.moment)."
  [schedule now]
  (moment/no-older-than? (:last-refreshed schedule) now (:wait-ms schedule)))

(defn due?
  "Whether a refresh is due on SCHEDULE at NOW, a moment
   (pyregence.datatypes.moment): before the first, and once more than a
   period has passed since a refresh that read everything, or more than a
   retry since one that fell short."
  [schedule now]
  (or (not (refreshed-yet? schedule))
      (not (refreshed-within-its-wait? schedule now))))

(defn set-back-to
  "SCHEDULE as it stands once its clock is set back to NOW, a moment
   (pyregence.datatypes.moment): a last refresh made after NOW counts as made
   at NOW, so the next is due its wait from there rather than from a moment
   the clock has not reached. Anything else is left as it is."
  [schedule now]
  (if (and (refreshed-yet? schedule) (refreshed-later-than? schedule now))
    (assoc schedule :last-refreshed now)
    schedule))
