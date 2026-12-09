(ns pyregence.archetypes.source
  (:require [pyregence.wiring :as wiring]))

(defn =>Source
  [^String uri ^long timeout-ms observation-normalizer]
  (wiring/-source (wiring/current) uri timeout-ms observation-normalizer))
