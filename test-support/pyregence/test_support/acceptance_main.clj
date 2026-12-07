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
            [pyregence.archetypes.station-catalogue.in-memory :as arch.station-catalogue.in-memory]
            [pyregence.archetypes.unit-normalizer :refer [=>UnitNormalizer]]
            [pyregence.cli                        :as cli]
            [pyregence.clock                      :as clock]
            [pyregence.datatypes.source-type      :as source-type]
            [pyregence.runtime.world              :as world]
            [pyregence.test-support.advanceable-clock :as advanceable]
            [pyregence.test-support.stand-in-weather-services :as stand-in]
            [pyregence.wiring                     :as wiring]))

(def ^:private request-timeout-ms
  "As `pyregence.cli` publishes it for a config.edn that names none."
  10000)

(defn -main
  "Build the advanceable clock and the stand-in weather services, install them,
   and hand the rest to the dispatch. ECCC's sources and partner networks are
   the live ones, composed as `pyregence.cli/weather-station-world` composes
   them, reaching the stand-in ECCC; the National Weather Service's source and
   the station catalogue stay stand-ins."
  [& args]
  (let [its-clock   (advanceable/advanceable-clock)
        arrangement (stand-in/shared-arrangement)
        eccc-uri    (stand-in/serve-eccc! arrangement its-clock)]
    (clock/install! its-clock)
    (wiring/with-wiring (wiring/->ServerWiring)
      (let [observation-normalizer (=>ObservationNormalizer (=>UnitNormalizer))
            captured               (stand-in/captured-readings observation-normalizer)
            partner-networks       (arch.partner-networks.datamart/PartnerNetworks eccc-uri request-timeout-ms its-clock)]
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
                        (arch.station-catalogue.in-memory/StationCatalogue stand-in/station-listings)
                        partner-networks)))))
  (cli/run args))
