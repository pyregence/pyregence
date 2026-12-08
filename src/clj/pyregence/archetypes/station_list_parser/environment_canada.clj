(ns pyregence.archetypes.station-list-parser.environment-canada
  "Reads ECCC's station lists, as api.weather.gc.ca's swob-stations and
   swob-partner-stations collections send them: a GeoJSON feature collection,
   one feature per station."
  (:require [clojure.data.json                   :as json]
            [pyregence.api.station-list-parser   :as station-list-parser]
            [pyregence.datatypes.agency          :as agency]
            [pyregence.datatypes.station         :as station]
            [pyregence.datatypes.station-listing :as station-listing]))

(defn- read-reply
  "REPLY read into maps with keyword keys. REPLY is one page of an ECCC station
   list, a JSON String: a GeoJSON FeatureCollection, one feature per station,
   with its \"links\"."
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
  "The features of REPLY, one per station. REPLY is one page of an ECCC station
   list, a JSON String: a GeoJSON FeatureCollection, one feature per station,
   with its \"links\"."
  [^String reply]
  (:features (read-reply reply)))

(defn- next-link?
  "Whether LINK, a map read from the reply's JSON, points to the page after
   this one. A :rel of \"self\" names the page it is on. LINK is such as

     {:rel  \"next\"
      :href \"https://api.weather.gc.ca/collections/swob-stations/items?offset=2&lang=en&limit=2\"}"
  [{:keys [rel]}]
  (= "next" rel))

(defn- next-page-url
  "Where the page after REPLY is, the :href of its \"next\" link, or nil when
   it has none. REPLY is one page of an ECCC station list, a JSON String: a
   GeoJSON FeatureCollection, one feature per station, with its \"links\"."
  [^String reply]
  (->> (:links (read-reply reply))
       (filter next-link?)
       first
       :href))

(defn- as-listing
  "One station's FEATURE, a map read from the reply's JSON, as a station
   listing (pyregence.datatypes.station-listing). FEATURE's :geometry has
   :coordinates [longitude latitude elevation], longitude and latitude in
   decimal degrees in WGS 84, as GeoJSON gives them, such as [-63.51489 44.63592 46.655];
   the elevation is not read. Its :properties has :msc_id, such as \"8205092\"
   or \"DFO_AZMP-HLX\", and the station's name: under :name in swob-stations,
   such as \"SHEARWATER RCS\", and under :name_en in swob-partner-stations,
   such as \"Halifax\"."
  [{{[longitude latitude] :coordinates}                       :geometry
    {station-id :msc_id core-name :name partner-name :name_en} :properties}]
  (station-listing/->station-listing (station/->station agency/environment-canada station-id)
                                     (or core-name partner-name)
                                     longitude
                                     latitude))

(defrecord ^{:doc "A station list parser reading ECCC's GeoJSON."}
  EnvironmentCanadaStationListParser []
  station-list-parser/IStationListParser
  (station-list? [_ reply]
    (feature-collection? reply))
  (parse-station-list [_ reply]
    (->> (features reply)
         (map as-listing)))
  (next-page [_ reply]
    (next-page-url reply)))

(defn StationListParser
  "Named for the concept, as every realization's one exported constructor is."
  []
  (->EnvironmentCanadaStationListParser))
