(ns pyregence.archetypes.source.swob-ml
  "Station files are found by name, never by listing a directory: the MSC usage
   policy forbids using listings to find new data."
  (:require [clj-http.client                      :as client]
            [clojure.data.json                    :as json]
            [clojure.string                       :as str]
            [pyregence.api.observation-normalizer :as observation-normalizer]
            [pyregence.api.partner-networks       :as partner-networks]
            [pyregence.api.source                 :as source]
            [pyregence.clock                      :as clock]
            [pyregence.datatypes.moment           :as moment]
            [pyregence.datatypes.observation      :as observation]
            [pyregence.datatypes.station          :as station])
  (:import [java.io IOException]))

(def ^:private asked-by
  "Sent as the User-Agent: the MSC usage policy requires a meaningful one."
  "(pyrecast.org, support@sig-gis.com)")

(defn- get-request
  [^long timeout-ms ^String url ^clojure.lang.IPersistentMap query-params]
  {:method             :get
   :url                url
   :query-params       query-params
   :headers            {"User-Agent" asked-by}
   :connection-timeout timeout-ms
   :socket-timeout     timeout-ms
   :throw-exceptions   false})

(def ^:private no-response
  {})

(defn- response-to!
  [^clojure.lang.IPersistentMap request]
  (try
    (client/request request)
    (catch IOException _
      no-response)))

(defn- served?
  [^clojure.lang.IPersistentMap response]
  (= 200 (:status response)))

(defn- station-request
  [^String uri ^long timeout-ms ^String collection station]
  (get-request timeout-ms
           (str uri "/collections/" collection "/items")
           {"f" "json" "msc_id" (station/id station)}))

(defn- listed-properties
  [^clojure.lang.IPersistentMap response]
  (when (served? response)
    (-> (json/read-str (:body response))
        (get "features")
        first
        (get "properties"))))

(defn- core-station!
  [^String uri ^long timeout-ms station]
  (->> (station-request uri timeout-ms "swob-stations" station)
       response-to!
       listed-properties))

(defn- partner-station!
  [^String uri ^long timeout-ms station]
  (->> (station-request uri timeout-ms "swob-partner-stations" station)
       response-to!
       listed-properties))

(defn- latest-file-url
  [^String datamart-uri ^clojure.lang.IPersistentMap core-station]
  (str datamart-uri "/today/observations/swob-ml/latest/"
       (get core-station "iata_id") "-" (get core-station "auto_man") "-swob.xml"))

(defn- station-directory
  [^clojure.lang.IPersistentMap partner-station]
  (str/lower-case (get partner-station "iata_id")))

(defn- file-stem
  [^clojure.lang.IPersistentMap partner-station]
  (-> (get partner-station "msc_id")
      str/lower-case
      (str/replace "_" "-")))

(def ^:private hours-tried
  "Each hour tried costs another request to ECCC."
  3)

(defn- hours-back-from
  [now]
  (let [this-hour (moment/start-of-hour now)]
    (map (fn [hours-ago] (moment/hours-before this-hour hours-ago))
         (range hours-tried))))

(defn- day-stamp
  [hour]
  (format "%04d%02d%02d" (moment/utc-year hour) (moment/utc-month hour) (moment/utc-day hour)))

(defn- hour-stamp
  [hour]
  (format "%04d-%02d-%02d-%02d%02d"
          (moment/utc-year hour) (moment/utc-month hour) (moment/utc-day hour)
          (moment/utc-hour hour) (moment/utc-minute hour)))

(defn- partner-file-url
  [^String datamart-uri ^clojure.lang.IPersistentMap partner-station ^String network hour]
  (let [day (day-stamp hour)]
    (str datamart-uri "/" day "/WXO-DD/observations/swob-ml/partners/"
         network "/" day "/" (station-directory partner-station) "/"
         (hour-stamp hour) "-" (file-stem partner-station) "-"
         (get partner-station "auto_man") "-swob.xml")))

(defn- partner-file-urls
  [^String datamart-uri ^clojure.lang.IPersistentMap partner-station networks now]
  (for [hour    (hours-back-from now)
        network (sort networks)]
    (partner-file-url datamart-uri partner-station network hour)))

(defn- station-file-urls!
  [{:keys [uri timeout-ms datamart-uri partner-networks clock]} station]
  (if-let [core-station (core-station! uri timeout-ms station)]
    [(latest-file-url datamart-uri core-station)]
    (if-let [partner-station (partner-station! uri timeout-ms station)]
      (partner-file-urls datamart-uri
                         partner-station
                         (partner-networks/networks-of partner-networks (station-directory partner-station))
                         (moment/->moment (clock/now-ms clock)))
      [])))

(defn- file-request
  [^long timeout-ms ^String url]
  (get-request timeout-ms url {}))

(defn- first-served!
  [^long timeout-ms ^clojure.lang.Sequential urls]
  (or (some (fn [url]
              (let [response (response-to! (file-request timeout-ms url))]
                (when (served? response) response)))
            urls)
      no-response))

(defn- observation-in
  [observation-normalizer ^clojure.lang.IPersistentMap response]
  (if (served? response)
    (observation-normalizer/normalize observation-normalizer (:body response))
    observation/unavailable))

(defrecord SwobMlSource [^String uri ^String datamart-uri ^long timeout-ms observation-normalizer partner-networks clock]
  source/ISource
  (retrieve! [this station]
    (->> (station-file-urls! this station)
         (first-served! timeout-ms)
         (observation-in observation-normalizer))))

(defn Source
  [^String uri ^String datamart-uri ^Long timeout-ms observation-normalizer partner-networks clock]
  (->SwobMlSource uri datamart-uri timeout-ms observation-normalizer partner-networks clock))
