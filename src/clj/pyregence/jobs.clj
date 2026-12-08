(ns pyregence.jobs
  (:import java.io.File)
  (:require [clojure.java.io            :as io]
            [clojure.string             :as str]
            [pyregence.api.job          :as job]
            [pyregence.capabilities     :refer [set-all-capabilities!]]
            [pyregence.sentry           :as sentry]
            [pyregence.throttle         :refer [sweep!]]
            [pyregence.runtime.world    :as world]
            [triangulum.logging         :refer [log-str]]))

;; Set Capabilities

(defn start-set-all-capabilities-job! []
  (future
    (log-str "Calling pyregence.capabilities/set-all-capabilities!")
    (set-all-capabilities! nil)))

(defn stop-set-all-capabilities-job! [fut]
  (future-cancel fut))

;; Clean up service

(def ^:private expiration-time "1 hour in msecs" (* 1000 60 60))

(defn- expired? [last-mod-time]
  (let [current-time (System/currentTimeMillis)]
    (> (- current-time last-mod-time) expiration-time)))

(defn- delete-tmp []
  (log-str "Removing temp files")
  (let [tmp-dir (System/getProperty "java.io.tmpdir")
        dirs    (filter (fn [^File file]
                          (and (.isDirectory file)
                               (str/includes? (.getPath file) "pyregence-tmp")
                               (expired? (.lastModified file))))
                        (.listFiles (io/file tmp-dir)))]
    (doseq [dir  dirs
            file (reverse (file-seq dir))]
      (io/delete-file file)))
  (log-str "Temp files removed"))

(defn start-clean-up-service! []
  (log-str "Starting temp file removal service")
  (future
    (while true
      (Thread/sleep expiration-time)
      (try (delete-tmp)
           (catch Exception e
             (sentry/report-exception! e))))))

(defn stop-clean-up-service! [future-thread]
  (log-str "Stopping temp file removal service")
  (future-cancel future-thread))

;; Weather Stations

(defn start-get-weather-stations!
  "Start the job the composition root built to keep the world's station
   catalogue and partner networks current, and answer with it, for
   `stop-get-weather-stations!`."
  []
  (doto (world/weather-station-refresh)
    (job/run!)))

(defn stop-get-weather-stations!
  "Stop JOB, as `start-get-weather-stations!` answered with it."
  [job]
  (job/stop! job))

;; Throttle Sweep

(defn start-throttle-sweep! []
  (future
    (log-str "Starting throttle sweep: login and 2FA attempt counts clear every five minutes")
    (try
      (sweep!)
      (catch InterruptedException _)
      (catch Throwable t
        (sentry/report-exception! t)))))

(defn stop-throttle-sweep! [fut]
  (future-cancel fut))
