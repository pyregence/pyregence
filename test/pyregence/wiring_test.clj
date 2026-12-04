(ns pyregence.wiring-test
  (:require [clojure.test                           :refer [deftest is]]
            [pyregence.api.source                   :as source]
            [pyregence.api.source-registry          :as source-registry]
            [pyregence.api.observation-normalizer   :as observation-normalizer]
            [pyregence.api.unit-normalizer          :as unit-normalizer]
            [pyregence.archetypes.observation-normalizer :as arch.observation-normalizer]
            [pyregence.archetypes.source-registry   :as arch.source-registry]
            [pyregence.archetypes.unit-normalizer   :as arch.unit-normalizer]
            [pyregence.datatypes.source-type        :as source-type]
            [pyregence.wiring                       :as wiring]))

(deftest on-the-server-a-source-registry-gives-back-what-a-root-registered
  (wiring/with-wiring (wiring/->ServerWiring)
    (let [a-source (reify
                     source/ISource
                     (retrieve! [_ _station]
                       "published"))
          registry (-> (arch.source-registry/=>SourceRegistry)
                       (source-registry/register! source-type/swob-realtime a-source))]
      (is (identical? a-source
                      (source-registry/get-source registry source-type/swob-realtime))))))

(deftest on-the-server-a-unit-normalizer-can-be-built
  (wiring/with-wiring (wiring/->ServerWiring)
    (is (unit-normalizer/unit-normalizer?
         (arch.unit-normalizer/=>UnitNormalizer)))))

(deftest on-the-server-an-observation-normalizer-can-be-built
  (wiring/with-wiring (wiring/->ServerWiring)
    (is (observation-normalizer/observation-normalizer?
         (arch.observation-normalizer/=>ObservationNormalizer (arch.unit-normalizer/=>UnitNormalizer))))))