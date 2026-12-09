(ns pyregence.archetypes.station-list-parser.environment-canada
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

(defn- next-link?
  [{:keys [rel]}]
  (= "next" rel))

(defn- next-page-url
  [^String reply]
  (->> (:links (read-reply reply))
       (filter next-link?)
       first
       :href))

(defn- as-listing
  [{{[longitude latitude] :coordinates}                       :geometry
    {station-id :msc_id core-name :name partner-name :name_en} :properties}]
  (station-listing/->station-listing (station/->station agency/environment-canada station-id)
                                     (or core-name partner-name)
                                     longitude
                                     latitude))

(defrecord EnvironmentCanadaStationListParser []
  station-list-parser/IStationListParser
  (station-list? [_ reply]
    (feature-collection? reply))
  (parse-station-list [_ reply]
    (->> (features reply)
         (map as-listing)))
  (next-page [_ reply]
    (next-page-url reply)))

(defn StationListParser
  []
  (->EnvironmentCanadaStationListParser))
