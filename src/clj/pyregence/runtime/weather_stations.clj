(ns pyregence.runtime.weather-stations
  "What triangulum calls when the page asks for the stations to put on its map."
  (:require [pyregence.api.partner-networks      :as partner-networks]
            [pyregence.api.source                :as source]
            [pyregence.api.source-group          :as source-group]
            [pyregence.api.source-registry       :as source-registry]
            [pyregence.api.station-catalogue     :as station-catalogue]
            [pyregence.datatypes.agency          :as agency]
            [pyregence.datatypes.moment          :as moment]
            [pyregence.datatypes.observation     :as observation]
            [pyregence.datatypes.quantity        :as quantity]
            [pyregence.datatypes.source-type     :as source-type]
            [pyregence.datatypes.strategy        :as strategy]
            [pyregence.datatypes.station         :as station]
            [pyregence.datatypes.station-listing :as station-listing]
            [pyregence.clock                     :as clock]
            [pyregence.runtime.world             :as world]))

(def ^:private property-keys
  "The keys each agency's stations are read under by the page, which takes
   them from the agency's own replies."
  {agency/environment-canada       {:id :msc_id            :name :name_en}
   agency/national-weather-service {:id :stationIdentifier :name :name}})

(defn- as-feature
  "LISTING as one GeoJSON feature, in the properties the page reads."
  [listing]
  (let [station                     (station-listing/station listing)
        {id-key :id name-key :name} (property-keys (station/agency station))]
    {:type       "Feature"
     :geometry   {:type        "Point"
                  :coordinates [(station-listing/longitude listing) (station-listing/latitude listing)]}
     :properties {id-key     (station/id station)
                  name-key   (station-listing/station-name listing)
                  :longitude (station-listing/longitude listing)
                  :latitude  (station-listing/latitude listing)}}))

(defn- feature-collection
  "FEATURES as one GeoJSON feature collection."
  [features]
  {:type     "FeatureCollection"
   :features features})

(defn stations-on-the-map
  "Every station in STATION-CATALOGUE, as the page draws them."
  [station-catalogue]
  (feature-collection
   (map as-feature (station-catalogue/get-stations! station-catalogue))))

(defn get-weather-stations
  "Called by name for the page, with its session, which the stations do not
   depend on."
  [_]
  (stations-on-the-map (world/station-catalogue)))

(defn- id-key
  "The key the page reads AGENCY's station ids under."
  [agency]
  (:id (property-keys agency)))

(defn- agency-whose-id-is-in
  "The agency whose stations the page reads under a key PROPERTIES has."
  [properties]
  (some (fn [agency]
          (when (contains? properties (id-key agency)) agency))
        (keys property-keys)))

(defn station-sent-by-the-page
  "The station whose PROPERTIES, as the map gave them to the page, the page
   sent back."
  [properties]
  (let [agency (agency-whose-id-is-in properties)]
    (station/->station agency (get properties (id-key agency)))))

(def ^:private realtime-max-age-ms
  "How old a realtime observation may be and still count as current. ECCC's
   realtime collection has kept serving a station's last observation for days
   after it stopped updating."
  (* 2 60 60 1000))

(defn- source-tries
  "Where each agency's stations are observed, in the order they are tried,
   each with how it is tried as of NOW, a moment."
  [now]
  {agency/environment-canada       [[source-type/swob-realtime (strategy/once-if-current-at now realtime-max-age-ms)]
                                    [source-type/swob-ml strategy/once]]
   agency/national-weather-service [[source-type/nws-latest-observation strategy/once]]})

(defn station-sources
  "STATION's sources in SOURCE-REGISTRY, tried in turn as one, as of NOW, a
   moment."
  [source-registry station now]
  (reduce (fn [group [a-source-type a-strategy]]
            (source-group/with-source-type group a-source-type a-strategy))
          (source-registry/get-source-group source-registry)
          (get (source-tries now) (station/agency station))))

(def ^:private observed
  "The status the page shows a station under when it has an observation."
  "observed")

(def ^:private service-unavailable
  "The status the page shows a station under when none of its sources
   answered."
  "service-unavailable")

(defn- as-sent
  "QUANTITY as the page reads it."
  [quantity]
  {:value (quantity/value quantity)
   :unit  (quantity/unit quantity)})

(defn- observed-for-the-page
  "OBSERVATION as the Weather Station Tool shows it."
  [observation]
  {:observation-status observed
   :observed-at        (observation/observed-at observation)
   :readings           (update-vals (observation/readings observation) as-sent)})

(defn latest-observation-for-the-page
  "What SOURCE reports for STATION, as the Weather Station Tool shows it."
  [source station]
  (let [observation (source/retrieve! source station)]
    (if (observation/observed? observation)
      (observed-for-the-page observation)
      {:observation-status service-unavailable})))

(defn get-latest-observation
  "Called by name for the page, with its session, which the observation does
   not depend on, and the PROPERTIES of the station clicked."
  [_ properties]
  (let [station (station-sent-by-the-page properties)]
    (latest-observation-for-the-page (station-sources (world/source-registry) station (moment/->moment (clock/now)))
                                     station)))

(defn refresh-weather-stations!
  "Read again every station the agencies list, into STATION-CATALOGUE, and
   which networks file which partner stations, into PARTNER-NETWORKS."
  [station-catalogue partner-networks]
  (station-catalogue/refresh-stations! station-catalogue)
  (partner-networks/refresh-networks! partner-networks))
