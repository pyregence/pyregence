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
   connection and its answer each waited on for no longer than TIMEOUT-MS."
  [uri timeout-ms station]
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
   when it cannot be reached."
  [request]
  (try
    (client/request (assoc request :throw-exceptions false))
    (catch IOException _
      no-response)))

(defn- served?
  "Whether RESPONSE serves what was asked for."
  [response]
  (= 200 (:status response)))

(defn- observation-in
  "The observation RESPONSE serves, read by OBSERVATION-NORMALIZER, or
   unavailable when it serves none."
  [observation-normalizer response]
  (if (served? response)
    (observation-normalizer/normalize observation-normalizer (:body response))
    observation/unavailable))

(defrecord ^{:doc "A source asking the National Weather Service's API at URI for a station's latest observation, waiting on it for no longer than TIMEOUT-MS, reading what it serves by OBSERVATION-NORMALIZER."}
  NwsLatestObservationSource [uri timeout-ms observation-normalizer]
  source/ISource
  (retrieve! [_ station]
    (->> (latest-observation-request uri timeout-ms station)
         response-to!
         (observation-in observation-normalizer))))

(defn Source
  "Named for the concept, as every realization's one exported constructor is."
  [uri timeout-ms observation-normalizer]
  (->NwsLatestObservationSource uri timeout-ms observation-normalizer))
