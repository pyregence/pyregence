(ns pyregence.test-support.stand-in-weather-services
  "Stand-ins for the places ECCC publishes what its stations report, arranged by
   the acceptance suite over nREPL.

   Not production code, for the reason `advanceable-clock` is not: test-support
   is on no artifact's classpath. `acceptance-main` registers these where a
   production root registers the live sources. Every station is current in both
   until a scenario arranges otherwise."
  (:require [clojure.java.io                     :as io]
            [pyregence.api.observation-normalizer :as observation-normalizer]
            [pyregence.api.source                :as source]
            [pyregence.api.source-registry       :as source-registry]
            [pyregence.clock                     :as clock]
            [pyregence.datatypes.agency          :as agency]
            [pyregence.datatypes.moment          :as moment]
            [pyregence.datatypes.observation     :as observation]
            [pyregence.datatypes.source-type     :as source-type]
            [pyregence.datatypes.station         :as station]
            [pyregence.datatypes.station-listing :as station-listing]
            [pyregence.runtime.world             :as world]))

(def station-listings
  "The stations the weather-station scenarios name, listed as ECCC and the
   National Weather Service list them. Called once, at startup, by
   `pyregence.test-support.acceptance-main`, to build the catalogue."
  [(station-listing/->station-listing (station/->station agency/environment-canada "8102848")
                                      "MECHANIC SETTLEMENT" -65.165 45.693611)
   (station-listing/->station-listing (station/->station agency/environment-canada "BC_WMB_1029")
                                      "FIVE MILE" -122.68889 50.91089)
   (station-listing/->station-listing (station/->station agency/environment-canada "8205090")
                                      "Shearwater" -63.50 44.64)
   (station-listing/->station-listing (station/->station agency/national-weather-service "KSAC")
                                      "Sacramento Executive Airport" -121.49 38.51)])

;; The acceptance suite names a provider by the word its scenarios use.
(def ^:private providers
  {agency/environment-canada       :eccc
   agency/national-weather-service :nws})

;; ... and a station by the word its scenarios use.
(def ^:private scenario-stations
  {"8102848"     :mechanic-settlement
   "BC_WMB_1029" :five-mile
   "8205090"     :shearwater
   "KSAC"        :sacramento-executive})

(defn- provider-of
  "The word scenarios use for the provider running STATION, a station
   (pyregence.datatypes.station): :eccc or :nws."
  [station]
  (providers (station/agency station)))

(defn- down?
  "Whether a scenario took down the provider running STATION, a station
   (pyregence.datatypes.station), as ARRANGEMENT says. ARRANGEMENT is the atom
   `shared-arrangement` makes."
  [^clojure.lang.Atom arrangement station]
  (= :down (get @arrangement (provider-of station))))

(defn- arranged-for
  "What a scenario arranged, in ARRANGEMENT, for STATION's realtime
   observation, if anything. STATION is a station
   (pyregence.datatypes.station). ARRANGEMENT is the atom `shared-arrangement`
   makes."
  [^clojure.lang.Atom arrangement station]
  (get @arrangement [(provider-of station) (scenario-stations (station/id station))]))

(def ^:private captured-replies
  "What each agency's realtime service answered for one of its stations on
   2026-11-30, as it answered."
  {agency/environment-canada       "pyregence/test_support/captured/swob_realtime_8102848.json"
   agency/national-weather-service "pyregence/test_support/captured/nws_latest_observation_KSAC.json"})

(defn captured-readings
  "Called once, at startup, by `pyregence.test-support.acceptance-main`: the
   readings of each agency's captured reply, read by OBSERVATION-NORMALIZER, an
   IObservationNormalizer, as a live source would read them. Answers with a map
   from each agency (pyregence.datatypes.agency) to its readings, each a
   quantity (pyregence.datatypes.quantity) under the reading it is, such as
   :air-temperature."
  [observation-normalizer]
  (update-vals captured-replies
               (fn [captured-reply]
                 (->> (slurp (io/resource captured-reply))
                      (observation-normalizer/normalize observation-normalizer)
                      observation/readings))))

(defn- observation-at
  "The readings captured from STATION's agency, as observed at AT-MS, a long
   count of milliseconds since the epoch. STATION is a station
   (pyregence.datatypes.station); CAPTURED maps each agency
   (pyregence.datatypes.agency) to its captured readings, as
   `captured-readings` answers."
  [^clojure.lang.IPersistentMap captured station ^long at-ms]
  (observation/->observation (moment/iso-8601 (moment/->moment at-ms))
                             (get captured (station/agency station))))

(defn- realtime-observation
  "What the realtime service reports for STATION: nothing while its provider is
   down or a scenario says it has none, the observation it stopped at if a
   scenario says it stopped updating, and otherwise one observed now. STATION
   is a station (pyregence.datatypes.station). ARRANGEMENT is the atom
   `shared-arrangement` makes. CAPTURED is what `captured-readings` answers."
  [^clojure.lang.Atom arrangement ^clojure.lang.IPersistentMap captured station]
  (let [arranged (arranged-for arrangement station)]
    (cond
      (down? arrangement station)       observation/unavailable
      (= :no-observation arranged)      observation/unavailable
      (and (vector? arranged)
           (= :stopped-updating
              (first arranged)))        (observation-at captured station (second arranged))
      :else                             (observation-at captured station (clock/now)))))

(defn- station-file-observation
  "What the station file reports for STATION, a station
   (pyregence.datatypes.station): nothing while its provider is down, and
   otherwise one observed now. ARRANGEMENT is the atom `shared-arrangement`
   makes. CAPTURED is what `captured-readings` answers."
  [^clojure.lang.Atom arrangement ^clojure.lang.IPersistentMap captured station]
  (if (down? arrangement station)
    observation/unavailable
    (observation-at captured station (clock/now))))

;; ARRANGEMENT is what scenarios arranged, shared by both stand-ins and keyed
;; by [provider station]: :no-observation, or [:stopped-updating at-ms]; and by
;; provider alone: :down. CAPTURED is each agency's captured readings.
(defrecord StandInRealtimeSource [^clojure.lang.Atom arrangement ^clojure.lang.IPersistentMap captured]
  source/ISource
  (retrieve! [_ station]
    (realtime-observation arrangement captured station)))

(defrecord StandInStationFileSource [^clojure.lang.Atom arrangement ^clojure.lang.IPersistentMap captured]
  source/ISource
  (retrieve! [_ station]
    (station-file-observation arrangement captured station)))

(defn shared-arrangement
  "Called once, at startup, by `pyregence.test-support.acceptance-main`, and
   handed to both stand-ins: an atom of what scenarios arranged, empty while
   every station is current. Keyed by [provider station], such as
   [:eccc :mechanic-settlement], it holds :no-observation or
   [:stopped-updating at-ms], at-ms a long count of milliseconds since the
   epoch; keyed by a provider alone, such as :nws, it holds :down."
  []
  (atom {}))

(defn realtime-source
  "Called once, at startup, by `pyregence.test-support.acceptance-main`.
   ARRANGEMENT is the atom `shared-arrangement` makes. CAPTURED is what
   `captured-readings` answers."
  [^clojure.lang.Atom arrangement ^clojure.lang.IPersistentMap captured]
  (->StandInRealtimeSource arrangement captured))

(defn station-file-source
  "Called once, at startup, by `pyregence.test-support.acceptance-main`.
   ARRANGEMENT is the atom `shared-arrangement` makes. CAPTURED is what
   `captured-readings` answers."
  [^clojure.lang.Atom arrangement ^clojure.lang.IPersistentMap captured]
  (->StandInStationFileSource arrangement captured))

(defn- installed
  "The realtime stand-in the running system's registry holds -- nil rather than
   a throw when no root set a world, or the source is a live one. `installed?`
   is asked precisely in order to find out."
  []
  (try
    (let [source (source-registry/get-source (world/source-registry) source-type/swob-realtime)]
      (when (instance? StandInRealtimeSource source) source))
    (catch clojure.lang.ExceptionInfo _ nil)))

(defn installed?
  "Whether this process was launched with stand-in weather services. The
   acceptance runner asks before it trusts a scenario; the alternative is a run
   that reaches ECCC and passes or fails on what it serves that day."
  []
  (some? (installed)))

(defn- arrange! [f & args]
  (if-let [source (installed)]
    (apply swap! (:arrangement source) f args)
    (throw (ex-info "This process was not launched with stand-in weather services" {}))))

(defn has-no-realtime-observation-for!
  "PROVIDER's realtime service answers with no observation for STATION.
   PROVIDER is the keyword the scenarios name it by: :eccc for ECCC, :nws for
   the National Weather Service. STATION is the keyword the scenarios name it
   by: :mechanic-settlement (ECCC's \"8102848\"), :five-mile (\"BC_WMB_1029\"),
   :shearwater (\"8205090\") or :sacramento-executive (the NWS's \"KSAC\")."
  [^clojure.lang.Keyword provider ^clojure.lang.Keyword station]
  (arrange! assoc [provider station] :no-observation)
  nil)

(defn stopped-updating-the-realtime-observation-for!
  "PROVIDER's realtime service keeps answering for STATION with the observation
   made at AT-MS, epoch ms. PROVIDER is the keyword the scenarios name it by:
   :eccc for ECCC, :nws for the National Weather Service. STATION is the
   keyword the scenarios name it by: :mechanic-settlement (ECCC's \"8102848\"),
   :five-mile (\"BC_WMB_1029\"), :shearwater (\"8205090\") or
   :sacramento-executive (the NWS's \"KSAC\")."
  [^clojure.lang.Keyword provider ^clojure.lang.Keyword station ^long at-ms]
  (arrange! assoc [provider station] [:stopped-updating at-ms])
  nil)

(defn is-down!
  "Every service PROVIDER publishes through fails, for every station. PROVIDER
   is the keyword the scenarios name it by: :eccc for ECCC, :nws for the
   National Weather Service."
  [^clojure.lang.Keyword provider]
  (arrange! assoc provider :down)
  nil)

(defn reset-weather-service!
  "Every station current again."
  []
  (arrange! empty)
  nil)