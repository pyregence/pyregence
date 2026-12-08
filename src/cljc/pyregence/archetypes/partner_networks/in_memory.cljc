(ns pyregence.archetypes.partner-networks.in-memory
  "Partner networks as a model held in this process."
  (:require [pyregence.api.partner-networks :as partner-networks]))

(defrecord ^{:doc "Partner networks naming, for each station directory in NETWORKS-BY-STATION-DIRECTORY, a map from directory name to a set of network names, the networks that hold it, e.g. {\"1029\" #{\"bc-forestry\"}}."}
  InMemoryPartnerNetworks [^clojure.lang.IPersistentMap networks-by-station-directory]
  partner-networks/IPartnerNetworks
  (networks-of [_ station-directory]
    (get networks-by-station-directory station-directory #{}))
  (refresh-networks! [_]
    true))

(defn PartnerNetworks
  "Named for the concept, as every realization's one exported constructor is.
   NETWORKS-BY-STATION-DIRECTORY maps each station directory, a partner
   station's IATA id lower-cased, to the set of Datamart partner-network
   directory names that hold it, e.g. {\"1029\" #{\"bc-forestry\"}}."
  [^clojure.lang.IPersistentMap networks-by-station-directory]
  (->InMemoryPartnerNetworks networks-by-station-directory))
