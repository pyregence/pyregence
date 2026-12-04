(ns pyregence.archetypes.unit-normalizer.unit-normalizer-test
  (:require [clojure.test                                :refer [deftest is use-fixtures]]
            [pyregence.api.unit-normalizer               :as unit-normalizer]
            [pyregence.archetypes.unit-normalizer        :as arch.unit-normalizer]
            [pyregence.archetypes.unit-normalizer.registry :as arch.unit-normalizer.registry]
            [pyregence.datatypes.unit                    :as unit]
            [pyregence.wiring                            :as wiring]))

(use-fixtures :each (fn [f]
                      (wiring/with-wiring
                        (reify
                          wiring/IWiring
                          (-unit-normalizer [_]
                            (arch.unit-normalizer.registry/UnitNormalizer)))
                        (f))))

(deftest can-create-unit-normalizer
  (is (unit-normalizer/unit-normalizer?
       (arch.unit-normalizer/=>UnitNormalizer))))

(deftest degrees-celsius-are-one-unit-however-an-agency-spells-them
  (let [unit-normalizer (arch.unit-normalizer/=>UnitNormalizer)]
    ;; As Environment Canada spells it.
    (is (= unit/degrees-celsius
           (unit-normalizer/canonical-unit unit-normalizer "°C")))
    ;; As the US National Weather Service spells it.
    (is (= unit/degrees-celsius
           (unit-normalizer/canonical-unit unit-normalizer "wmoUnit:degC")))))

(deftest percent-is-one-unit-however-an-agency-spells-it
  (let [unit-normalizer (arch.unit-normalizer/=>UnitNormalizer)]
    ;; As Environment Canada spells it.
    (is (= unit/percent
           (unit-normalizer/canonical-unit unit-normalizer "%")))
    ;; As the US National Weather Service spells it.
    (is (= unit/percent
           (unit-normalizer/canonical-unit unit-normalizer "wmoUnit:percent")))))

(deftest kilometres-per-hour-are-one-unit-however-an-agency-spells-them
  (let [unit-normalizer (arch.unit-normalizer/=>UnitNormalizer)]
    ;; As Environment Canada spells it.
    (is (= unit/kilometres-per-hour
           (unit-normalizer/canonical-unit unit-normalizer "km/h")))
    ;; As the US National Weather Service spells it.
    (is (= unit/kilometres-per-hour
           (unit-normalizer/canonical-unit unit-normalizer "wmoUnit:km_h-1")))))

(deftest degrees-of-arc-are-one-unit-however-an-agency-spells-them
  (let [unit-normalizer (arch.unit-normalizer/=>UnitNormalizer)]
    ;; As Environment Canada spells it.
    (is (= unit/degrees-of-arc
           (unit-normalizer/canonical-unit unit-normalizer "°")))
    ;; As the US National Weather Service spells it.
    (is (= unit/degrees-of-arc
           (unit-normalizer/canonical-unit unit-normalizer "wmoUnit:degree_(angle)")))))

(deftest hectopascals-are-a-unit-as-environment-canada-spells-them
  (is (= unit/hectopascals
         (unit-normalizer/canonical-unit (arch.unit-normalizer/=>UnitNormalizer) "hPa"))))

(deftest pascals-are-a-unit-as-the-national-weather-service-spells-them
  (is (= unit/pascals
         (unit-normalizer/canonical-unit (arch.unit-normalizer/=>UnitNormalizer) "wmoUnit:Pa"))))

(deftest millimetres-are-a-unit-as-environment-canada-spells-them
  (is (= unit/millimetres
         (unit-normalizer/canonical-unit (arch.unit-normalizer/=>UnitNormalizer) "mm"))))

(deftest centimetres-are-a-unit-as-environment-canada-spells-them
  (is (= unit/centimetres
         (unit-normalizer/canonical-unit (arch.unit-normalizer/=>UnitNormalizer) "cm"))))

(deftest metres-are-a-unit-as-the-national-weather-service-spells-them
  (is (= unit/metres
         (unit-normalizer/canonical-unit (arch.unit-normalizer/=>UnitNormalizer) "wmoUnit:m"))))

(deftest kilograms-per-square-metre-are-a-unit-as-environment-canada-spells-them
  (is (= unit/kilograms-per-square-metre
         (unit-normalizer/canonical-unit (arch.unit-normalizer/=>UnitNormalizer) "kg/m²"))))

(deftest a-spelling-no-agency-registered-is-an-unrecognized-unit
  (is (= unit/unrecognized
         (unit-normalizer/canonical-unit (arch.unit-normalizer/=>UnitNormalizer) "parsecs"))))