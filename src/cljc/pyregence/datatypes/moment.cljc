(ns pyregence.datatypes.moment
  "A moment in time, as PyreCast names one. The platform's own time types --
   java.time on the server, js/Date in the browser -- stay inside this
   namespace, so no other code depends on which one a moment is built on.

   Every A-MOMENT and NOW below is a moment, as `->moment` or
   `from-iso-8601` built it.")

(defrecord ^{:doc "The moment EPOCH-MS milliseconds after the Unix epoch.
                   Private: read through this namespace's functions."}
  Moment [^long epoch-ms])

(def ^:private ms-per-hour
  (* 60 60 1000))

(defn ->moment
  "The moment EPOCH-MS, a long, milliseconds after the Unix epoch, as
   `pyregence.clock/now` reads the present: 1762448400000 is
   2025-11-06T17:00:00Z."
  [^long epoch-ms]
  (->Moment epoch-ms))

(defn from-iso-8601
  "The moment TEXT, a String, writes in ISO 8601 with an offset, as
   \"2025-11-06T17:00:00Z\" or \"2025-11-06T17:00:00.000Z\"."
  [^String text]
  (->moment #?(:clj  (.toEpochMilli (java.time.Instant/parse text))
               :cljs (.getTime (js/Date. text)))))

(defn- epoch-ms
  "How many milliseconds after the Unix epoch A-MOMENT is."
  [a-moment]
  (:epoch-ms a-moment))

(defn iso-8601
  "A-MOMENT written in ISO 8601 in UTC, as \"2025-11-06T17:00:00Z\". The browser writes the milliseconds
   too: \"2025-11-06T17:00:00.000Z\"."
  [a-moment]
  #?(:clj  (str (java.time.Instant/ofEpochMilli (epoch-ms a-moment)))
     :cljs (.toISOString (js/Date. (epoch-ms a-moment)))))

(defn start-of-hour
  "The moment A-MOMENT's UTC hour began."
  [a-moment]
  (->moment (* ms-per-hour (quot (epoch-ms a-moment) ms-per-hour))))

(defn hours-before
  "The moment HOURS, a long, hours before A-MOMENT."
  [a-moment ^long hours]
  (->moment (- (epoch-ms a-moment) (* hours ms-per-hour))))

(defn no-older-than?
  "Whether A-MOMENT came no more than MAX-AGE-MS, a long count of
   milliseconds, before NOW."
  [a-moment now ^long max-age-ms]
  (<= (- (epoch-ms now) (epoch-ms a-moment)) max-age-ms))

(defn- utc-field
  "A-MOMENT's calendar FIELD in UTC, FIELD being one of :year (e.g. 2025),
   :month (1-12), :day (1-31), :hour (0-23) or :minute (0-59)."
  [a-moment ^clojure.lang.Keyword field]
  #?(:clj  (let [utc (.atZone (java.time.Instant/ofEpochMilli (epoch-ms a-moment))
                              java.time.ZoneOffset/UTC)]
             (case field
               :year   (.getYear utc)
               :month  (.getMonthValue utc)
               :day    (.getDayOfMonth utc)
               :hour   (.getHour utc)
               :minute (.getMinute utc)))
     :cljs (let [utc (js/Date. (epoch-ms a-moment))]
             (case field
               :year   (.getUTCFullYear utc)
               :month  (inc (.getUTCMonth utc))
               :day    (.getUTCDate utc)
               :hour   (.getUTCHours utc)
               :minute (.getUTCMinutes utc)))))

(defn utc-year
  "A-MOMENT's year in UTC."
  [a-moment]
  (utc-field a-moment :year))

(defn utc-month
  "A-MOMENT's month in UTC, January being 1."
  [a-moment]
  (utc-field a-moment :month))

(defn utc-day
  "A-MOMENT's day of the month in UTC."
  [a-moment]
  (utc-field a-moment :day))

(defn utc-hour
  "A-MOMENT's hour of the day in UTC, 0-23."
  [a-moment]
  (utc-field a-moment :hour))

(defn utc-minute
  "A-MOMENT's minute of the hour in UTC."
  [a-moment]
  (utc-field a-moment :minute))
