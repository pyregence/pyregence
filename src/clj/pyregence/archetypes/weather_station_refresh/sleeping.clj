(ns pyregence.archetypes.weather-station-refresh.sleeping
  "The weather stations read again on a thread of their own, which sleeps a
   period after each refresh."
  (:refer-clojure :exclude [run!])
  (:require [pyregence.api.job               :as job]
            [pyregence.api.partner-networks  :as partner-networks]
            [pyregence.api.station-catalogue :as station-catalogue]
            [pyregence.sentry                :as sentry]
            [triangulum.logging              :refer [log-str]]))

(defn- refresh!
  "Read again every station STATION-CATALOGUE, an IStationCatalogue, lists,
   and which networks file which partner stations, into PARTNER-NETWORKS, an
   IPartnerNetworks. A refresh that throws is reported to Sentry and logged,
   and does not stop the next one."
  [station-catalogue partner-networks]
  (try
    (station-catalogue/refresh-stations! station-catalogue)
    (partner-networks/refresh-networks! partner-networks)
    (log-str "Weather stations refreshed")
    (catch Exception ex
      (sentry/report-exception! ex)
      (log-str "Weather stations not refreshed: " (ex-message ex)))))

(defrecord ^{:doc "Refreshes STATION-CATALOGUE, an IStationCatalogue, and PARTNER-NETWORKS, an IPartnerNetworks, at once and then every PERIOD-MS, a long count of milliseconds, on the thread held in RUNNING, an atom."}
  SleepingWeatherStationRefresh [station-catalogue partner-networks ^long period-ms ^clojure.lang.Atom running]
  job/IJob
  (run! [_]
    (reset! running (future
                      (while true
                        (refresh! station-catalogue partner-networks)
                        (Thread/sleep period-ms))))
    nil)
  (stop! [_]
    (some-> @running future-cancel)
    nil))

(defn WeatherStationRefresh
  "Named for the concept, as every realization's one exported constructor is.
   STATION-CATALOGUE is an IStationCatalogue, PARTNER-NETWORKS an
   IPartnerNetworks, and PERIOD-MS a long count of milliseconds."
  [station-catalogue partner-networks ^long period-ms]
  (->SleepingWeatherStationRefresh station-catalogue partner-networks period-ms (atom nil)))
