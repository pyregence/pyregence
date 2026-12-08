(ns pyregence.cli
  (:gen-class)
  (:require
   [pyregence.api.source-registry                              :as source-registry]
   [pyregence.archetypes.observation-normalizer                :refer [=>ObservationNormalizer]]
   [pyregence.archetypes.partner-networks.datamart             :as arch.partner-networks.datamart]
   [pyregence.archetypes.source-registry                       :refer [=>SourceRegistry]]
   [pyregence.archetypes.source.nws-latest-observation         :as arch.source.nws-latest-observation]
   [pyregence.archetypes.source.swob-ml                        :as arch.source.swob-ml]
   [pyregence.archetypes.source.swob-realtime                  :as arch.source.swob-realtime]
   [pyregence.archetypes.station-catalogue.over-the-wire       :as arch.station-catalogue.over-the-wire]
   [pyregence.archetypes.weather-station-refresh.sleeping      :as arch.weather-station-refresh.sleeping]
   [pyregence.archetypes.station-list-parser.environment-canada :as arch.station-list-parser.environment-canada]
   [pyregence.archetypes.station-list-parser.national-weather-service :as arch.station-list-parser.national-weather-service]
   [pyregence.archetypes.unit-normalizer                       :refer [=>UnitNormalizer]]
   [pyregence.clock                                            :as clock]
   [pyregence.datatypes.source-type                            :as source-type]
   [pyregence.datatypes.station-list                           :as station-list]
   [pyregence.runtime.world                                    :as world]
   [pyregence.sentry                                           :as sentry]
   [pyregence.wiring                                           :as wiring]
   [triangulum.build-db                                        :as build-db]
   [triangulum.cli                                             :refer [get-cli-options]]
   [triangulum.config                                          :refer [get-config]]
   [triangulum.server                                          :as server]))

(def cli-actions {:server   {:description "Manage web-server"}
                  :build-db {:description "Manage database"}})

(def ^:private asked-by
  "Who PyreCast tells each agency is asking, as ECCC's and the NWS's usage
   policies ask."
  "(pyrecast.org, support@sig-gis.com)")

(def ^:private published-weather-services
  "Where each agency publishes, for a config.edn that names none."
  {:eccc-api-uri       "https://api.weather.gc.ca"
   :eccc-datamart-uri  "https://dd.weather.gc.ca"
   :nws-api-uri        "https://api.weather.gov"
   :request-timeout-ms 10000})

(defn- station-lists
  "Every agency's station list (pyregence.datatypes.station-list), as PyreCast
   asks for it from WEATHER-SERVICES. The NWS names a station's provider only
   when asked to by Feature-Flags. WEATHER-SERVICES has the shape of
   `published-weather-services`: :eccc-api-uri, ECCC's API root, such as
   \"https://api.weather.gc.ca\"; :eccc-datamart-uri, ECCC's Datamart root,
   such as \"https://dd.weather.gc.ca\"; :nws-api-uri, the NWS's API root, such
   as \"https://api.weather.gov\"; and :request-timeout-ms, a whole number of
   milliseconds, such as 10000."
  [{:keys [eccc-api-uri nws-api-uri]}]
  [(station-list/->station-list (str eccc-api-uri "/collections/swob-stations/items?f=json&lang=en&limit=5000")
                                (arch.station-list-parser.environment-canada/StationListParser)
                                {"User-Agent" asked-by})
   (station-list/->station-list (str eccc-api-uri "/collections/swob-partner-stations/items?f=json&lang=en&limit=5000")
                                (arch.station-list-parser.environment-canada/StationListParser)
                                {"User-Agent" asked-by})
   (station-list/->station-list (str nws-api-uri "/stations")
                                (arch.station-list-parser.national-weather-service/StationListParser #{"MesoWest" "RAWS" "ASOS"}
                                                                                                     #{"0007W"})
                                {"User-Agent"    asked-by
                                 "Feature-Flags" "obs_station_provider"})])

(defn- refresh-period-ms
  "How long to wait between refreshes of the weather stations, in
   milliseconds, as config.edn names it in minutes."
  ^long []
  (->> (get-config :pyregence.weather-stations/get-observation-stations-every-n-minutes)
       (* 1000 60)
       (long)))

(def ^:private refresh-retry-ms
  "How long to wait after a refresh of the weather stations that could not
   read everything before trying again, in milliseconds: an agency that was
   down then is usually back within the hour."
  (* 60 60 1000))

(defn weather-station-world
  "Everything the weather stations reach in production, from where each agency
   publishes in WEATHER-SERVICES, the hour read from CLOCK, a
   pyregence.clock/IClock. Called inside the server wiring, since the
   normalizers are built through it. WEATHER-SERVICES has the shape of
   `published-weather-services`: :eccc-api-uri, ECCC's API root, such as
   \"https://api.weather.gc.ca\"; :eccc-datamart-uri, ECCC's Datamart root,
   such as \"https://dd.weather.gc.ca\"; :nws-api-uri, the NWS's API root, such
   as \"https://api.weather.gov\"; and :request-timeout-ms, a whole number of
   milliseconds, such as 10000. The station catalogue and partner networks
   are read again every REFRESH-PERIOD-MS, a long count of milliseconds, or
   an hour after a refresh that fell short, once the get-weather-stations
   worker runs the world's refresh."
  [{:keys [eccc-api-uri eccc-datamart-uri nws-api-uri request-timeout-ms] :as weather-services} clock ^long refresh-period-ms]
  (let [observation-normalizer (=>ObservationNormalizer (=>UnitNormalizer))
        partner-networks       (arch.partner-networks.datamart/PartnerNetworks eccc-datamart-uri request-timeout-ms clock)
        station-catalogue      (arch.station-catalogue.over-the-wire/StationCatalogue (station-lists weather-services) request-timeout-ms)]
    (world/->World (-> (=>SourceRegistry)
                       (source-registry/register! source-type/swob-realtime
                                                  (arch.source.swob-realtime/Source eccc-api-uri request-timeout-ms observation-normalizer))
                       (source-registry/register! source-type/swob-ml
                                                  (arch.source.swob-ml/Source eccc-api-uri
                                                                              eccc-datamart-uri
                                                                              request-timeout-ms
                                                                              observation-normalizer
                                                                              partner-networks
                                                                              clock))
                       (source-registry/register! source-type/nws-latest-observation
                                                  (arch.source.nws-latest-observation/Source nws-api-uri request-timeout-ms observation-normalizer)))
                   station-catalogue
                   partner-networks
                   (arch.weather-station-refresh.sleeping/WeatherStationRefresh station-catalogue partner-networks refresh-period-ms refresh-retry-ms))))

(defn run
  "The dispatch, with no opinion about what this process was composed out of.

   Split from -main so that a root other than this one -- the acceptance suite
   has one, on a source path no artifact carries -- can compose differently and
   still reach the same subcommands. Nothing in here installs anything."
  [args]
  (if-let [{:keys [action]}
           (get-cli-options
            (take 1 (filter (set (map name (keys cli-actions))) args))
            {}
            cli-actions
            "cli")]
    (let [subtask-args (remove #{(name action)} args)]
      (case action
        :server   (apply server/-main subtask-args)
        :build-db (apply build-db/-main subtask-args)
        nil))
    (System/exit 0)))

(defn -main
  "The composition root for every launch that ships: the uberjar names this
   namespace as its :main-ns, and the :server and :cli aliases enter here too.

   It builds the wall clock and installs it, and sets the world the weather
   stations reach -- the agencies' live services -- before dispatching. For the
   clock that is the whole of the decision -- `pyregence.clock` holds what it
   is handed and chooses nothing -- and it is why there is no launch flag or
   config key naming a clock: selecting one means having a different root, and
   only test-support has one. Where the agencies publish can be named in
   config.edn, under :pyregence.weather-stations/weather-services; a config
   that names none reaches the agencies' public services."
  [& args]
  (let [system-clock (clock/->SystemClock)]
    (clock/install! system-clock)
    (sentry/init!)
    (wiring/with-wiring (wiring/->ServerWiring)
      (-> published-weather-services
          (merge (get-config :pyregence.weather-stations/weather-services))
          (weather-station-world system-clock (refresh-period-ms))
          world/set-world!)))
  (run args))
