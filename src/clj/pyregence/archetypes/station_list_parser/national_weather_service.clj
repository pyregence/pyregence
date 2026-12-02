(ns pyregence.archetypes.station-list-parser.national-weather-service
  "Reads the National Weather Service's station list, as api.weather.gov/stations
   sends it: a GeoJSON feature collection, one feature per station."
  (:require [clojure.data.json                   :as json]
            [pyregence.api.station-list-parser   :as station-list-parser]
            [pyregence.datatypes.agency          :as agency]
            [pyregence.datatypes.station         :as station]
            [pyregence.datatypes.station-listing :as station-listing]))

(defn- read-reply [reply]
  (json/read-str reply :key-fn keyword))

(defn- features [reply]
  (:features (read-reply reply)))

(defn- last-page?
  "Whether REPLY is the page past the last station, which lists none."
  [reply]
  (empty? (features reply)))

(defn- next-page-url
  "Where the page after REPLY is, or nil after the last page: the NWS names a
   next page on every page, the empty one past its last station included."
  [reply]
  (when-not (last-page? reply)
    (get-in (read-reply reply) [:pagination :next])))

(defn- from-a-shown-provider?
  "Whether the station FEATURE describes comes from one of SHOWN-PROVIDERS."
  [shown-providers {{:keys [provider]} :properties}]
  (contains? shown-providers provider))

(defn- left-off?
  "Whether the station FEATURE describes is one of LEFT-OFF-STATION-IDS."
  [left-off-station-ids {{:keys [stationIdentifier]} :properties}]
  (contains? left-off-station-ids stationIdentifier))

(defn- shown?
  "Whether PyreCast shows the station FEATURE describes."
  [shown-providers left-off-station-ids feature]
  (and (from-a-shown-provider? shown-providers feature)
       (not (left-off? left-off-station-ids feature))))

(defn- as-listing
  "One station's FEATURE as a station listing."
  [{{[longitude latitude] :coordinates}                :geometry
    {station-id :stationIdentifier station-name :name} :properties}]
  (station-listing/->station-listing (station/->station agency/national-weather-service station-id)
                                     station-name
                                     longitude
                                     latitude))

(defrecord ^{:doc "A station list parser reading the National Weather Service's GeoJSON,
                   listing only stations from SHOWN-PROVIDERS and none of
                   LEFT-OFF-STATION-IDS."}
  NationalWeatherServiceStationListParser [shown-providers left-off-station-ids]
  station-list-parser/IStationListParser
  (parse-station-list [_ reply]
    (->> (features reply)
         (filter (partial shown? shown-providers left-off-station-ids))
         (map as-listing)))
  (next-page [_ reply]
    (next-page-url reply)))

(defn StationListParser
  "Named for the concept, as every realization's one exported constructor is.
   SHOWN-PROVIDERS are the providers whose stations PyreCast shows, such as
   \"ASOS\"; LEFT-OFF-STATION-IDS are stations it leaves off its map even so,
   such as \"0007W\"."
  [shown-providers left-off-station-ids]
  (->NationalWeatherServiceStationListParser shown-providers left-off-station-ids))
