(ns pyregence.archetypes.observation-normalizer
  (:require [pyregence.wiring :as wiring]))

(defn =>ObservationNormalizer
  "What turns an observation, as an agency published it, into one PyreCast can
   take in, reading the units it was published in by UNIT-NORMALIZER,
   an IUnitNormalizer."
  [unit-normalizer]
  (wiring/-observation-normalizer (wiring/current) unit-normalizer))