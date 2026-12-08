(ns pyregence.archetypes.weather-station-refresh.sleeping
  "The weather stations read again on a thread of their own, which sleeps a
   period after each refresh that read everything, and a retry after one
   that fell short."
  (:refer-clojure :exclude [run!])
  (:require [pyregence.api.job               :as job]
            [pyregence.api.partner-networks  :as partner-networks]
            [pyregence.api.station-catalogue :as station-catalogue]
            [pyregence.sentry                :as sentry]
            [triangulum.logging              :refer [log-str]]))

(defn- refresh!
  "Read again every station STATION-CATALOGUE, an IStationCatalogue, lists,
   and which networks file which partner stations, into PARTNER-NETWORKS, an
   IPartnerNetworks. Answers whether both read everything. A refresh that
   throws fell short too; it is reported to Sentry and logged, and does not
   stop the next one."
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

(defrecord ^{:doc "Refreshes STATION-CATALOGUE, an IStationCatalogue, and PARTNER-NETWORKS, an IPartnerNetworks, at once and then every PERIOD-MS, or RETRY-MS after a refresh that fell short, each a long count of milliseconds, on the thread held in RUNNING, an atom."}
  SleepingWeatherStationRefresh [station-catalogue partner-networks ^long period-ms ^long retry-ms ^clojure.lang.Atom running]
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
  "Named for the concept, as every realization's one exported constructor is.
   STATION-CATALOGUE is an IStationCatalogue, PARTNER-NETWORKS an
   IPartnerNetworks, and PERIOD-MS and RETRY-MS long counts of milliseconds."
  [station-catalogue partner-networks ^long period-ms ^long retry-ms]
  (->SleepingWeatherStationRefresh station-catalogue partner-networks period-ms retry-ms (atom nil)))
