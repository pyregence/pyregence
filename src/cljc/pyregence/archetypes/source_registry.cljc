(ns pyregence.archetypes.source-registry
  (:require [pyregence.wiring :as wiring]))

(defn =>SourceRegistry
  []
  (wiring/-source-registry (wiring/current)))