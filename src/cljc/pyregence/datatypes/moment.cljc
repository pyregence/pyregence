(ns pyregence.datatypes.moment)

(defrecord Moment [^long epoch-ms])

(def ^:private ms-per-hour
  (* 60 60 1000))

(defn ->moment
  [^long epoch-ms]
  (->Moment epoch-ms))

(defn from-iso-8601
  [^String text]
  (->moment #?(:clj  (.toEpochMilli (java.time.Instant/parse text))
               :cljs (.getTime (js/Date. text)))))

(defn- epoch-ms
  [a-moment]
  (:epoch-ms a-moment))

(defn iso-8601
  [a-moment]
  #?(:clj  (str (java.time.Instant/ofEpochMilli (epoch-ms a-moment)))
     :cljs (.toISOString (js/Date. (epoch-ms a-moment)))))

(defn start-of-hour
  [a-moment]
  (->moment (* ms-per-hour (quot (epoch-ms a-moment) ms-per-hour))))

(defn hours-before
  [a-moment ^long hours]
  (->moment (- (epoch-ms a-moment) (* hours ms-per-hour))))

(defn no-older-than?
  [a-moment now ^long max-age-ms]
  (<= (- (epoch-ms now) (epoch-ms a-moment)) max-age-ms))

(defn- utc-field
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
  [a-moment]
  (utc-field a-moment :year))

(defn utc-month
  [a-moment]
  (utc-field a-moment :month))

(defn utc-day
  [a-moment]
  (utc-field a-moment :day))

(defn utc-hour
  [a-moment]
  (utc-field a-moment :hour))

(defn utc-minute
  [a-moment]
  (utc-field a-moment :minute))
