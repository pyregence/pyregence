(ns pyregence.archetypes.source-registry
  (:require [pyregence.wiring :as wiring]))

(defn =>SourceRegistry
  "The sources PyreCast can reach, each found by its source-type."
  []
  (wiring/-source-registry (wiring/current)))