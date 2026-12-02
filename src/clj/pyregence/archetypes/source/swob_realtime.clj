(ns pyregence.archetypes.source.swob-realtime
  "ECCC's swob-realtime collection, as api.weather.gc.ca serves it: the latest
   observation of one station per request."
  (:require [clj-http.client                      :as client]
            [pyregence.api.observation-normalizer :as observation-normalizer]
            [pyregence.api.source                 :as source]
            [pyregence.datatypes.observation      :as observation]
            [pyregence.datatypes.station          :as station])
  (:import [java.io IOException]))

(def ^:private asked-by
  "Who PyreCast tells ECCC is asking. The MSC open-data usage policy asks for
   a meaningful User-Agent."
  "(pyrecast.org, support@sig-gis.com)")

;; The query is ECCC's OGC API -- Features, as documented at
;; https://eccc-msc.github.io/open-data/msc-geomet/ogc_api_en/ : `sortby`
;; sorts ascending unless its property is prefixed with `-`, and `limit` caps
;; how many features come back. Without the descending sort, `limit 1` hands
;; back a station's oldest observation, which the realtime strategy passes
;; over as stale, and the station file quietly answers instead. What a
;; station can be filtered and sorted on is listed at
;; https://api.weather.gc.ca/collections/swob-realtime/queryables .
;;
;; Checked against the live collection on 2026-11-30: 8102848 matched 707
;; observations, hourly AUTO reports, newest first; 8205090 matched 228 MAN
;; reports, some days apart, with about a third as many properties each.
(defn- latest-observation-request
  "How the collection at URI is asked for STATION's latest observation: its
   observations of STATION, newest first, one of them, the connection and its
   answer each waited on for no longer than TIMEOUT-MS. STATION is a station
   (pyregence.datatypes.station), its id ECCC's msc_id, e.g. \"8102848\".
   URI is the API's base URI with no trailing slash, e.g.
   \"https://api.weather.gc.ca\"."
  [^String uri ^long timeout-ms station]
  {:method             :get
   :url                (str uri "/collections/swob-realtime/items")
   :query-params       {"f"            "json"
                        "msc_id-value" (station/id station)
                        "sortby"       "-date_tm-value"
                        "limit"        1}
   :headers            {"User-Agent" asked-by}
   :connection-timeout timeout-ms
   :socket-timeout     timeout-ms})

(def ^:private no-response
  "Stands in for the response of a collection that could not be reached."
  {})

(defn- response-to!
  "What ECCC sends back to REQUEST, or no response when it cannot be reached.
   REQUEST is a clj-http request map as latest-observation-request builds
   it: :method, :url, :query-params, :headers, and :connection-timeout and
   :socket-timeout in milliseconds."
  [^clojure.lang.IPersistentMap request]
  (try
    (client/request (assoc request :throw-exceptions false))
    (catch IOException _
      no-response)))

(defn- served?
  "Whether RESPONSE, a clj-http response, serves what was asked for: read
   here, :status, the HTTP status code, 200 when served; absent from the
   empty no-response."
  [^clojure.lang.IPersistentMap response]
  (= 200 (:status response)))

(defn- observation-in
  "The observation RESPONSE, a clj-http response, serves, read by
   OBSERVATION-NORMALIZER, an IObservationNormalizer
   (pyregence.api.observation-normalizer), or unavailable when it serves
   none. Read here: :status, 200 when served, and :body, a String holding a
   GeoJSON FeatureCollection of the station's latest observation."
  [observation-normalizer ^clojure.lang.IPersistentMap response]
  (if (served? response)
    (observation-normalizer/normalize observation-normalizer (:body response))
    observation/unavailable))

(defrecord ^{:doc "A source asking ECCC's swob-realtime collection at URI, waiting on it for no longer than TIMEOUT-MS, reading what it serves by OBSERVATION-NORMALIZER, an IObservationNormalizer (pyregence.api.observation-normalizer). URI is the API's base URI with no trailing slash, e.g. \"https://api.weather.gc.ca\"."}
  SwobRealtimeSource [^String uri ^long timeout-ms observation-normalizer]
  source/ISource
  (retrieve! [_ station]
    (->> (latest-observation-request uri timeout-ms station)
         response-to!
         (observation-in observation-normalizer))))

(defn Source
  "Named for the concept, as every realization's one exported constructor is.
   OBSERVATION-NORMALIZER is an IObservationNormalizer
   (pyregence.api.observation-normalizer). URI is the API's base URI with no
   trailing slash, e.g. \"https://api.weather.gc.ca\"."
  [^String uri ^long timeout-ms observation-normalizer]
  (->SwobRealtimeSource uri timeout-ms observation-normalizer))
