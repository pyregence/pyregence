(ns pyregence.cli-test
  (:require [clojure.test                    :refer [deftest is]]
            [pyregence.api.source-registry   :as source-registry]
            [pyregence.cli                   :as cli]
            [pyregence.clock                 :as clock]
            [pyregence.datatypes.source-type :as source-type]
            [pyregence.runtime.world         :as world]
            [pyregence.wiring                :as wiring]))

(deftest a-production-launch-reaches-every-source-the-weather-stations-try
  (try
    (wiring/with-wiring (wiring/->ServerWiring)
      (world/set-world! (cli/weather-station-world {:eccc-api-uri       "https://api.weather.gc.ca"
                                                    :eccc-datamart-uri  "https://dd.weather.gc.ca"
                                                    :nws-api-uri        "https://api.weather.gov"
                                                    :request-timeout-ms 10000}
                                                   (clock/->SystemClock)
                                                   (* 24 60 60 1000))))
    (is (= #{source-type/swob-realtime source-type/swob-ml source-type/nws-latest-observation}
           (source-registry/source-types (world/source-registry))))
    (finally
      (world/set-world! nil))))
