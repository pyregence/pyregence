(ns pyregence.runtime.weather-stations
  (:require [pyregence.api.source                :as source]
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
  {agency/environment-canada       {:id :msc_id            :name :name_en}
   agency/national-weather-service {:id :stationIdentifier :name :name}})

(defn- as-feature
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
  [^clojure.lang.Sequential features]
  {:type     "FeatureCollection"
   :features features})

(defn stations-on-the-map
  [station-catalogue]
  (feature-collection
   (map as-feature (station-catalogue/get-stations! station-catalogue))))

(defn get-weather-stations
  "Called by name by triangulum for the page."
  [_]
  (stations-on-the-map (world/station-catalogue)))

(defn- id-key
  [agency]
  (:id (property-keys agency)))

(defn- agency-whose-id-is-in
  [^clojure.lang.IPersistentMap properties]
  (some (fn [agency]
          (when (contains? properties (id-key agency)) agency))
        (keys property-keys)))

(defn station-sent-by-the-page
  [^clojure.lang.IPersistentMap properties]
  (let [agency (agency-whose-id-is-in properties)]
    (station/->station agency (get properties (id-key agency)))))

(def ^:private realtime-max-age-ms
  "ECCC's realtime collection keeps serving a stopped station's last observation
   for days."
  (* 2 60 60 1000))

(defn- source-tries
  [now]
  {agency/environment-canada       [[source-type/swob-realtime (strategy/once-if-current-at now realtime-max-age-ms)]
                                    [source-type/swob-ml strategy/once]]
   agency/national-weather-service [[source-type/nws-latest-observation strategy/once]]})

(defn station-sources
  [source-registry station now]
  (reduce (fn [group [a-source-type a-strategy]]
            (source-group/with-source-type group a-source-type a-strategy))
          (source-registry/get-source-group source-registry)
          (get (source-tries now) (station/agency station))))

(def ^:private observed
  "observed")

(def ^:private service-unavailable
  "service-unavailable")

(defn- as-sent
  [quantity]
  {:value (quantity/value quantity)
   :unit  (quantity/unit quantity)})

(defn- observed-for-the-page
  [observation]
  {:observation-status observed
   :observed-at        (observation/observed-at observation)
   :readings           (update-vals (observation/readings observation) as-sent)})

(defn deadline-passed?
  [asked now ^long deadline-ms]
  (not (moment/no-older-than? asked now deadline-ms)))

(def ^:private observation-deadline-ms
  5000)

(def ^:private tick-ms
  100)

(def ^:private still-asking
  ::still-asking)

(defn- answered?
  [answer]
  (not= still-asking answer))

(defn- now-on
  [clock]
  (moment/->moment (clock/now-ms clock)))

(defn- retrieved-by-the-deadline!
  [clock source station]
  (let [asked  (now-on clock)
        lookup (future (source/retrieve! source station))]
    (loop []
      (let [answer (deref lookup tick-ms still-asking)]
        (cond
          (answered? answer)
          answer

          (deadline-passed? asked (now-on clock) observation-deadline-ms)
          (do (future-cancel lookup)
              observation/unavailable)

          :else
          (recur))))))

(defn latest-observation-for-the-page
  [clock source station]
  (let [observation (retrieved-by-the-deadline! clock source station)]
    (if (observation/observed? observation)
      (observed-for-the-page observation)
      {:observation-status service-unavailable})))

(defn get-latest-observation
  "Called by name by triangulum for the page, with the clicked station's
   PROPERTIES."
  [_ ^clojure.lang.IPersistentMap properties]
  (let [clock   (clock/clock)
        station (station-sent-by-the-page properties)]
    (latest-observation-for-the-page clock
                                     (station-sources (world/source-registry) station (now-on clock))
                                     station)))
