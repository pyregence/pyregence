(ns pyregence.archetypes.partner-networks
  (:require [pyregence.wiring :as wiring]))

(defn =>PartnerNetworks
  []
  (wiring/-partner-networks (wiring/current)))
