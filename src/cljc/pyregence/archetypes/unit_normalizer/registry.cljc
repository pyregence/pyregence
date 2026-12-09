(ns pyregence.archetypes.unit-normalizer.registry
  (:require [pyregence.api.unit-normalizer :as unit-normalizer]
            [pyregence.datatypes.unit      :as unit]))

(def ^:private vocabularies
  (atom []))

(defn- register-vocabulary!
  [^clojure.lang.IPersistentMap vocabulary]
  (swap! vocabularies conj vocabulary))

(defn- registered?
  [^String spelled]
  (boolean (some (fn [vocabulary] (contains? vocabulary spelled)) @vocabularies)))

(defn- registered-unit
  [^String spelled]
  (some (fn [vocabulary] (get vocabulary spelled)) @vocabularies))

(register-vocabulary! {"°C"    unit/degrees-celsius
                        "%"     unit/percent
                        "km/h"  unit/kilometres-per-hour
                        "°"     unit/degrees-of-arc
                        "hPa"   unit/hectopascals
                        "mm"    unit/millimetres
                        "cm"    unit/centimetres
                        "kg/m²" unit/kilograms-per-square-metre})

(register-vocabulary! {"wmoUnit:degC"           unit/degrees-celsius
                        "wmoUnit:percent"        unit/percent
                        "wmoUnit:km_h-1"         unit/kilometres-per-hour
                        "wmoUnit:degree_(angle)" unit/degrees-of-arc
                        "wmoUnit:Pa"             unit/pascals
                        "wmoUnit:m"              unit/metres})

(defrecord RegistryUnitNormalizer []
  unit-normalizer/IUnitNormalizer
  (canonical-unit [_ spelled]
    (if (registered? spelled)
      (registered-unit spelled)
      unit/unrecognized)))

(defn UnitNormalizer
  []
  (->RegistryUnitNormalizer))