(ns pyregence.test-support.weather-station-refresh-on-the-clock
  "The weather stations read again as the acceptance run's clock moves: at
   once, and whenever a scenario pushes the clock past the next refresh.
   The refresh runs inside the push, so a scenario's next step sees it.

   Not production code, for the reason `advanceable-clock` is not."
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
  "Refresh STATION-CATALOGUE, an IStationCatalogue, and PARTNER-NETWORKS, an
   IPartnerNetworks, if SCHEDULE, an atom of a refresh schedule
   (pyregence.datatypes.refresh-schedule), says one is due as CLOCK, a
   pyregence.clock/IClock, reckons now. A refresh that does not read
   everything, or throws, fell short, and the next is due sooner; one that
   throws is logged, and does not stop the next one. The acceptance run sets
   the clock back between scenarios, and the schedule counts from there."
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

(defrecord ^{:doc "Refreshes STATION-CATALOGUE, an IStationCatalogue, and PARTNER-NETWORKS, an IPartnerNetworks, as SCHEDULE, an atom of a refresh schedule, says, whenever CLOCK, an advanceable clock, is pushed forward."}
  OnTheClockWeatherStationRefresh [station-catalogue partner-networks clock ^clojure.lang.Atom schedule]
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
  "Called once, at startup, by `pyregence.test-support.acceptance-main`.
   STATION-CATALOGUE is an IStationCatalogue, PARTNER-NETWORKS an
   IPartnerNetworks, CLOCK the advanceable clock, and PERIOD-MS and
   RETRY-MS long counts of milliseconds, as a refresh schedule takes them."
  [station-catalogue partner-networks clock period-ms retry-ms]
  (->OnTheClockWeatherStationRefresh station-catalogue partner-networks clock
                                     (atom (refresh-schedule/->refresh-schedule period-ms retry-ms))))
