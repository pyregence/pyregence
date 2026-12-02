(ns pyregence.archetypes.station-catalogue
  (:require [pyregence.wiring :as wiring]))

(defn =>StationCatalogue
  "The weather stations PyreCast puts on its map."
  []
  (wiring/-station-catalogue (wiring/current)))