(ns pyregence.test-support.acceptance-main
  "The acceptance suite's composition root: the same PyreCast as `pyregence.cli`,
   composed with a clock that can be pushed forward.

   This is what replaced -Dpyregence.clock.constructor. A flag naming a
   constructor left the choice with the accessor, which then had to resolve a
   symbol at first read; a second root makes the choice at the only place a
   choice belongs, and there is nothing left to resolve.

   The barrier is the classpath and not a conditional. `test-support` is not on
   :paths and not in :build-uberjar's :src-dirs, so no artifact contains this
   namespace and no production launch can name it -- see
   `pyregence.packaging-test`, which reads deps.edn and says so."
  (:gen-class)
  (:require [pyregence.cli                                    :as cli]
            [pyregence.clock                                  :as clock]
            [pyregence.runtime.weather-stations               :as weather-stations]
            [pyregence.test-support.advanceable-clock         :as advanceable]
            [pyregence.test-support.stand-in-weather-services :as stand-in]))

(def ^:private request-timeout-ms
  "As `pyregence.cli` publishes it for a config.edn that names none."
  10000)

(defn -main
  "Build the advanceable clock and the stand-in weather services, install them,
   and hand the rest to the dispatch. The weather stations reach the stand-in
   as production reaches ECCC and the NWS."
  [& args]
  (let [its-clock (advanceable/advanceable-clock)
        uri       (stand-in/serve! (stand-in/shared-arrangement) its-clock)]
    (clock/install! its-clock)
    (weather-stations/use-weather-services! {:eccc-api-uri       uri
                                             :eccc-datamart-uri  uri
                                             :nws-api-uri        uri
                                             :request-timeout-ms request-timeout-ms}))
  (cli/run args))
