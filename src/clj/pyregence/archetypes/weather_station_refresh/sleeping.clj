(ns pyregence.archetypes.weather-station-refresh.sleeping
  (:refer-clojure :exclude [run!])
  (:require [pyregence.api.job               :as job]
            [pyregence.api.partner-networks  :as partner-networks]
            [pyregence.api.station-catalogue :as station-catalogue]
            [pyregence.sentry                :as sentry]
            [triangulum.logging              :refer [log-str]]))

(defn- refresh!
  [station-catalogue partner-networks]
  (try
    (let [stations-read? (station-catalogue/refresh-stations! station-catalogue)
          networks-read? (partner-networks/refresh-networks! partner-networks)]
      (log-str (if (and stations-read? networks-read?)
                 "Weather stations refreshed"
                 "Weather stations refreshed in part; trying again sooner"))
      (and stations-read? networks-read?))
    (catch Exception ex
      (sentry/report-exception! ex)
      (log-str "Weather stations not refreshed: " (ex-message ex))
      false)))

(defrecord SleepingWeatherStationRefresh [station-catalogue partner-networks ^long period-ms ^long retry-ms ^clojure.lang.Atom running]
  job/IJob
  (run! [_]
    (reset! running (future
                      (while true
                        (Thread/sleep (if (refresh! station-catalogue partner-networks)
                                        period-ms
                                        retry-ms)))))
    nil)
  (stop! [_]
    (some-> @running future-cancel)
    nil))

(defn WeatherStationRefresh
  [station-catalogue partner-networks ^long period-ms ^long retry-ms]
  (->SleepingWeatherStationRefresh station-catalogue partner-networks period-ms retry-ms (atom nil)))
