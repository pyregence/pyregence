(ns pyregence.archetypes.station-catalogue
  (:require [pyregence.wiring :as wiring]))

(defn =>StationCatalogue
  []
  (wiring/-station-catalogue (wiring/current)))