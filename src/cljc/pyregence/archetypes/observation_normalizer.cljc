(ns pyregence.archetypes.observation-normalizer
  (:require [pyregence.wiring :as wiring]))

(defn =>ObservationNormalizer
  [unit-normalizer]
  (wiring/-observation-normalizer (wiring/current) unit-normalizer))