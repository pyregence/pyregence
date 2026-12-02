(ns pyregence.archetypes.partner-networks.in-memory
  "Partner networks as a model held in this process."
  (:require [pyregence.api.partner-networks :as partner-networks]))

(defrecord ^{:doc "Partner networks naming, for each station directory in NETWORKS-BY-STATION-DIRECTORY, the networks that hold it."}
  InMemoryPartnerNetworks [networks-by-station-directory]
  partner-networks/IPartnerNetworks
  (networks-of [_ station-directory]
    (get networks-by-station-directory station-directory #{}))
  (refresh-networks! [_]
    nil))

(defn PartnerNetworks
  "Named for the concept, as every realization's one exported constructor is."
  [networks-by-station-directory]
  (->InMemoryPartnerNetworks networks-by-station-directory))
