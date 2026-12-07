(ns pyregence.runtime.world-test
  (:require [clojure.test                                     :refer [deftest is use-fixtures]]
            [pyregence.archetypes.partner-networks.in-memory  :as arch.partner-networks.in-memory]
            [pyregence.runtime.world                          :as world]))

(use-fixtures :each (fn [f]
                      (try
                        (f)
                        (finally
                          (world/set-world! nil)))))

(deftest the-weather-services-a-root-sets-are-the-ones-every-caller-gets
  (let [weather-services {:nws-api-uri "https://api.weather.gov"}]
    (world/set-world! (world/->World weather-services (atom {}) (arch.partner-networks.in-memory/PartnerNetworks {})))
    (is (identical? weather-services (world/weather-services)))))

(deftest the-station-catalogue-a-root-sets-is-the-one-every-caller-gets
  (let [catalogue (atom {})]
    (world/set-world! (world/->World {} catalogue (arch.partner-networks.in-memory/PartnerNetworks {})))
    (is (identical? catalogue (world/station-catalogue)))))

(deftest the-partner-networks-a-root-sets-are-the-ones-every-caller-gets
  (let [partner-networks (arch.partner-networks.in-memory/PartnerNetworks {"1029" #{"bc-forestry"}})]
    (world/set-world! (world/->World {}
                                     (atom {})
                                     partner-networks))
    (is (identical? partner-networks (world/partner-networks)))))

(deftest asking-before-any-root-has-set-a-world-says-so
  (world/set-world! nil)
  (is (thrown-with-msg? clojure.lang.ExceptionInfo #"No world has been set"
                        (world/weather-services))))