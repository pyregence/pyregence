(ns pyregence.test-support.weather-station-refresh-on-the-clock
  (:refer-clojure :exclude [run!])
  (:require [pyregence.api.job                    :as job]
            [pyregence.api.partner-networks       :as partner-networks]
            [pyregence.api.station-catalogue      :as station-catalogue]
            [pyregence.clock                      :as clock]
            [pyregence.datatypes.moment           :as moment]
            [pyregence.datatypes.refresh-schedule :as refresh-schedule]
            [pyregence.test-support.advanceable-clock :as advanceable]
            [triangulum.logging                   :refer [log-str]]))

(defn- refresh-if-due!
  [station-catalogue partner-networks clock ^clojure.lang.Atom schedule]
  (locking schedule
    (let [now (moment/->moment (clock/now-ms clock))]
      (when (refresh-schedule/due? (swap! schedule refresh-schedule/set-back-to now) now)
        (if (try
              (let [stations-read? (station-catalogue/refresh-stations! station-catalogue)
                    networks-read? (partner-networks/refresh-networks! partner-networks)]
                (and stations-read? networks-read?))
              (catch Exception ex
                (log-str "Weather stations not refreshed: " (ex-message ex))
                false))
          (swap! schedule refresh-schedule/refreshed now)
          (swap! schedule refresh-schedule/fell-short now))))))

(defrecord OnTheClockWeatherStationRefresh [station-catalogue partner-networks clock ^clojure.lang.Atom schedule]
  job/IJob
  (run! [_]
    (refresh-if-due! station-catalogue partner-networks clock schedule)
    (advanceable/when-advanced! clock ::refresh
                                (fn [] (refresh-if-due! station-catalogue partner-networks clock schedule)))
    nil)
  (stop! [_]
    (advanceable/stop-watching! clock ::refresh)
    nil))

(defn WeatherStationRefresh
  [station-catalogue partner-networks clock period-ms retry-ms]
  (->OnTheClockWeatherStationRefresh station-catalogue partner-networks clock
                                     (atom (refresh-schedule/->refresh-schedule period-ms retry-ms))))
