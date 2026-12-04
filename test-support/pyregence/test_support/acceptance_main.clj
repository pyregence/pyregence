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
            [pyregence.archetypes.partner-networks.in-memory :as arch.partner-networks.in-memory]
            [pyregence.archetypes.source-registry :refer [=>SourceRegistry]]
            [pyregence.archetypes.station-catalogue.in-memory :as arch.station-catalogue.in-memory]
            [pyregence.archetypes.unit-normalizer :refer [=>UnitNormalizer]]
            [pyregence.cli                        :as cli]
            [pyregence.clock                      :as clock]
            [pyregence.datatypes.source-type      :as source-type]
            [pyregence.runtime.world              :as world]
            [pyregence.test-support.advanceable-clock :as advanceable]
            [pyregence.test-support.stand-in-weather-services :as stand-in]
            [pyregence.wiring                     :as wiring]))

(defn -main
  "Build the advanceable clock and the stand-in weather services, install them,
   and hand the rest to the dispatch."
  [& args]
  (clock/install! (advanceable/advanceable-clock))
  (let [arrangement (stand-in/shared-arrangement)]
    (wiring/with-wiring (wiring/->ServerWiring)
      (let [captured (stand-in/captured-readings (=>ObservationNormalizer (=>UnitNormalizer)))]
        (world/set-world!
         (world/->World (-> (=>SourceRegistry)
                            (source-registry/register! source-type/swob-realtime
                                                       (stand-in/realtime-source arrangement captured))
                            (source-registry/register! source-type/swob-ml
                                                       (stand-in/station-file-source arrangement captured))
                            (source-registry/register! source-type/nws-latest-observation
                                                       (stand-in/realtime-source arrangement captured)))
                        (arch.station-catalogue.in-memory/StationCatalogue stand-in/station-listings)
                        (arch.partner-networks.in-memory/PartnerNetworks {}))))))
  (cli/run args))
