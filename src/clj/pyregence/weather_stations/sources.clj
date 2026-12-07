(ns pyregence.weather-stations.sources
  "Where a station's latest observation comes from: ECCC's realtime collection,
   or its SWOB-ML station file when that is missing or stale, for a Canadian
   station; the NWS for a US one.

   SERVICES is where each agency publishes, as config.edn names it:
   {:eccc-api-uri       \"https://api.weather.gc.ca\"
    :eccc-datamart-uri  \"https://dd.weather.gc.ca\"
    :nws-api-uri        \"https://api.weather.gov\"
    :request-timeout-ms 10000}"
  (:require [clj-http.client                     :as client]
            [clojure.data.json                   :as json]
            [clojure.string                      :as str]
            [pyregence.api.partner-networks      :as partner-networks]
            [pyregence.datatypes.moment          :as moment]
            [pyregence.weather-stations.readings :as readings])
  (:import [java.io IOException]))

(def asked-by
  "Who PyreCast tells each agency is asking. ECCC's and the NWS's usage
   policies ask for a meaningful User-Agent, and the NWS may refuse a client
   without one."
  "(pyrecast.org, support@sig-gis.com)")

(defn fetch!
  "The body URL serves, or nil when it cannot be reached or does not answer
   200. The connection and the answer are each waited on for no longer than
   TIMEOUT-MS."
  ([timeout-ms url]
   (fetch! timeout-ms url {} {}))
  ([timeout-ms url query-params headers]
   (try
     (let [{:keys [status body]} (client/request {:method             :get
                                                  :url                url
                                                  :query-params       query-params
                                                  :headers            (merge {"User-Agent" asked-by} headers)
                                                  :connection-timeout timeout-ms
                                                  :socket-timeout     timeout-ms
                                                  :throw-exceptions   false})]
       (when (= 200 status)
         body))
     (catch IOException _
       nil))))

;; ECCC's OGC API sorts ascending unless the property is prefixed with `-`, so
;; without the descending sort `limit 1` returns the station's oldest
;; observation. https://eccc-msc.github.io/open-data/msc-geomet/ogc_api_en/
(defn swob-realtime
  "STATION's latest observation in ECCC's swob-realtime collection."
  [{:keys [eccc-api-uri request-timeout-ms]} station]
  (some-> (fetch! request-timeout-ms
                  (str eccc-api-uri "/collections/swob-realtime/items")
                  {"f" "json" "msc_id-value" (:id station) "sortby" "-date_tm-value" "limit" 1}
                  {})
          readings/swob-realtime))

(defn nws-latest
  "STATION's latest observation from the NWS."
  [{:keys [nws-api-uri request-timeout-ms]} station]
  (some-> (fetch! request-timeout-ms (str nws-api-uri "/stations/" (:id station) "/observations/latest"))
          readings/nws-latest))

(defn- listed-station
  "What ECCC's COLLECTION, \"swob-stations\" or \"swob-partner-stations\",
   says of STATION, with ECCC's string keys, or nil when it does not list it."
  [{:keys [eccc-api-uri request-timeout-ms]} collection station]
  (some-> (fetch! request-timeout-ms
                  (str eccc-api-uri "/collections/" collection "/items")
                  {"f" "json" "msc_id" (:id station)}
                  {})
          json/read-str
          (get "features")
          first
          (get "properties")))

(defn station-directory
  "The directory the Datamart files a partner station under: its IATA id,
   lower-cased."
  [partner-station]
  (str/lower-case (get partner-station "iata_id")))

(def ^:private hours-tried
  "How many hours' files are tried for a partner station, this hour's first:
   an hour's file is filed some minutes after the hour."
  3)

(defn- partner-file-url
  "e.g. .../20261130/WXO-DD/observations/swob-ml/partners/bc-forestry/20261130/1029/2026-11-30-2000-bc-wmb-1029-AUTO-swob.xml"
  [datamart-uri partner-station network hour]
  (let [[y m d h mi] ((juxt moment/utc-year moment/utc-month moment/utc-day moment/utc-hour moment/utc-minute) hour)
        day          (format "%04d%02d%02d" y m d)]
    (str datamart-uri "/" day "/WXO-DD/observations/swob-ml/partners/" network "/" day "/"
         (station-directory partner-station) "/"
         (format "%04d-%02d-%02d-%02d%02d" y m d h mi) "-"
         (-> (get partner-station "msc_id") str/lower-case (str/replace "_" "-")) "-"
         (get partner-station "auto_man") "-swob.xml")))

;; A station's file is found by name, never by listing a directory: the MSC
;; usage policy asks that listings not be used to look for new data.
(defn- station-file-urls
  "Where STATION's latest SWOB-ML file may be, in the order to try them: a
   core station's one file in latest/, or a partner station's files for the
   last hours in each network PARTNER-NETWORKS knows it under."
  [{:keys [eccc-datamart-uri] :as services} partner-networks station now]
  (if-let [core-station (listed-station services "swob-stations" station)]
    [(str eccc-datamart-uri "/today/observations/swob-ml/latest/"
          (get core-station "iata_id") "-" (get core-station "auto_man") "-swob.xml")]
    (when-let [partner-station (listed-station services "swob-partner-stations" station)]
      (for [hours-ago (range hours-tried)
            :let      [hour (moment/hours-before (moment/start-of-hour now) hours-ago)]
            network   (sort (partner-networks/networks-of partner-networks (station-directory partner-station)))]
        (partner-file-url eccc-datamart-uri partner-station network hour)))))

(defn swob-ml
  "STATION's latest observation in its SWOB-ML station file on the Datamart,
   as of NOW, a moment."
  [{:keys [request-timeout-ms] :as services} partner-networks station now]
  (some->> (station-file-urls services partner-networks station now)
           (some (fn [url] (fetch! request-timeout-ms url)))
           readings/swob-ml))

(def ^:private realtime-max-age-ms
  "How old a realtime observation may be and still count. ECCC's realtime
   collection has kept serving a station's last observation for days after it
   stopped updating."
  (* 2 60 60 1000))

(defn latest-observation
  "STATION's latest observation as of NOW, a moment, or nil when none of its
   sources has one."
  [services partner-networks station now]
  (case (:agency station)
    :eccc (let [realtime (swob-realtime services station)]
            (if (and realtime
                     (moment/no-older-than? (moment/from-iso-8601 (:observed-at realtime)) now realtime-max-age-ms))
              realtime
              (swob-ml services partner-networks station now)))
    :nws  (nws-latest services station)))
