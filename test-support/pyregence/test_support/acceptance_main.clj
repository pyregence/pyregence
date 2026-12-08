(ns pyregence.test-support.acceptance-main
  "The acceptance suite's composition root: the same PyreCast as `pyregence.cli`,
   composed with a clock that can be pushed forward.

   This is what replaced -Dpyregence.clock.constructor. A flag naming a
   constructor left the choice with the accessor, which then had to resolve a
   symbol at first read; a second root makes the choice at the only place a
   choice belongs, and there is nothing left to resolve.

   The barrier is the classpath and not a conditional. `test-support` is not on
   :paths and not in :build-uberjar's :src-dirs, so no artifact contains this
   namespace and no production launch can name it -- see
   `pyregence.packaging-test`, which reads deps.edn and says so."
  (:gen-class)
  (:require [pyregence.api.source-registry        :as source-registry]
            [pyregence.archetypes.observation-normalizer :refer [=>ObservationNormalizer]]
            [pyregence.archetypes.partner-networks.datamart :as arch.partner-networks.datamart]
            [pyregence.archetypes.source-registry :refer [=>SourceRegistry]]
            [pyregence.archetypes.source.swob-ml  :as arch.source.swob-ml]
            [pyregence.archetypes.source.swob-realtime :as arch.source.swob-realtime]
            [pyregence.archetypes.station-catalogue.over-the-wire :as arch.station-catalogue.over-the-wire]
            [pyregence.archetypes.station-list-parser.environment-canada :as arch.station-list-parser.environment-canada]
            [pyregence.archetypes.station-list-parser.national-weather-service :as arch.station-list-parser.national-weather-service]
            [pyregence.archetypes.unit-normalizer :refer [=>UnitNormalizer]]
            [pyregence.cli                        :as cli]
            [pyregence.clock                      :as clock]
            [pyregence.datatypes.source-type      :as source-type]
            [pyregence.datatypes.station-list     :as station-list]
            [pyregence.runtime.world              :as world]
            [pyregence.test-support.advanceable-clock :as advanceable]
            [pyregence.test-support.stand-in-weather-services :as stand-in]
            [pyregence.test-support.weather-station-refresh-on-the-clock :as weather-station-refresh-on-the-clock]
            [pyregence.wiring                     :as wiring]
            [triangulum.config                    :refer [get-config]]))

(def ^:private request-timeout-ms
  "As `pyregence.cli` publishes it for a config.edn that names none."
  10000)

(defn- refresh-period-ms
  "How long to wait between refreshes of the weather stations, in
   milliseconds, as config.edn names it in minutes, which `pyregence.cli`
   reads the same way."
  ^long []
  (->> (get-config :pyregence.weather-stations/get-observation-stations-every-n-minutes)
       (* 1000 60)
       (long)))

(def ^:private refresh-retry-ms
  "How long to wait after a refresh that could not read everything before
   trying again, as `pyregence.cli` waits."
  (* 60 60 1000))

(defn- station-lists
  "Every agency's station list (pyregence.datatypes.station-list), asked for
   as `pyregence.cli` asks for it, from the stand-in at URI, e.g.
   \"http://127.0.0.1:41234\"."
  [^String uri]
  [(station-list/->station-list (str uri "/collections/swob-stations/items?f=json&lang=en&limit=5000")
                                (arch.station-list-parser.environment-canada/StationListParser)
                                {})
   (station-list/->station-list (str uri "/collections/swob-partner-stations/items?f=json&lang=en&limit=5000")
                                (arch.station-list-parser.environment-canada/StationListParser)
                                {})
   (station-list/->station-list (str uri "/stations")
                                (arch.station-list-parser.national-weather-service/StationListParser #{"MesoWest" "RAWS" "ASOS"}
                                                                                                     #{"0007W"})
                                {})])

(defn -main
  "Build the advanceable clock and the stand-in weather services, install them,
   and hand the rest to the dispatch. ECCC's sources and partner networks are
   the live ones, composed as `pyregence.cli/weather-station-world` composes
   them, reaching the stand-in ECCC, and so is the station catalogue, reading
   each agency's station list from it; the National Weather Service's source
   stays a stand-in. The catalogue and partner networks are read again as
   the acceptance clock is pushed, not on a thread that sleeps."
  [& args]
  (let [its-clock   (advanceable/advanceable-clock)
        arrangement (stand-in/shared-arrangement)
        eccc-uri    (stand-in/serve-eccc! arrangement its-clock)]
    (clock/install! its-clock)
    (wiring/with-wiring (wiring/->ServerWiring)
      (let [observation-normalizer (=>ObservationNormalizer (=>UnitNormalizer))
            captured               (stand-in/captured-readings observation-normalizer)
            partner-networks       (arch.partner-networks.datamart/PartnerNetworks eccc-uri request-timeout-ms its-clock)
            station-catalogue      (arch.station-catalogue.over-the-wire/StationCatalogue (station-lists eccc-uri) request-timeout-ms)]
        (world/set-world!
         (world/->World (-> (=>SourceRegistry)
                            (source-registry/register! source-type/swob-realtime
                                                       (arch.source.swob-realtime/Source eccc-uri request-timeout-ms observation-normalizer))
                            (source-registry/register! source-type/swob-ml
                                                       (arch.source.swob-ml/Source eccc-uri
                                                                                   eccc-uri
                                                                                   request-timeout-ms
                                                                                   observation-normalizer
                                                                                   partner-networks
                                                                                   its-clock))
                            (source-registry/register! source-type/nws-latest-observation
                                                       (stand-in/realtime-source arrangement captured its-clock)))
                        station-catalogue
                        partner-networks
                        (weather-station-refresh-on-the-clock/WeatherStationRefresh station-catalogue
                                                                                    partner-networks
                                                                                    its-clock
                                                                                    (refresh-period-ms)
                                                                                    refresh-retry-ms))))))
  (cli/run args))
