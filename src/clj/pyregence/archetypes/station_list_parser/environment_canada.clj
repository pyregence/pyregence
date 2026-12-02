(ns pyregence.archetypes.station-list-parser.environment-canada
  "Reads ECCC's station lists, as api.weather.gc.ca's swob-stations and
   swob-partner-stations collections send them: a GeoJSON feature collection,
   one feature per station."
  (:require [clojure.data.json                   :as json]
            [pyregence.api.station-list-parser   :as station-list-parser]
            [pyregence.datatypes.agency          :as agency]
            [pyregence.datatypes.station         :as station]
            [pyregence.datatypes.station-listing :as station-listing]))

(defn- read-reply [reply]
  (json/read-str reply :key-fn keyword))

(defn- features [reply]
  (:features (read-reply reply)))

(defn- next-link?
  "Whether LINK points to the page after this one."
  [{:keys [rel]}]
  (= "next" rel))

(defn- next-page-url [reply]
  (->> (:links (read-reply reply))
       (filter next-link?)
       first
       :href))

(defn- as-listing
  "One station's FEATURE as a station listing."
  [{{[longitude latitude] :coordinates}                       :geometry
    {station-id :msc_id core-name :name partner-name :name_en} :properties}]
  (station-listing/->station-listing (station/->station agency/environment-canada station-id)
                                     (or core-name partner-name)
                                     longitude
                                     latitude))

(defrecord ^{:doc "A station list parser reading ECCC's GeoJSON."}
  EnvironmentCanadaStationListParser []
  station-list-parser/IStationListParser
  (parse-station-list [_ reply]
    (->> (features reply)
         (map as-listing)))
  (next-page [_ reply]
    (next-page-url reply)))

(defn StationListParser
  "Named for the concept, as every realization's one exported constructor is."
  []
  (->EnvironmentCanadaStationListParser))
