(ns pyregence.archetypes.source.swob-realtime
  (:require [clj-http.client                      :as client]
            [pyregence.api.observation-normalizer :as observation-normalizer]
            [pyregence.api.source                 :as source]
            [pyregence.datatypes.observation      :as observation]
            [pyregence.datatypes.station          :as station])
  (:import [java.io IOException]))

(def ^:private asked-by
  "Sent as the User-Agent: the MSC usage policy requires a meaningful one."
  "(pyrecast.org, support@sig-gis.com)")

;; Without the descending sort, `limit 1` answers with the station's oldest
;; observation, which is passed over as stale, and the station file quietly
;; answers instead.
(defn- latest-observation-request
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

(defrecord SwobRealtimeSource [^String uri ^long timeout-ms observation-normalizer]
  source/ISource
  (retrieve! [_ station]
    (->> (latest-observation-request uri timeout-ms station)
         response-to!
         (observation-in observation-normalizer))))

(defn Source
  [^String uri ^long timeout-ms observation-normalizer]
  (->SwobRealtimeSource uri timeout-ms observation-normalizer))
