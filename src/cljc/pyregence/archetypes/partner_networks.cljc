(ns pyregence.archetypes.partner-networks
  (:require [pyregence.wiring :as wiring]))

(defn =>PartnerNetworks
  "Which of ECCC's partner networks publishes each partner station's files."
  []
  (wiring/-partner-networks (wiring/current)))
