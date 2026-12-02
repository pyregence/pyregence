(ns pyregence.archetypes.partner-networks.partner-networks-test
  (:require [clojure.test                                    :refer [deftest is]]
            [pyregence.api.partner-networks                  :as partner-networks]
            [pyregence.archetypes.partner-networks           :as arch.partner-networks]
            [pyregence.archetypes.partner-networks.in-memory :as arch.partner-networks.in-memory]
            [pyregence.wiring                                :as wiring]))

(deftest partner-networks-name-the-networks-they-were-given
  (wiring/with-wiring
    (reify
      wiring/IWiring
      (-partner-networks [_]
        (arch.partner-networks.in-memory/PartnerNetworks {"1029" #{"bc-forestry"}})))
    (is (= #{"bc-forestry"}
           (partner-networks/networks-of (arch.partner-networks/=>PartnerNetworks) "1029")))))

(deftest partner-networks-know-no-network-for-a-directory-they-were-not-given
  (wiring/with-wiring
    (reify
      wiring/IWiring
      (-partner-networks [_]
        (arch.partner-networks.in-memory/PartnerNetworks {"1029" #{"bc-forestry"}})))
    (is (= #{}
           (partner-networks/networks-of (arch.partner-networks/=>PartnerNetworks) "3050019")))))
