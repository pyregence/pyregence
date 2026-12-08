(ns pyregence.archetypes.station-list-parser.national-weather-service
  "Reads the National Weather Service's station list, as api.weather.gov/stations
   sends it: a GeoJSON feature collection, one feature per station."
  (:require [clojure.data.json                   :as json]
            [pyregence.api.station-list-parser   :as station-list-parser]
            [pyregence.datatypes.agency          :as agency]
            [pyregence.datatypes.station         :as station]
            [pyregence.datatypes.station-listing :as station-listing]))

(defn- read-reply
  "REPLY read into maps with keyword keys. REPLY is one page of the NWS station
   list, a JSON String: a GeoJSON FeatureCollection as api.weather.gov/stations
   sends it, one feature per station, with its \"pagination\"."
  [^String reply]
  (json/read-str reply :key-fn keyword))

(defn- feature-collection?
  "Whether REPLY, a String, reads as a GeoJSON FeatureCollection: JSON whose
   :features are a sequence of features."
  [^String reply]
  (try
    (sequential? (:features (json/read-str reply :key-fn keyword)))
    (catch Exception _
      false)))

(defn- features
  "The features of REPLY, one per station. REPLY is one page of the NWS station
   list, a JSON String: a GeoJSON FeatureCollection as api.weather.gov/stations
   sends it, one feature per station, with its \"pagination\"."
  [^String reply]
  (:features (read-reply reply)))

(defn- last-page?
  "Whether REPLY is the page past the last station, which lists none. REPLY is
   one page of the NWS station list, a JSON String: a GeoJSON FeatureCollection
   as api.weather.gov/stations sends it, one feature per station, with its
   \"pagination\"."
  [^String reply]
  (empty? (features reply)))

(defn- next-page-url
  "Where the page after REPLY is, or nil after the last page: the NWS names a
   next page on every page, the empty one past its last station included. The
   next page is under :pagination :next, such as
   \"https://api.weather.gov/stations?cursor=<opaque token>\". REPLY is one page of the NWS
   station list, a JSON String: a GeoJSON FeatureCollection as
   api.weather.gov/stations sends it, one feature per station, with its
   \"pagination\"."
  [^String reply]
  (when-not (last-page? reply)
    (get-in (read-reply reply) [:pagination :next])))

(defn- from-a-shown-provider?
  "Whether the station FEATURE describes comes from one of SHOWN-PROVIDERS, a
   set of provider names as the NWS spells them, such as
   #{\"MesoWest\" \"RAWS\" \"ASOS\"}. FEATURE is a map read from the reply's
   JSON, whose :properties has :stationIdentifier, such as \"KSAC\", and
   :provider, such as \"ASOS\"."
  [^clojure.lang.IPersistentSet shown-providers {{:keys [provider]} :properties}]
  (contains? shown-providers provider))

(defn- left-off?
  "Whether the station FEATURE describes is one of LEFT-OFF-STATION-IDS, a set
   of NWS stationIdentifiers, such as #{\"0007W\"}. FEATURE is a map read from
   the reply's JSON, whose :properties has :stationIdentifier, such as
   \"KSAC\", and :provider, such as \"ASOS\"."
  [^clojure.lang.IPersistentSet left-off-station-ids {{:keys [stationIdentifier]} :properties}]
  (contains? left-off-station-ids stationIdentifier))

(defn- shown?
  "Whether PyreCast shows the station FEATURE describes: from one of
   SHOWN-PROVIDERS, provider names such as #{\"MesoWest\" \"RAWS\" \"ASOS\"},
   and not one of LEFT-OFF-STATION-IDS, stationIdentifiers such as
   #{\"0007W\"}. FEATURE is a map read from the reply's JSON, whose :properties
   has :stationIdentifier, such as \"KSAC\", and :provider, such as \"ASOS\"."
  [^clojure.lang.IPersistentSet shown-providers ^clojure.lang.IPersistentSet left-off-station-ids ^clojure.lang.IPersistentMap feature]
  (and (from-a-shown-provider? shown-providers feature)
       (not (left-off? left-off-station-ids feature))))

(defn- as-listing
  "One station's FEATURE, a map read from the reply's JSON, as a station
   listing (pyregence.datatypes.station-listing). FEATURE's :geometry has
   :coordinates [longitude latitude], in decimal degrees in WGS 84, as GeoJSON gives them,
   such as [-121.49 38.51]. Its :properties has :stationIdentifier, such as
   \"KSAC\", and :name, such as \"Sacramento Executive Airport\"."
  [{{[longitude latitude] :coordinates}                :geometry
    {station-id :stationIdentifier station-name :name} :properties}]
  (station-listing/->station-listing (station/->station agency/national-weather-service station-id)
                                     station-name
                                     longitude
                                     latitude))

(defrecord ^{:doc "A station list parser reading the National Weather Service's
                   GeoJSON, listing only stations from SHOWN-PROVIDERS, a set
                   of provider names as the NWS spells them, such as
                   #{\"MesoWest\" \"RAWS\" \"ASOS\"}, and none of
                   LEFT-OFF-STATION-IDS, a set of NWS stationIdentifiers, such
                   as #{\"0007W\"}."}
  NationalWeatherServiceStationListParser [^clojure.lang.IPersistentSet shown-providers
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
  "Named for the concept, as every realization's one exported constructor is.
   SHOWN-PROVIDERS are the providers whose stations PyreCast shows, such as
   \"ASOS\"; LEFT-OFF-STATION-IDS are stations it leaves off its map even so,
   such as \"0007W\". Each is a set of Strings, spelled as the NWS spells a
   station's provider and stationIdentifier properties."
  [^clojure.lang.IPersistentSet shown-providers ^clojure.lang.IPersistentSet left-off-station-ids]
  (->NationalWeatherServiceStationListParser shown-providers left-off-station-ids))
