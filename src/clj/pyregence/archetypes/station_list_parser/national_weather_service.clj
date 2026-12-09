(ns pyregence.archetypes.station-list-parser.national-weather-service
  (:require [clojure.data.json                   :as json]
            [pyregence.api.station-list-parser   :as station-list-parser]
            [pyregence.datatypes.agency          :as agency]
            [pyregence.datatypes.station         :as station]
            [pyregence.datatypes.station-listing :as station-listing]))

(defn- read-reply
  [^String reply]
  (json/read-str reply :key-fn keyword))

(defn- feature-collection?
  [^String reply]
  (try
    (sequential? (:features (json/read-str reply :key-fn keyword)))
    (catch Exception _
      false)))

(defn- features
  [^String reply]
  (:features (read-reply reply)))

(defn- last-page?
  [^String reply]
  (empty? (features reply)))

(defn- next-page-url
  [^String reply]
  (when-not (last-page? reply)
    (get-in (read-reply reply) [:pagination :next])))

(defn- from-a-shown-provider?
  [^clojure.lang.IPersistentSet shown-providers {{:keys [provider]} :properties}]
  (contains? shown-providers provider))

(defn- left-off?
  [^clojure.lang.IPersistentSet left-off-station-ids {{:keys [stationIdentifier]} :properties}]
  (contains? left-off-station-ids stationIdentifier))

(defn- shown?
  [^clojure.lang.IPersistentSet shown-providers ^clojure.lang.IPersistentSet left-off-station-ids ^clojure.lang.IPersistentMap feature]
  (and (from-a-shown-provider? shown-providers feature)
       (not (left-off? left-off-station-ids feature))))

(defn- as-listing
  [{{[longitude latitude] :coordinates}                :geometry
    {station-id :stationIdentifier station-name :name} :properties}]
  (station-listing/->station-listing (station/->station agency/national-weather-service station-id)
                                     station-name
                                     longitude
                                     latitude))

(defrecord NationalWeatherServiceStationListParser [^clojure.lang.IPersistentSet shown-providers
                                           ^clojure.lang.IPersistentSet left-off-station-ids]
  station-list-parser/IStationListParser
  (station-list? [_ reply]
    (feature-collection? reply))
  (parse-station-list [_ reply]
    (->> (features reply)
         (filter (partial shown? shown-providers left-off-station-ids))
         (map as-listing)))
  (next-page [_ reply]
    (next-page-url reply)))

(defn StationListParser
  [^clojure.lang.IPersistentSet shown-providers ^clojure.lang.IPersistentSet left-off-station-ids]
  (->NationalWeatherServiceStationListParser shown-providers left-off-station-ids))
