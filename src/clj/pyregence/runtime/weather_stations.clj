(ns pyregence.runtime.weather-stations
  "What triangulum calls when the page asks for the stations to put on its map."
  (:require [pyregence.datatypes.moment          :as moment]
            [pyregence.clock                     :as clock]
            [pyregence.weather-stations.catalogue :as catalogue]
            [pyregence.weather-stations.partner-networks :as weather-stations.partner-networks]
            [pyregence.weather-stations.sources  :as sources]))

(defonce ^:private weather-services
  ;; defonce so that reloading this namespace at a REPL keeps what the running
  ;; server was started with. triangulum calls the handlers and the refresh
  ;; worker on threads of its own, so they read these rather than take them.
  (atom nil))

(defonce ^:private station-catalogue
  (atom {}))

(defonce ^:private partner-networks
  (atom {}))

(defn use-weather-services!
  "Reach the agencies at SERVICES, as `pyregence.weather-stations.sources`
   names them. Called by a composition root before anything serves a
   request."
  [services]
  (reset! weather-services services))

(defn- services
  []
  (or @weather-services
      (throw (ex-info (str "No weather services are set. A composition root calls "
                           "pyregence.runtime.weather-stations/use-weather-services! "
                           "before anything serves a request.")
                      {}))))

(def ^:private property-keys
  "The keys each agency's stations are read under by the page, which takes
   them from the agency's own replies."
  {:eccc {:id :msc_id            :name :name_en}
   :nws  {:id :stationIdentifier :name :name}})

(defn- as-feature
  "A station LISTING, as one GeoJSON feature, in the properties the page reads."
  [{:keys [agency id name longitude latitude]}]
  (let [{id-key :id name-key :name} (property-keys agency)]
    {:type       "Feature"
     :geometry   {:type        "Point"
                  :coordinates [longitude latitude]}
     :properties {id-key     id
                  name-key   name
                  :longitude longitude
                  :latitude  latitude}}))

(defn- feature-collection
  "FEATURES as one GeoJSON feature collection. FEATURES are GeoJSON feature
   maps, as `as-feature` makes them."
  [^clojure.lang.Sequential features]
  {:type     "FeatureCollection"
   :features features})

(defn stations-on-the-map
  "Every station in CATALOGUE, as the page draws them."
  [catalogue]
  (feature-collection
   (map as-feature (catalogue/stations catalogue))))

(defn get-weather-stations
  "Called by name for the page, with its session, which the stations do not
   depend on."
  [_]
  (stations-on-the-map station-catalogue))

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
    {:agency agency :id (get properties (id-key agency))}))

(def ^:private observed
  "The status the page shows a station under when it has an observation."
  "observed")

(def ^:private service-unavailable
  "The status the page shows a station under when none of its sources
   answered."
  "service-unavailable")

(defn deadline-passed?
  "Whether, at NOW, an observation asked for at ASKED has missed its
   deadline, DEADLINE-MS, a long count of milliseconds. NOW and ASKED are
   moments (pyregence.datatypes.moment)."
  [asked now ^long deadline-ms]
  (not (moment/no-older-than? asked now deadline-ms)))

(def ^:private observation-deadline-ms
  "How long, on PyreCast's clock, a click waits for its station's sources
   before the page is told the weather service is unavailable."
  15000)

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

(defn- by-the-deadline!
  "What LOOKUP!, a function of no arguments, answers, or nil once the
   deadline has passed on CLOCK, a pyregence.clock/IClock, without an answer.
   The lookup is cancelled then, which frees the request thread; a request it
   has open still runs to its own timeout."
  [clock lookup!]
  (let [asked  (now-on clock)
        lookup (future (lookup!))]
    (loop []
      (let [answer (deref lookup tick-ms still-asking)]
        (cond
          (answered? answer)
          answer

          (deadline-passed? asked (now-on clock) observation-deadline-ms)
          (do (future-cancel lookup)
              nil)

          :else
          (recur))))))

(defn latest-observation-for-the-page
  "What LOOKUP!, a function of no arguments, answers, as the Weather Station
   Tool shows it: the weather service is unavailable if it has no observation
   or has not answered by the deadline, as CLOCK, a pyregence.clock/IClock,
   reckons it."
  [clock lookup!]
  (if-let [observation (by-the-deadline! clock lookup!)]
    (assoc observation :observation-status observed)
    {:observation-status service-unavailable}))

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
                                     #(sources/latest-observation (services)
                                                                  partner-networks
                                                                  station
                                                                  (now-on clock)))))

(defn refresh-weather-stations!
  "Read again every station the agencies list, and which networks file which
   partner stations."
  []
  (catalogue/refresh! station-catalogue (services))
  (weather-stations.partner-networks/refresh! partner-networks (services) (now-on (clock/clock))))
