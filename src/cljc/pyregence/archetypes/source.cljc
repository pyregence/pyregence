(ns pyregence.archetypes.source
  (:require [pyregence.wiring :as wiring]))

(defn =>Source
  "Where an agency publishes what its stations report, reached at URI and
   waited on for no longer than TIMEOUT-MS. URI is the service's base URI with
   no trailing slash, e.g. \"https://api.weather.gc.ca\" or
   \"https://api.weather.gov\"."
  [^String uri ^long timeout-ms]
  (wiring/-source (wiring/current) uri timeout-ms))
