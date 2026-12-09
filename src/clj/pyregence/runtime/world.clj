(ns pyregence.runtime.world
  "A process-wide service locator: triangulum calls handlers on threads of its
   own, so a binding made in a root would never reach them.")

(defrecord World [source-registry station-catalogue partner-networks weather-station-refresh])

(defonce ^:private world
  ;; defonce so that reloading this namespace at a REPL does not drop the world
  ;; the running server was started with.
  (atom nil))

(defn set-world!
  [a-world]
  (reset! world a-world))

(defn get-world
  []
  (or @world
      (throw (ex-info (str "No world has been set. A composition root calls "
                           "pyregence.runtime.world/set-world! before anything "
                           "asks for a service; this process reached one without.")
                      {}))))

(defn source-registry
  []
  (:source-registry (get-world)))

(defn station-catalogue
  []
  (:station-catalogue (get-world)))

(defn partner-networks
  []
  (:partner-networks (get-world)))

(defn weather-station-refresh
  []
  (:weather-station-refresh (get-world)))
