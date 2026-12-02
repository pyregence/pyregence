(ns pyregence.wiring-test
  (:require [clojure.test                           :refer [deftest is]]
            [pyregence.api.observation-normalizer   :as observation-normalizer]
            [pyregence.api.unit-normalizer          :as unit-normalizer]
            [pyregence.archetypes.observation-normalizer :as arch.observation-normalizer]
            [pyregence.archetypes.unit-normalizer   :as arch.unit-normalizer]
            [pyregence.wiring                       :as wiring]))

(deftest on-the-server-a-unit-normalizer-can-be-built
  (wiring/with-wiring (wiring/->ServerWiring)
    (is (unit-normalizer/unit-normalizer?
         (arch.unit-normalizer/=>UnitNormalizer)))))

(deftest on-the-server-an-observation-normalizer-can-be-built
  (wiring/with-wiring (wiring/->ServerWiring)
    (is (observation-normalizer/observation-normalizer?
         (arch.observation-normalizer/=>ObservationNormalizer (arch.unit-normalizer/=>UnitNormalizer))))))