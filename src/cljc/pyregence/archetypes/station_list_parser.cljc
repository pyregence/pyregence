(ns pyregence.archetypes.station-list-parser
  (:require [pyregence.wiring :as wiring]))

(defn =>StationListParser
  []
  (wiring/-station-list-parser (wiring/current)))
