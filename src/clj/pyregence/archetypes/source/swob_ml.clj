(ns pyregence.archetypes.source.swob-ml
  "ECCC's SWOB-ML station files, as its Datamart serves them: one XML
   document per station per observation.

   A station's file is found by name, never by listing a directory: the MSC
   usage policy asks that listings not be used to look for new data. A core
   station's latest file is named by its IATA id and whether it reports
   automatically or by hand, both of which ECCC's swob-stations collection
   gives. A partner station's files are filed under the network that runs it
   and the day and hour each was observed, and named by its MSC id; its
   directory is its IATA id, which swob-partner-stations gives, and its
   network is learned by partner networks."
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
  "Who PyreCast tells ECCC is asking. The MSC open-data usage policy asks for
   a meaningful User-Agent."
  "(pyrecast.org, support@sig-gis.com)")

(defn- get-request
  "How URL is asked for, with QUERY-PARAMS, the connection and its answer
   each waited on for no longer than TIMEOUT-MS."
  [timeout-ms url query-params]
  {:method             :get
   :url                url
   :query-params       query-params
   :headers            {"User-Agent" asked-by}
   :connection-timeout timeout-ms
   :socket-timeout     timeout-ms
   :throw-exceptions   false})

(def ^:private no-response
  "Stands in for the response of a service that could not be reached."
  {})

(defn- response-to!
  "What ECCC sends back to REQUEST, or no response when it cannot be
   reached."
  [request]
  (try
    (client/request request)
    (catch IOException _
      no-response)))

(defn- served?
  "Whether RESPONSE serves what was asked for."
  [response]
  (= 200 (:status response)))

;;; Finding the station

(defn- station-request
  "How ECCC's COLLECTION at URI is asked for STATION."
  [uri timeout-ms collection station]
  (get-request timeout-ms
           (str uri "/collections/" collection "/items")
           {"f" "json" "msc_id" (station/id station)}))

(defn- listed-properties
  "The properties of the one station RESPONSE lists, or nil when it lists
   none."
  [response]
  (when (served? response)
    (-> (json/read-str (:body response))
        (get "features")
        first
        (get "properties"))))

(defn- core-station!
  "What ECCC's swob-stations at URI says of STATION, or nil when STATION is
   not one of its core stations."
  [uri timeout-ms station]
  (->> (station-request uri timeout-ms "swob-stations" station)
       response-to!
       listed-properties))

(defn- partner-station!
  "What ECCC's swob-partner-stations at URI says of STATION, or nil when
   STATION is not one of its partner stations."
  [uri timeout-ms station]
  (->> (station-request uri timeout-ms "swob-partner-stations" station)
       response-to!
       listed-properties))

(defn- latest-file-url
  "Where the Datamart at DATAMART-URI keeps the latest file of the core
   station whose properties are CORE-STATION."
  [datamart-uri core-station]
  (str datamart-uri "/today/observations/swob-ml/latest/"
       (get core-station "iata_id") "-" (get core-station "auto_man") "-swob.xml"))

(defn- station-directory
  "The directory the Datamart files the partner station whose properties are
   PARTNER-STATION under."
  [partner-station]
  (str/lower-case (get partner-station "iata_id")))

(defn- file-stem
  "The MSC id of the partner station whose properties are PARTNER-STATION, as
   its files spell it: BC_WMB_1029 is bc-wmb-1029."
  [partner-station]
  (-> (get partner-station "msc_id")
      str/lower-case
      (str/replace "_" "-")))

(def ^:private hours-tried
  "How many hours' files are tried for a partner station, this hour's first:
   an hour's file is filed some minutes after the hour, and each hour not yet
   filed costs one more request."
  3)

(defn- hours-back-from
  "The start of the UTC hour NOW, a moment, falls in, and of each hour before
   it, latest first, as many as are tried."
  [now]
  (let [this-hour (moment/start-of-hour now)]
    (map (fn [hours-ago] (moment/hours-before this-hour hours-ago))
         (range hours-tried))))

(defn- day-stamp
  "The UTC day of HOUR, a moment, as the Datamart names its day directories:
   20261130."
  [hour]
  (format "%04d%02d%02d" (moment/utc-year hour) (moment/utc-month hour) (moment/utc-day hour)))

(defn- hour-stamp
  "HOUR, a moment, as the Datamart starts the names of a partner network's
   files: 2026-11-30-2000."
  [hour]
  (format "%04d-%02d-%02d-%02d%02d"
          (moment/utc-year hour) (moment/utc-month hour) (moment/utc-day hour)
          (moment/utc-hour hour) (moment/utc-minute hour)))

(defn- partner-file-url
  "Where the Datamart at DATAMART-URI keeps the file NETWORK filed for the
   partner station whose properties are PARTNER-STATION at HOUR."
  [datamart-uri partner-station network hour]
  (let [day (day-stamp hour)]
    (str datamart-uri "/" day "/WXO-DD/observations/swob-ml/partners/"
         network "/" day "/" (station-directory partner-station) "/"
         (hour-stamp hour) "-" (file-stem partner-station) "-"
         (get partner-station "auto_man") "-swob.xml")))

(defn- partner-file-urls
  "Where the Datamart at DATAMART-URI may keep the latest file of the partner
   station whose properties are PARTNER-STATION, in each of NETWORKS, latest
   hour first."
  [datamart-uri partner-station networks now]
  (for [hour    (hours-back-from now)
        network (sort networks)]
    (partner-file-url datamart-uri partner-station network hour)))

(defn- station-file-urls!
  "Where STATION's latest file may be, in the order to try them: a core
   station's one, or a partner station's, none when ECCC lists STATION as
   neither or its network is not yet known."
  [{:keys [uri timeout-ms datamart-uri partner-networks clock]} station]
  (if-let [core-station (core-station! uri timeout-ms station)]
    [(latest-file-url datamart-uri core-station)]
    (if-let [partner-station (partner-station! uri timeout-ms station)]
      (partner-file-urls datamart-uri
                         partner-station
                         (partner-networks/networks-of partner-networks (station-directory partner-station))
                         (moment/->moment (clock/now-ms clock)))
      [])))

;;; Reading its file

(defn- file-request
  "How the station file at URL is asked for."
  [timeout-ms url]
  (get-request timeout-ms url {}))

(defn- first-served!
  "The response of the first of URLS the Datamart serves, or no response when
   it serves none of them."
  [timeout-ms urls]
  (or (some (fn [url]
              (let [response (response-to! (file-request timeout-ms url))]
                (when (served? response) response)))
            urls)
      no-response))

(defn- observation-in
  "The observation RESPONSE serves, read by OBSERVATION-NORMALIZER, or
   unavailable when it serves none."
  [observation-normalizer response]
  (if (served? response)
    (observation-normalizer/normalize observation-normalizer (:body response))
    observation/unavailable))

(defrecord ^{:doc "A source reading a station's SWOB-ML file from the Datamart at DATAMART-URI, finding the station through ECCC's API at URI, each request waited on for no longer than TIMEOUT-MS, reading the file by OBSERVATION-NORMALIZER, a partner station's network by PARTNER-NETWORKS, and the hour by CLOCK."}
  SwobMlSource [uri datamart-uri timeout-ms observation-normalizer partner-networks clock]
  source/ISource
  (retrieve! [this station]
    (->> (station-file-urls! this station)
         (first-served! timeout-ms)
         (observation-in observation-normalizer))))

(defn Source
  "Named for the concept, as every realization's one exported constructor is."
  [uri datamart-uri timeout-ms observation-normalizer partner-networks clock]
  (->SwobMlSource uri datamart-uri timeout-ms observation-normalizer partner-networks clock))
