(ns pyregence.runtime.world
  "What a composition root built, for the functions triangulum calls by name.

   A service locator, held for the whole process rather than bound: triangulum
   calls PyreCast's handlers and workers on threads of its own and gives a root
   no way to hand them anything, so a binding made in a root never reaches them.
   Only those functions read it; everything below them is handed what it needs.")

(defrecord ^{:doc "What a composition root built: WEATHER-SERVICES, where each agency publishes, as `pyregence.weather-stations.sources` reads it; STATION-CATALOGUE, an atom `pyregence.weather-stations.catalogue` reads; and PARTNER-NETWORKS, an atom `pyregence.weather-stations.partner-networks` reads."}
 World [weather-services station-catalogue partner-networks])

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

(defn weather-services
  "Where each agency publishes."
  []
  (:weather-services (get-world)))

(defn station-catalogue
  "The weather stations PyreCast puts on its map."
  []
  (:station-catalogue (get-world)))

(defn partner-networks
  "Which of ECCC's partner networks publishes each partner station's files."
  []
  (:partner-networks (get-world)))
