(ns pyregence.archetypes.unit-normalizer
  (:require [pyregence.wiring :as wiring]))

(defn =>UnitNormalizer
  "What turns a unit, as an agency spelled it, into the unit it means."
  []
  (wiring/-unit-normalizer (wiring/current)))