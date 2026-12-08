(ns pyregence.runtime.world-test
  (:require [clojure.test                                     :refer [deftest is use-fixtures]]
            [pyregence.api.job                                :as job]
            [pyregence.archetypes.partner-networks.in-memory  :as arch.partner-networks.in-memory]
            [pyregence.archetypes.source-registry             :as arch.source-registry]
            [pyregence.archetypes.source-registry.in-memory   :as arch.source-registry.in-memory]
            [pyregence.archetypes.station-catalogue           :as arch.station-catalogue]
            [pyregence.archetypes.station-catalogue.in-memory :as arch.station-catalogue.in-memory]
            [pyregence.runtime.world                          :as world]
            [pyregence.wiring                                 :as wiring]))

(use-fixtures :each (fn [f]
                      (wiring/with-wiring
                        (reify
                          wiring/IWiring
                          (-source-registry [_]
                            (arch.source-registry.in-memory/SourceRegistry))
                          (-station-catalogue [_]
                            (arch.station-catalogue.in-memory/StationCatalogue [])))
                        (try
                          (f)
                          (finally
                            (world/set-world! nil))))))

(deftest the-services-a-root-sets-are-the-ones-every-caller-gets
  (let [registry (arch.source-registry/=>SourceRegistry)]
    (world/set-world! (world/->World registry
                                     (arch.station-catalogue/=>StationCatalogue)
                                     (arch.partner-networks.in-memory/PartnerNetworks {})
                                     (reify job/IJob (run! [_]) (stop! [_]))))
    (is (identical? registry (world/source-registry)))))

(deftest the-station-catalogue-a-root-sets-is-the-one-every-caller-gets
  (let [catalogue (arch.station-catalogue/=>StationCatalogue)]
    (world/set-world! (world/->World (arch.source-registry/=>SourceRegistry)
                                     catalogue
                                     (arch.partner-networks.in-memory/PartnerNetworks {})
                                     (reify job/IJob (run! [_]) (stop! [_]))))
    (is (identical? catalogue (world/station-catalogue)))))

(deftest the-partner-networks-a-root-sets-are-the-ones-every-caller-gets
  (let [partner-networks (arch.partner-networks.in-memory/PartnerNetworks {"1029" #{"bc-forestry"}})]
    (world/set-world! (world/->World (arch.source-registry/=>SourceRegistry)
                                     (arch.station-catalogue/=>StationCatalogue)
                                     partner-networks
                                     (reify job/IJob (run! [_]) (stop! [_]))))
    (is (identical? partner-networks (world/partner-networks)))))

(deftest the-weather-station-refresh-a-root-sets-is-the-one-every-caller-gets
  (let [refresh (reify job/IJob (run! [_]) (stop! [_]))]
    (world/set-world! (world/->World (arch.source-registry/=>SourceRegistry)
                                     (arch.station-catalogue/=>StationCatalogue)
                                     (arch.partner-networks.in-memory/PartnerNetworks {})
                                     refresh))
    (is (identical? refresh (world/weather-station-refresh)))))

(deftest asking-before-any-root-has-set-a-world-says-so
  (world/set-world! nil)
  (is (thrown-with-msg? clojure.lang.ExceptionInfo #"No world has been set"
                        (world/source-registry))))