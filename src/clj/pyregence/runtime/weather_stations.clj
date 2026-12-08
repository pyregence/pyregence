(ns pyregence.runtime.weather-stations
  "What triangulum calls when the page asks for the weather stations on its
   map and the latest observation of one, and what refreshes them daily."
  (:require [pyregence.clock                             :as clock]
            [pyregence.datatypes.moment                  :as moment]
            [pyregence.weather-stations.catalogue        :as catalogue]
            [pyregence.weather-stations.partner-networks :as weather-stations.partner-networks]
            [pyregence.weather-stations.sources          :as sources]))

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
  "Reach the agencies at `services`, as `pyregence.weather-stations.sources`
   names them. Called by a composition root before anything serves a
   request."
  [services]
  (when-not services
    (throw (ex-info (str "config.edn names no :pyregence.weather-stations/weather-services; "
                         "copy it from config.default.edn.")
                    {})))
  (reset! weather-services services))

(defn- services
  []
  (or @weather-services
      (throw (ex-info (str "No weather services are set. A composition root calls "
                           "pyregence.runtime.weather-stations/use-weather-services! "
                           "before anything serves a request.")
                      {}))))

(def ^:private property-keys
  "The keys the page reads each agency's stations under: the agency's own.
   `station-sent-by-the-page` reads the id back."
  {:eccc {:id :msc_id            :name :name_en}
   :nws  {:id :stationIdentifier :name :name}})

(defn- as-feature
  "A station LISTING, as one GeoJSON feature, in the properties the page reads."
  [{:keys [agency id longitude latitude] station-name :name}]
  (let [{id-key :id name-key :name} (property-keys agency)]
    {:type       "Feature"
     :geometry   {:type        "Point"
                  :coordinates [longitude latitude]}
     :properties {id-key     id
                  name-key   station-name
                  :longitude longitude
                  :latitude  latitude}}))

(defn stations-on-the-map
  "Every station in `catalogue`, as one GeoJSON feature collection."
  [catalogue]
  {:type     "FeatureCollection"
   :features (map as-feature (catalogue/stations catalogue))})

(defn get-weather-stations
  "Called by name for the page."
  [_]
  (stations-on-the-map station-catalogue))

(defn station-sent-by-the-page
  "The station whose PROPERTIES, as `stations-on-the-map` sent them, the page
   sent back: ECCC's id is under :msc_id, the NWS's under :stationIdentifier."
  [{:keys [msc_id stationIdentifier]}]
  (if msc_id
    {:agency :eccc :id msc_id}
    {:agency :nws :id stationIdentifier}))

(defn deadline-passed?
  "Whether, at `now`, an observation asked for at `asked` has missed its
   deadline. Both are moments."
  [asked now ^long deadline-ms]
  (not (moment/no-older-than? asked now deadline-ms)))

(def ^:private observation-deadline-ms
  "How long, on PyreCast's clock, a click waits for its station's sources
   before the page is told the weather service is unavailable."
  15000)

(defn- now-on
  [clock]
  (moment/->moment (clock/now-ms clock)))

;; The deadline is read on PyreCast's clock, not the wall clock, so the
;; acceptance suite can pass it by moving its clock forward.
(defn- by-the-deadline!
  "What `lookup!`, a function of no arguments, answers, or nil once the
   deadline has passed on `clock`. The lookup is cancelled then, which frees
   the request thread; a request it has open still runs to its own timeout."
  [clock lookup!]
  (let [asked  (now-on clock)
        lookup (future (lookup!))]
    (loop []
      (let [answer (deref lookup 100 ::still-asking)]
        (cond
          (not= ::still-asking answer)
          answer

          (deadline-passed? asked (now-on clock) observation-deadline-ms)
          (do (future-cancel lookup)
              nil)

          :else
          (recur))))))

(defn latest-observation-for-the-page
  "What `lookup!` answers, as the Weather Station Tool shows it: \"observed\",
   or \"service-unavailable\" when it has no observation or has not answered
   by the deadline on `clock`."
  [clock lookup!]
  (if-let [observation (by-the-deadline! clock lookup!)]
    (assoc observation :observation-status "observed")
    {:observation-status "service-unavailable"}))

(defn get-latest-observation
  "Called by name for the page, with the `properties` of the station clicked, as
   `stations-on-the-map` sent them."
  [_ properties]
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
