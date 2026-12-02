(ns pyregence.archetypes.source.nws-latest-observation
  "The National Weather Service's latest observation of a station, as
   api.weather.gov serves it: one station per request."
  (:require [clj-http.client                      :as client]
            [pyregence.api.observation-normalizer :as observation-normalizer]
            [pyregence.api.source                 :as source]
            [pyregence.datatypes.observation      :as observation]
            [pyregence.datatypes.station          :as station])
  (:import [java.io IOException]))

(def ^:private asked-by
  "Who PyreCast tells the National Weather Service is asking. Its API asks
   every client to name itself in the User-Agent as (website, contact), and
   may refuse one that does not."
  "(pyrecast.org, support@sig-gis.com)")

(defn- latest-observation-request
  "How the API at URI is asked for STATION's latest observation, the
   connection and its answer each waited on for no longer than TIMEOUT-MS.
   STATION is a station (pyregence.datatypes.station), its id the NWS's
   stationIdentifier, e.g. \"KSAC\". URI is the API's base URI with no
   trailing slash, e.g. \"https://api.weather.gov\"."
  [^String uri ^long timeout-ms station]
  {:method             :get
   :url                (str uri "/stations/" (station/id station) "/observations/latest")
   :headers            {"User-Agent" asked-by}
   :connection-timeout timeout-ms
   :socket-timeout     timeout-ms})

(def ^:private no-response
  "Stands in for the response of an API that could not be reached."
  {})

(defn- response-to!
  "What the National Weather Service sends back to REQUEST, or no response
   when it cannot be reached. REQUEST is a clj-http request map as
   latest-observation-request builds it: :method, :url, :headers, and
   :connection-timeout and :socket-timeout in milliseconds."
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
   none. Read here: :status, 200 when served, and :body, a String holding
   one GeoJSON Feature whose properties are the observation."
  [observation-normalizer ^clojure.lang.IPersistentMap response]
  (if (served? response)
    (observation-normalizer/normalize observation-normalizer (:body response))
    observation/unavailable))

(defrecord ^{:doc "A source asking the National Weather Service's API at URI for a station's latest observation, waiting on it for no longer than TIMEOUT-MS, reading what it serves by OBSERVATION-NORMALIZER, an IObservationNormalizer (pyregence.api.observation-normalizer). URI is the API's base URI with no trailing slash, e.g. \"https://api.weather.gov\"."}
  NwsLatestObservationSource [^String uri ^long timeout-ms observation-normalizer]
  source/ISource
  (retrieve! [_ station]
    (->> (latest-observation-request uri timeout-ms station)
         response-to!
         (observation-in observation-normalizer))))

(defn Source
  "Named for the concept, as every realization's one exported constructor is.
   OBSERVATION-NORMALIZER is an IObservationNormalizer
   (pyregence.api.observation-normalizer). URI is the API's base URI with no
   trailing slash, e.g. \"https://api.weather.gov\"."
  [^String uri ^long timeout-ms observation-normalizer]
  (->NwsLatestObservationSource uri timeout-ms observation-normalizer))
