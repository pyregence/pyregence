(ns pyregence.archetypes.unit-normalizer.registry
  "Normalizes by the vocabularies registered for the ways agencies spell units.
   A new agency's spelling is one more `register-vocabulary!` below; nothing
   else changes."
  (:require [pyregence.api.unit-normalizer :as unit-normalizer]
            [pyregence.datatypes.unit      :as unit]))

(def ^:private vocabularies
  "Every registered vocabulary, each mapping an agency's spellings to units."
  (atom []))

(defn- register-vocabulary!
  "From now on, read each spelling in VOCABULARY as the unit it maps to,
   VOCABULARY being a map of each String spelling to a unit
   (pyregence.datatypes.unit), e.g. {\"°C\" unit/degrees-celsius}."
  [^clojure.lang.IPersistentMap vocabulary]
  (swap! vocabularies conj vocabulary))

(defn- registered?
  "Whether some registered vocabulary reads SPELLED, a String, a unit as an
   agency spelled it, e.g. \"°C\" or \"wmoUnit:degC\"."
  [^String spelled]
  (boolean (some (fn [vocabulary] (contains? vocabulary spelled)) @vocabularies)))

(defn- registered-unit
  "The unit the first vocabulary that reads SPELLED, a String, a unit as an
   agency spelled it, e.g. \"°C\" or \"wmoUnit:degC\", maps it to."
  [^String spelled]
  (some (fn [vocabulary] (get vocabulary spelled)) @vocabularies))

;; Environment Canada's SWOB, as SWOB-ML and api.weather.gc.ca spell units.
(register-vocabulary! {"°C"    unit/degrees-celsius
                        "%"     unit/percent
                        "km/h"  unit/kilometres-per-hour
                        "°"     unit/degrees-of-arc
                        "hPa"   unit/hectopascals
                        "mm"    unit/millimetres
                        "cm"    unit/centimetres
                        "kg/m²" unit/kilograms-per-square-metre})

;; The US National Weather Service's API, which spells units as WMO codes.
(register-vocabulary! {"wmoUnit:degC"           unit/degrees-celsius
                        "wmoUnit:percent"        unit/percent
                        "wmoUnit:km_h-1"         unit/kilometres-per-hour
                        "wmoUnit:degree_(angle)" unit/degrees-of-arc
                        "wmoUnit:Pa"             unit/pascals
                        "wmoUnit:m"              unit/metres})

(defrecord ^{:doc "A unit normalizer answering from registered vocabularies."}
  RegistryUnitNormalizer []
  unit-normalizer/IUnitNormalizer
  (canonical-unit [_ spelled]
    (if (registered? spelled)
      (registered-unit spelled)
      unit/unrecognized)))

(defn UnitNormalizer
  "Named for the concept, as every realization's one exported constructor is."
  []
  (->RegistryUnitNormalizer))