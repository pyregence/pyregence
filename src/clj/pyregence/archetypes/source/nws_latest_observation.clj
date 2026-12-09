(ns pyregence.archetypes.source.nws-latest-observation
  (:require [clj-http.client                      :as client]
            [pyregence.api.observation-normalizer :as observation-normalizer]
            [pyregence.api.source                 :as source]
            [pyregence.datatypes.observation      :as observation]
            [pyregence.datatypes.station          :as station])
  (:import [java.io IOException]))

(def ^:private asked-by
  "Sent as the User-Agent: api.weather.gov may refuse a client that does not name
   itself."
  "(pyrecast.org, support@sig-gis.com)")

(defn- latest-observation-request
  [^String uri ^long timeout-ms station]
  {:method             :get
   :url                (str uri "/stations/" (station/id station) "/observations/latest")
   :headers            {"User-Agent" asked-by}
   :connection-timeout timeout-ms
   :socket-timeout     timeout-ms})

(def ^:private no-response
  {})

(defn- response-to!
  [^clojure.lang.IPersistentMap request]
  (try
    (client/request (assoc request :throw-exceptions false))
    (catch IOException _
      no-response)))

(defn- served?
  [^clojure.lang.IPersistentMap response]
  (= 200 (:status response)))

(defn- observation-in
  [observation-normalizer ^clojure.lang.IPersistentMap response]
  (if (served? response)
    (observation-normalizer/normalize observation-normalizer (:body response))
    observation/unavailable))

(defrecord NwsLatestObservationSource [^String uri ^long timeout-ms observation-normalizer]
  source/ISource
  (retrieve! [_ station]
    (->> (latest-observation-request uri timeout-ms station)
         response-to!
         (observation-in observation-normalizer))))

(defn Source
  [^String uri ^long timeout-ms observation-normalizer]
  (->NwsLatestObservationSource uri timeout-ms observation-normalizer))
