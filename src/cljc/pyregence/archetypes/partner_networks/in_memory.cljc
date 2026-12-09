(ns pyregence.archetypes.partner-networks.in-memory
  (:require [pyregence.api.partner-networks :as partner-networks]))

(defrecord InMemoryPartnerNetworks [^clojure.lang.IPersistentMap networks-by-station-directory]
  partner-networks/IPartnerNetworks
  (networks-of [_ station-directory]
    (get networks-by-station-directory station-directory #{}))
  (refresh-networks! [_]
    true))

(defn PartnerNetworks
  [^clojure.lang.IPersistentMap networks-by-station-directory]
  (->InMemoryPartnerNetworks networks-by-station-directory))
