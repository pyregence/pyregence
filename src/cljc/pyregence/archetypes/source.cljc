(ns pyregence.archetypes.source
  (:require [pyregence.wiring :as wiring]))

(defn =>Source
  "Where an agency publishes what its stations report, reached at URI and
   waited on for no longer than TIMEOUT-MS, its observations read by
   OBSERVATION-NORMALIZER."
  [uri timeout-ms observation-normalizer]
  (wiring/-source (wiring/current) uri timeout-ms observation-normalizer))
