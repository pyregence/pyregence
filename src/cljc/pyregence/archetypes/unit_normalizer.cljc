(ns pyregence.archetypes.unit-normalizer
  (:require [pyregence.wiring :as wiring]))

(defn =>UnitNormalizer
  []
  (wiring/-unit-normalizer (wiring/current)))