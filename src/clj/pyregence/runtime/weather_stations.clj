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
  "LISTING, a station listing (pyregence.datatypes.station-listing), as one
   GeoJSON feature, in the properties the page reads."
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
  "FEATURES as one GeoJSON feature collection. FEATURES are GeoJSON feature
   maps, as `as-feature` makes them."
  [^clojure.lang.Sequential features]
  {:type     "FeatureCollection"
   :features features})

(defn stations-on-the-map
  "Every station in STATION-CATALOGUE, an IStationCatalogue, as the page draws
   them."
  [station-catalogue]
  (feature-collection
   (map as-feature (station-catalogue/get-stations! station-catalogue))))

(defn get-weather-stations
  "Called by name for the page, with its session, which the stations do not
   depend on."
  [_]
  (stations-on-the-map (world/station-catalogue)))

(defn- id-key
  "The key the page reads AGENCY's station ids under. AGENCY is an agency
   (pyregence.datatypes.agency)."
  [agency]
  (:id (property-keys agency)))

(defn- agency-whose-id-is-in
  "The agency (pyregence.datatypes.agency) whose stations the page reads under
   a key PROPERTIES has.

   PROPERTIES are read under the key `property-keys` names for its agency:
   ECCC's under :msc_id, such as

     {:msc_id \"8102848\" :name_en \"MECHANIC SETTLEMENT\"
      :longitude -65.165 :latitude 45.693611}

   and the NWS's under :stationIdentifier, such as

     {:stationIdentifier \"KSAC\" :name \"Sacramento Executive Airport\"
      :longitude -121.49 :latitude 38.51}"
  [^clojure.lang.IPersistentMap properties]
  (some (fn [agency]
          (when (contains? properties (id-key agency)) agency))
        (keys property-keys)))

(defn station-sent-by-the-page
  "The station (pyregence.datatypes.station) whose PROPERTIES, as the map gave
   them to the page, the page sent back. They are the :properties
   `stations-on-the-map` sent the page for the station.

   PROPERTIES are read under the key `property-keys` names for its agency:
   ECCC's under :msc_id, such as

     {:msc_id \"8102848\" :name_en \"MECHANIC SETTLEMENT\"
      :longitude -65.165 :latitude 45.693611}

   and the NWS's under :stationIdentifier, such as

     {:stationIdentifier \"KSAC\" :name \"Sacramento Executive Airport\"
      :longitude -121.49 :latitude 38.51}"
  [^clojure.lang.IPersistentMap properties]
  (let [agency (agency-whose-id-is-in properties)]
    (station/->station agency (get properties (id-key agency)))))

(def ^:private realtime-max-age-ms
  "How old a realtime observation may be and still count as current. ECCC's
   realtime collection has kept serving a station's last observation for days
   after it stopped updating."
  (* 2 60 60 1000))

(defn- source-tries
  "Where each agency's stations are observed, in the order they are tried,
   each with how it is tried as of NOW, a moment (pyregence.datatypes.moment)."
  [now]
  {agency/environment-canada       [[source-type/swob-realtime (strategy/once-if-current-at now realtime-max-age-ms)]
                                    [source-type/swob-ml strategy/once]]
   agency/national-weather-service [[source-type/nws-latest-observation strategy/once]]})

(defn station-sources
  "STATION's sources in SOURCE-REGISTRY, an ISourceRegistry, tried in turn as
   one, as of NOW, a moment (pyregence.datatypes.moment). STATION is a station
   (pyregence.datatypes.station)."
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
  "QUANTITY, a quantity (pyregence.datatypes.quantity), as the page reads it."
  [quantity]
  {:value (quantity/value quantity)
   :unit  (quantity/unit quantity)})

(defn- observed-for-the-page
  "OBSERVATION, an observation (pyregence.datatypes.observation), as the
   Weather Station Tool shows it."
  [observation]
  {:observation-status observed
   :observed-at        (observation/observed-at observation)
   :readings           (update-vals (observation/readings observation) as-sent)})

(defn deadline-passed?
  "Whether, at NOW, an observation asked for at ASKED has missed its
   deadline, DEADLINE-MS, a long count of milliseconds. NOW and ASKED are
   moments (pyregence.datatypes.moment)."
  [asked now ^long deadline-ms]
  (not (moment/no-older-than? asked now deadline-ms)))

(def ^:private observation-deadline-ms
  "How long, on PyreCast's clock, a click waits for its station's sources
   before the page is told the weather service is unavailable. A click makes
   its requests to ECCC one after another, which took 1.5 to 3 s in all
   on 2026-12-08, so this leaves it room without keeping a user waiting
   much longer than a working ECCC would."
  5000)

(def ^:private tick-ms
  "How often, in milliseconds, a waiting click asks PyreCast's clock whether
   its deadline has passed."
  100)

(def ^:private still-asking
  "Stands in for the answer of a lookup that has not finished."
  ::still-asking)

(defn- answered?
  "Whether ANSWER, what a lookup gave or `still-asking`, is the lookup's."
  [answer]
  (not= still-asking answer))

(defn- now-on
  "The present, as CLOCK, a pyregence.clock/IClock, reckons it."
  [clock]
  (moment/->moment (clock/now-ms clock)))

(defn- retrieved-by-the-deadline!
  "What SOURCE, an ISource, reports for STATION, a station
   (pyregence.datatypes.station), or unavailable once the deadline has passed
   on CLOCK, a pyregence.clock/IClock, without an answer. The lookup is
   cancelled then, which frees the request thread; a request it has open still
   runs to its own timeout."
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
  "What SOURCE, an ISource, reports for STATION, a station
   (pyregence.datatypes.station), as the Weather Station Tool shows it: the
   weather service is unavailable if SOURCE has not answered by the deadline,
   as CLOCK, a pyregence.clock/IClock, reckons it."
  [clock source station]
  (let [observation (retrieved-by-the-deadline! clock source station)]
    (if (observation/observed? observation)
      (observed-for-the-page observation)
      {:observation-status service-unavailable})))

(defn get-latest-observation
  "Called by name for the page, with its session, which the observation does
   not depend on, and the PROPERTIES of the station clicked, as
   `stations-on-the-map` sent them to the page.

   PROPERTIES are read under the key `property-keys` names for its agency:
   ECCC's under :msc_id, such as

     {:msc_id \"8102848\" :name_en \"MECHANIC SETTLEMENT\"
      :longitude -65.165 :latitude 45.693611}

   and the NWS's under :stationIdentifier, such as

     {:stationIdentifier \"KSAC\" :name \"Sacramento Executive Airport\"
      :longitude -121.49 :latitude 38.51}"
  [_ ^clojure.lang.IPersistentMap properties]
  (let [clock   (clock/clock)
        station (station-sent-by-the-page properties)]
    (latest-observation-for-the-page clock
                                     (station-sources (world/source-registry) station (now-on clock))
                                     station)))

(defn refresh-weather-stations!
  "Read again every station the agencies list, into STATION-CATALOGUE, an
   IStationCatalogue, and which networks file which partner stations, into
   PARTNER-NETWORKS, an IPartnerNetworks."
  [station-catalogue partner-networks]
  (station-catalogue/refresh-stations! station-catalogue)
  (partner-networks/refresh-networks! partner-networks))
