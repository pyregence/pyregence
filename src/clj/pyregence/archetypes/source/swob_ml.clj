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
   each waited on for no longer than TIMEOUT-MS. URL is either a collection's
   items URL on ECCC's API, e.g.
   \"https://api.weather.gc.ca/collections/swob-stations/items\", or a
   station file's full URL on the Datamart, e.g.
   \"https://dd.weather.gc.ca/today/observations/swob-ml/latest/CAMS-AUTO-swob.xml\".
   QUERY-PARAMS maps each query parameter's name to its value, e.g.
   {\"f\" \"json\" \"msc_id\" \"8102848\"}, or {} for none."
  [^long timeout-ms ^String url ^clojure.lang.IPersistentMap query-params]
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
   reached. REQUEST is a clj-http request map as get-request builds it:
   :method, :url, :query-params, :headers, :connection-timeout and
   :socket-timeout in milliseconds, and :throw-exceptions false."
  [^clojure.lang.IPersistentMap request]
  (try
    (client/request request)
    (catch IOException _
      no-response)))

(defn- served?
  "Whether RESPONSE, a clj-http response, serves what was asked for: read
   here, :status, the HTTP status code, 200 when served; absent from the
   empty no-response."
  [^clojure.lang.IPersistentMap response]
  (= 200 (:status response)))

;;; Finding the station

(defn- station-request
  "How ECCC's COLLECTION at URI is asked for STATION, a station
   (pyregence.datatypes.station) whose id is ECCC's msc_id, e.g. \"8102848\"
   or \"BC_WMB_1029\". URI is the API's base URI with no trailing slash,
   e.g. \"https://api.weather.gc.ca\"; COLLECTION is \"swob-stations\" or
   \"swob-partner-stations\"."
  [^String uri ^long timeout-ms ^String collection station]
  (get-request timeout-ms
           (str uri "/collections/" collection "/items")
           {"f" "json" "msc_id" (station/id station)}))

(defn- listed-properties
  "The properties of the one station RESPONSE, a clj-http response, lists,
   or nil when it lists none. Read here: :status, 200 when served, and :body,
   a String holding a GeoJSON FeatureCollection whose first feature's
   \"properties\" are the station's."
  [^clojure.lang.IPersistentMap response]
  (when (served? response)
    (-> (json/read-str (:body response))
        (get "features")
        first
        (get "properties"))))

(defn- core-station!
  "What ECCC's swob-stations at URI says of STATION, a station
   (pyregence.datatypes.station), or nil when STATION is not one of its core
   stations. URI is the API's base URI with no trailing slash, e.g.
   \"https://api.weather.gc.ca\"."
  [^String uri ^long timeout-ms station]
  (->> (station-request uri timeout-ms "swob-stations" station)
       response-to!
       listed-properties))

(defn- partner-station!
  "What ECCC's swob-partner-stations at URI says of STATION, a station
   (pyregence.datatypes.station), or nil when STATION is not one of its
   partner stations. URI is the API's base URI with no trailing slash, e.g.
   \"https://api.weather.gc.ca\"."
  [^String uri ^long timeout-ms station]
  (->> (station-request uri timeout-ms "swob-partner-stations" station)
       response-to!
       listed-properties))

(defn- latest-file-url
  "Where the Datamart at DATAMART-URI keeps the latest file of the core
   station whose properties are CORE-STATION, a map with ECCC's string
   keys. DATAMART-URI is the Datamart's base URI with no trailing slash, e.g.
   \"https://dd.weather.gc.ca\". Read here: \"iata_id\", e.g. \"CAMS\", and
   \"auto_man\", \"AUTO\" or \"MAN\"."
  [^String datamart-uri ^clojure.lang.IPersistentMap core-station]
  (str datamart-uri "/today/observations/swob-ml/latest/"
       (get core-station "iata_id") "-" (get core-station "auto_man") "-swob.xml"))

(defn- station-directory
  "The directory the Datamart files the partner station whose properties are
   PARTNER-STATION, a map with ECCC's string keys, under. Read here:
   \"iata_id\", e.g. \"1029\"."
  [^clojure.lang.IPersistentMap partner-station]
  (str/lower-case (get partner-station "iata_id")))

(defn- file-stem
  "The MSC id of the partner station whose properties are PARTNER-STATION, a
   map with ECCC's string keys, as its files spell it: BC_WMB_1029 is
   bc-wmb-1029. Read here: \"msc_id\", e.g. \"BC_WMB_1029\"."
  [^clojure.lang.IPersistentMap partner-station]
  (-> (get partner-station "msc_id")
      str/lower-case
      (str/replace "_" "-")))

(def ^:private hours-tried
  "How many hours' files are tried for a partner station, this hour's first:
   an hour's file is filed some minutes after the hour, and each hour not yet
   filed costs one more request."
  3)

(defn- hours-back-from
  "The start of the UTC hour NOW, a moment (pyregence.datatypes.moment),
   falls in, and of each hour before it, latest first, as many as are tried."
  [now]
  (let [this-hour (moment/start-of-hour now)]
    (map (fn [hours-ago] (moment/hours-before this-hour hours-ago))
         (range hours-tried))))

(defn- day-stamp
  "The UTC day of HOUR, a moment (pyregence.datatypes.moment), as the
   Datamart names its day directories: 20261130."
  [hour]
  (format "%04d%02d%02d" (moment/utc-year hour) (moment/utc-month hour) (moment/utc-day hour)))

(defn- hour-stamp
  "HOUR, a moment (pyregence.datatypes.moment), as the Datamart starts the
   names of a partner network's files: 2026-11-30-2000."
  [hour]
  (format "%04d-%02d-%02d-%02d%02d"
          (moment/utc-year hour) (moment/utc-month hour) (moment/utc-day hour)
          (moment/utc-hour hour) (moment/utc-minute hour)))

(defn- partner-file-url
  "Where the Datamart at DATAMART-URI keeps the file NETWORK filed for the
   partner station whose properties are PARTNER-STATION, a map with ECCC's
   string keys, at HOUR, a moment (pyregence.datatypes.moment).
   DATAMART-URI is the Datamart's base URI with no trailing slash, e.g.
   \"https://dd.weather.gc.ca\"; NETWORK is a Datamart partner-network
   directory name, e.g. \"bc-forestry\". Read here: \"iata_id\", e.g.
   \"1029\", \"msc_id\", e.g. \"BC_WMB_1029\", and \"auto_man\", \"AUTO\" or
   \"MAN\"."
  [^String datamart-uri ^clojure.lang.IPersistentMap partner-station ^String network hour]
  (let [day (day-stamp hour)]
    (str datamart-uri "/" day "/WXO-DD/observations/swob-ml/partners/"
         network "/" day "/" (station-directory partner-station) "/"
         (hour-stamp hour) "-" (file-stem partner-station) "-"
         (get partner-station "auto_man") "-swob.xml")))

(defn- partner-file-urls
  "Where the Datamart at DATAMART-URI may keep the latest file of the partner
   station whose properties are PARTNER-STATION, a map with ECCC's string
   keys, in each of NETWORKS, a collection of network names, latest hour
   first, counting back from NOW, a moment (pyregence.datatypes.moment).
   DATAMART-URI is the Datamart's base URI with no trailing slash, e.g.
   \"https://dd.weather.gc.ca\"; each network is a Datamart partner-network
   directory name, e.g. #{\"bc-forestry\"}; PARTNER-STATION is read for
   \"iata_id\", \"msc_id\" and \"auto_man\", as partner-file-url says."
  [^String datamart-uri ^clojure.lang.IPersistentMap partner-station networks now]
  (for [hour    (hours-back-from now)
        network (sort networks)]
    (partner-file-url datamart-uri partner-station network hour)))

(defn- station-file-urls!
  "Where STATION's latest file may be, in the order to try them: a core
   station's one, or a partner station's, none when ECCC lists STATION as
   neither or its network is not yet known. STATION is a station
   (pyregence.datatypes.station); the first argument is the SwobMlSource
   being asked, read for its fields."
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
  "How the station file at URL is asked for. URL is a station file's full
   URL on the Datamart, e.g.
   \"https://dd.weather.gc.ca/today/observations/swob-ml/latest/CAMS-AUTO-swob.xml\"."
  [^long timeout-ms ^String url]
  (get-request timeout-ms url {}))

(defn- first-served!
  "The response of the first of URLS the Datamart serves, or no response when
   it serves none of them. Each of URLS is a station file's full URL on the
   Datamart, e.g.
   \"https://dd.weather.gc.ca/today/observations/swob-ml/latest/CAMS-AUTO-swob.xml\"
   or
   \"https://dd.weather.gc.ca/20261130/WXO-DD/observations/swob-ml/partners/bc-forestry/20261130/1029/2026-11-30-2000-bc-wmb-1029-AUTO-swob.xml\"."
  [^long timeout-ms ^clojure.lang.Sequential urls]
  (or (some (fn [url]
              (let [response (response-to! (file-request timeout-ms url))]
                (when (served? response) response)))
            urls)
      no-response))

(defn- observation-in
  "The observation RESPONSE, a clj-http response, serves, read by
   OBSERVATION-NORMALIZER, an IObservationNormalizer
   (pyregence.api.observation-normalizer), or unavailable when it serves
   none. Read here: :status, 200 when served, and :body, a String holding
   the station's SWOB-ML XML document."
  [observation-normalizer ^clojure.lang.IPersistentMap response]
  (if (served? response)
    (observation-normalizer/normalize observation-normalizer (:body response))
    observation/unavailable))

(defrecord ^{:doc "A source reading a station's SWOB-ML file from the Datamart at DATAMART-URI, finding the station through ECCC's API at URI, each request waited on for no longer than TIMEOUT-MS, reading the file by OBSERVATION-NORMALIZER, a partner station's network by PARTNER-NETWORKS, and the hour by CLOCK. OBSERVATION-NORMALIZER is an IObservationNormalizer (pyregence.api.observation-normalizer), PARTNER-NETWORKS an IPartnerNetworks (pyregence.api.partner-networks), and CLOCK a pyregence.clock/IClock. URI is ECCC's API base URI and DATAMART-URI the Datamart's, each with no trailing slash, e.g. \"https://api.weather.gc.ca\" and \"https://dd.weather.gc.ca\"."}
  SwobMlSource [^String uri ^String datamart-uri ^long timeout-ms observation-normalizer partner-networks clock]
  source/ISource
  (retrieve! [this station]
    (->> (station-file-urls! this station)
         (first-served! timeout-ms)
         (observation-in observation-normalizer))))

(defn Source
  "Named for the concept, as every realization's one exported constructor is.
   OBSERVATION-NORMALIZER is an IObservationNormalizer
   (pyregence.api.observation-normalizer), PARTNER-NETWORKS an
   IPartnerNetworks (pyregence.api.partner-networks), and CLOCK a
   pyregence.clock/IClock. URI is ECCC's API base URI and DATAMART-URI the
   Datamart's, each with no trailing slash, e.g.
   \"https://api.weather.gc.ca\" and \"https://dd.weather.gc.ca\"."
  [^String uri ^String datamart-uri ^Long timeout-ms observation-normalizer partner-networks clock]
  (->SwobMlSource uri datamart-uri timeout-ms observation-normalizer partner-networks clock))
