(ns pyregence.archetypes.station-list-parser
  (:require [pyregence.wiring :as wiring]))

(defn =>StationListParser
  "What reads an agency's list of its stations into station listings."
  []
  (wiring/-station-list-parser (wiring/current)))
