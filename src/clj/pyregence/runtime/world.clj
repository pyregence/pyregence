(ns pyregence.runtime.world
  "What a composition root built, for the functions triangulum calls by name.

   A service locator, held for the whole process rather than bound: triangulum
   calls PyreCast's handlers and workers on threads of its own and gives a root
   no way to hand them anything, so a binding made in a root never reaches them.
   Only those functions read it; everything below them is handed what it needs.")

(defrecord ^{:doc "What a composition root built: SOURCE-REGISTRY, an ISourceRegistry (pyregence.api.source-registry); STATION-CATALOGUE, an IStationCatalogue (pyregence.api.station-catalogue); PARTNER-NETWORKS, an IPartnerNetworks (pyregence.api.partner-networks); and WEATHER-STATION-REFRESH, an IJob (pyregence.api.job) that keeps the last two current."}
  World [source-registry station-catalogue partner-networks weather-station-refresh])

(defonce ^:private world
  ;; defonce so that reloading this namespace at a REPL does not drop the world
  ;; the running server was started with.
  (atom nil))

(defn set-world!
  "Make A-WORLD, a World, the one every caller gets. Called by a composition
   root, before anything serves a request."
  [a-world]
  (reset! world a-world))

(defn get-world
  "The world a root set."
  []
  (or @world
      (throw (ex-info (str "No world has been set. A composition root calls "
                           "pyregence.runtime.world/set-world! before anything "
                           "asks for a service; this process reached one without.")
                      {}))))

(defn source-registry
  "The sources PyreCast can reach."
  []
  (:source-registry (get-world)))

(defn station-catalogue
  "The weather stations PyreCast puts on its map."
  []
  (:station-catalogue (get-world)))

(defn partner-networks
  "Which of ECCC's partner networks publishes each partner station's files."
  []
  (:partner-networks (get-world)))

(defn weather-station-refresh
  "The job that keeps the station catalogue and partner networks current."
  []
  (:weather-station-refresh (get-world)))
