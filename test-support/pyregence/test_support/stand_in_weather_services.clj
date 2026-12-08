(ns pyregence.test-support.stand-in-weather-services
  "A stand-in for the places ECCC and the National Weather Service publish what
   their stations report, served over HTTP and arranged by the acceptance suite
   over nREPL.

   Not production code, for the reason `advanceable-clock` is not: test-support
   is on no artifact's classpath. `acceptance-main` points the live sources at
   it. Every station is current until a scenario arranges otherwise."
  (:require [clojure.data.json                   :as json]
            [clojure.java.io                     :as io]
            [clojure.string                      :as str]
            [pyregence.clock                     :as clock]
            [pyregence.datatypes.moment          :as moment])
  (:import [com.sun.net.httpserver HttpExchange HttpHandler HttpServer]
           [java.net InetSocketAddress URLDecoder]
           [java.util.concurrent Executors]))

(def ^:private scenario-listings
  "The stations the weather-station scenarios name, as ECCC and the National
   Weather Service list them: FIVE MILE is a partner station."
  [{:agency :eccc :id "8102848" :name "MECHANIC SETTLEMENT" :longitude -65.165 :latitude 45.693611}
   {:agency :eccc :id "BC_WMB_1029" :name "FIVE MILE" :longitude -122.68889 :latitude 50.91089 :partner? true}
   {:agency :eccc :id "8205090" :name "Shearwater" :longitude -63.50 :latitude 44.64}
   {:agency :nws :id "KSAC" :name "Sacramento Executive Airport" :longitude -121.49 :latitude 38.51}])

;; The acceptance suite names a station by the word its scenarios use.
(def ^:private scenario-stations
  {"8102848"     :mechanic-settlement
   "BC_WMB_1029" :five-mile
   "8205090"     :shearwater
   "KSAC"        :sacramento-executive})

(defn- not-answering?
  "Whether `arranged`, what a scenario arranged for a provider, says it takes
   each request and never answers: [:not-answering released], RELEASED a
   promise `reset-weather-service!` delivers."
  [arranged]
  (and (vector? arranged) (= :not-answering (first arranged))))

(defn- wait-for-release!
  "Blocks until `reset-weather-service!` releases `arranged`, a provider's
   [:not-answering released]."
  [arranged]
  (deref (second arranged)))

(defn- arranged-for
  "What a scenario arranged, in `arrangement`, for `station`'s realtime
   observation, if anything. `station` is {:agency :eccc :id \"8102848\"}.
   `arrangement` is the atom `shared-arrangement` makes."
  [^clojure.lang.Atom arrangement station]
  (get @arrangement [(:agency station) (scenario-stations (:id station))]))

(def ^:private captured-replies
  "What each agency's realtime service answered for one of its stations on
   2026-11-30, as it answered."
  {:eccc "pyregence/test_support/captured/swob_realtime_8102848.json"
   :nws  "pyregence/test_support/captured/nws_latest_observation_KSAC.json"})

(defn shared-arrangement
  "Called once, at startup, by `pyregence.test-support.acceptance-main`, and
   handed to both stand-ins: an atom of what scenarios arranged, empty while
   every station is current. Keyed by [provider station], such as
   [:eccc :mechanic-settlement], it holds :no-observation or
   [:stopped-updating at-ms], at-ms a long count of milliseconds since the
   epoch; keyed by a provider alone, such as :nws, it holds :down or
   [:not-answering released], RELEASED a promise; keyed by
   [:unlisted network], such as [:unlisted :bc-wildfire-service], it holds
   true."
  []
  (atom {}))

;;; Over the wire, for the live sources

(def ^:private captured-eccc
  "What ECCC's API and Datamart answered on 2026-12-04, as they answered: the
   swob-stations and swob-partner-stations replies by msc_id, the
   swob-stations reply for a station that is not a core one, each station
   file by the name it is filed under, and the partner-network listings."
  {:core-station    {"8102848" "pyregence/test_support/captured/swob_stations_8102848.json"
                     "8205090" "pyregence/test_support/captured/swob_stations_8205090.json"}
   :partner-station {"BC_WMB_1029" "pyregence/test_support/captured/swob_partner_stations_BC_WMB_1029.json"}
   :no-station      "pyregence/test_support/captured/swob_stations_BC_WMB_1029.json"
   :core-file       {"CAMS-AUTO" "pyregence/test_support/captured/swob_ml_CAMS-AUTO.xml"
                     "CYAW-MAN"  "pyregence/test_support/captured/swob_ml_CYAW-MAN.xml"}
   :partner-file    {"bc-wmb-1029-AUTO" "pyregence/test_support/captured/swob_ml_bc-wmb-1029.xml"}
   :partners        "pyregence/test_support/captured/datamart_partners_listing.html"
   :network         {"bc-forestry" "pyregence/test_support/captured/datamart_bc-forestry_listing.html"}})

;; The observation time each capture names, as it names it, swapped for the
;; time the stand-in serves it at.
(def ^:private captured-realtime-at "2026-11-30T21:00:00.000Z")
(def ^:private captured-station-file-at "2026-12-04T21:00:00.000Z")

;; ... and a partner network by the word its scenarios use.
(def ^:private scenario-networks
  {"bc-forestry" :bc-wildfire-service})

(defn- observed-at
  "`text`, a capture that names its observation time as `was`, naming `at`, a
   moment (pyregence.datatypes.moment), instead."
  [^String text ^String was at]
  (str/replace text was (moment/iso-8601 at)))

(defn- hour-of
  "The hour a partner file's name starts with, as the Datamart writes it in
   UTC, e.g. \"2026-12-04-2100\" for 2026-12-04T21:00Z, as a moment
   (pyregence.datatypes.moment)."
  [^String stamp]
  (let [[_ date hours minutes] (re-matches #"(\d{4}-\d{2}-\d{2})-(\d{2})(\d{2})" stamp)]
    (moment/from-iso-8601 (str date "T" hours ":" minutes ":00Z"))))

(defn- served [^String body] {:status 200 :body body})
(def ^:private not-served {:status 404})
(def ^:private failing {:status 503})

(defn- captured-or-not-served
  "What `captured-path`, a capture's resource path or nil, holds, or not served
   when there is none."
  [captured-path]
  (if captured-path
    (served (slurp (io/resource captured-path)))
    not-served))

(defn- station-list-reply
  "The scenarios' stations `wanted` keeps, as one page of a GeoJSON station
   list, each named under `name-key` in its properties, with `properties` added."
  [wanted id-key name-key properties]
  (served (json/write-str
           {"features" (for [{:keys [id name longitude latitude] :as listing} scenario-listings
                             :when (wanted listing)]
                         {"geometry"   {"type" "Point" "coordinates" [longitude latitude]}
                          "properties" (merge {id-key id name-key name} properties)})})))

(defn- realtime-reply
  "What swob-realtime answers for `msc-id`: no feature when a scenario says the
   station has no realtime observation, the observation it stopped at when it
   stopped updating, and otherwise one observed now, as `clock`, a
   pyregence.clock/IClock, reckons it."
  [^clojure.lang.Atom arrangement clock ^String msc-id]
  (let [station  {:agency :eccc :id msc-id}
        arranged (arranged-for arrangement station)
        captured (slurp (io/resource (get captured-replies :eccc)))]
    (cond
      (= :no-observation arranged)        (served (json/write-str {"type" "FeatureCollection" "features" []}))
      (and (vector? arranged)
           (= :stopped-updating
              (first arranged)))          (served (observed-at captured captured-realtime-at (moment/->moment (second arranged))))
      :else                               (served (observed-at captured captured-realtime-at (moment/->moment (clock/now-ms clock)))))))

(def ^:private captured-nws-at "2026-11-30T20:34:00+00:00")

(defn- nws-reply
  "What the NWS answers for `station-id`'s latest observation: not served when a
   scenario says the station has none, the observation it stopped at when it
   stopped updating, and otherwise one observed now, as `clock`, a
   pyregence.clock/IClock, reckons it."
  [^clojure.lang.Atom arrangement clock ^String station-id]
  (let [arranged (arranged-for arrangement {:agency :nws :id station-id})
        captured (slurp (io/resource (get captured-replies :nws)))]
    (cond
      (= :no-observation arranged)        not-served
      (and (vector? arranged)
           (= :stopped-updating
              (first arranged)))          (served (observed-at captured captured-nws-at (moment/->moment (second arranged))))
      :else                               (served (observed-at captured captured-nws-at (moment/->moment (clock/now-ms clock)))))))

(defn- network-listing-reply
  "The Datamart's listing of the stations `network` filed today, or failing
   when a scenario says it cannot be listed."
  [^clojure.lang.Atom arrangement ^String network]
  (if (get @arrangement [:unlisted (scenario-networks network)])
    failing
    (captured-or-not-served (get-in captured-eccc [:network network]))))

(defn- station-file-reply
  "The station file `captured-path` holds, observed at `at`, a moment
   (pyregence.datatypes.moment)."
  [captured-path at]
  (if captured-path
    (served (observed-at (slurp (io/resource captured-path)) captured-station-file-at at))
    not-served))

(def ^:private realtime-items
  "ECCC's swob-realtime collection, as the swob-realtime source asks it for
   one station's latest observation: /collections/swob-realtime/items, the
   station named by the msc_id-value query parameter."
  #"/collections/swob-realtime/items")

(def ^:private nws-latest-observation
  "The NWS's latest observation of one station, e.g.
   /stations/KSAC/observations/latest. Captures the station, KSAC."
  #"/stations/([^/]+)/observations/latest")

(def ^:private nws-stations
  "The NWS's station list, /stations."
  #"/stations")

(def ^:private core-station-items
  "ECCC's swob-stations collection, /collections/swob-stations/items: one
   station when the SWOB-ML source names it by the msc_id query parameter,
   and every core station when the catalogue lists them."
  #"/collections/swob-stations/items")

(def ^:private partner-station-items
  "ECCC's swob-partner-stations collection,
   /collections/swob-partner-stations/items: one station when the SWOB-ML
   source names it by the msc_id query parameter, and every partner station
   when the catalogue lists them."
  #"/collections/swob-partner-stations/items")

(def ^:private core-station-file
  "A core station's latest SWOB-ML file, e.g.
   /today/observations/swob-ml/latest/CAMS-AUTO-swob.xml. Captures the
   station's file stem, CAMS-AUTO: its IATA id and AUTO or MAN."
  #"/today/observations/swob-ml/latest/(.+)-swob\.xml")

(def ^:private partners-listing
  "The Datamart's listing of the day's partner networks, e.g.
   /20261204/WXO-DD/observations/swob-ml/partners/."
  #"/\d{8}/WXO-DD/observations/swob-ml/partners/")

(def ^:private network-listing
  "One partner network's listing of the stations it filed that day, e.g.
   /20261204/WXO-DD/observations/swob-ml/partners/bc-forestry/20261204/.
   Captures the network, bc-forestry."
  #"/\d{8}/WXO-DD/observations/swob-ml/partners/([^/]+)/\d{8}/")

(def ^:private partner-station-file
  "A partner station's SWOB-ML file for one hour, e.g.
   /20261204/WXO-DD/observations/swob-ml/partners/bc-forestry/20261204/1029/2026-12-04-2100-bc-wmb-1029-AUTO-swob.xml.
   Captures the hour, 2026-12-04-2100, and the station's file stem,
   bc-wmb-1029-AUTO."
  #"/\d{8}/WXO-DD/observations/swob-ml/partners/[^/]+/\d{8}/[^/]+/(\d{4}-\d{2}-\d{2}-\d{4})-(.+)-swob\.xml")

(defn- route
  "What ECCC's API or Datamart answers for `path` with `query`, a map of query
   parameter names to values, as arranged in `arrangement` and as `clock`, a
   pyregence.clock/IClock, reckons the time. Each pattern must match the
   whole of `path`; a path none matches is not served, which the sources take
   as the weather service being unavailable."
  [^clojure.lang.Atom arrangement clock ^String path ^clojure.lang.IPersistentMap query]
  (condp re-matches path
    nws-latest-observation
    :>> (fn [[_ station-id]] (nws-reply arrangement clock station-id))

    realtime-items
    :>> (fn [_] (realtime-reply arrangement clock (get query "msc_id-value")))

    nws-stations
    :>> (fn [_] (station-list-reply #(= :nws (:agency %)) "stationIdentifier" "name" {"provider" "ASOS"}))

    core-station-items
    :>> (fn [_] (if-let [msc-id (get query "msc_id")]
                  (captured-or-not-served (get-in captured-eccc [:core-station msc-id] (:no-station captured-eccc)))
                  (station-list-reply #(and (= :eccc (:agency %)) (not (:partner? %))) "msc_id" "name" {})))

    partner-station-items
    :>> (fn [_] (if-let [msc-id (get query "msc_id")]
                  (captured-or-not-served (get-in captured-eccc [:partner-station msc-id] (:no-station captured-eccc)))
                  (station-list-reply #(and (= :eccc (:agency %)) (:partner? %)) "msc_id" "name_en" {})))

    core-station-file
    :>> (fn [[_ stem]] (station-file-reply (get-in captured-eccc [:core-file stem])
                                           (-> (clock/now-ms clock) moment/->moment moment/start-of-hour)))

    partners-listing
    :>> (fn [_] (captured-or-not-served (:partners captured-eccc)))

    network-listing
    :>> (fn [[_ network]] (network-listing-reply arrangement network))

    partner-station-file
    :>> (fn [[_ stamp stem]] (station-file-reply (get-in captured-eccc [:partner-file stem])
                                                 (hour-of stamp)))

    not-served))

(defn- reply
  "What the agency serving `path` answers for it with `query`: failing while a
   scenario has taken it down, nothing until released while it stops
   answering, and otherwise as `route` says."
  [^clojure.lang.Atom arrangement clock ^String path ^clojure.lang.IPersistentMap query]
  (let [for-provider (get @arrangement (if (str/starts-with? path "/stations/") :nws :eccc))]
    (cond
      (= :down for-provider)        failing
      (not-answering? for-provider) (do (wait-for-release! for-provider)
                                        failing)
      :else                         (route arrangement clock path query))))

(defn- query-of
  "`exchange`'s query parameters, a map of names to values."
  [^HttpExchange exchange]
  (->> (str/split (or (.getRawQuery (.getRequestURI exchange)) "") #"&")
       (keep (fn [pair]
               (let [[k v] (str/split pair #"=" 2)]
                 (when v
                   [(URLDecoder/decode ^String k "UTF-8") (URLDecoder/decode ^String v "UTF-8")]))))
       (into {})))

(defn- answer!
  "Sends REPLY, a map of :status and, when served, :body, down `exchange`."
  [^HttpExchange exchange {:keys [status ^String body]}]
  (if body
    (let [body-bytes (.getBytes body "UTF-8")]
      (.sendResponseHeaders exchange (int status) (alength body-bytes))
      (with-open [out (.getResponseBody exchange)]
        (.write out body-bytes)))
    (do (.sendResponseHeaders exchange (int status) -1)
        (.close exchange))))

(defonce ^:private served-arrangement
  (atom nil))

(defn serve!
  "Called once, at startup, by `pyregence.test-support.acceptance-main`:
   serves ECCC's API and Datamart, and the NWS's latest observations, from what
   they answered, as `arrangement` says and `clock`, a pyregence.clock/IClock, reckons the time, on
   a local port, and answers with the base URI all three are
   reached at, e.g. \"http://127.0.0.1:41234\". Each request is answered on a
   thread of its own, so one that is never answered holds up no other."
  [^clojure.lang.Atom arrangement clock]
  (let [server (doto (HttpServer/create (InetSocketAddress. "127.0.0.1" 0) 0)
                 (.createContext "/" (reify
                                       HttpHandler
                                       (handle [_ exchange]
                                         (answer! exchange
                                                  (try
                                                    (reply arrangement
                                                           clock
                                                           (.getPath (.getRequestURI exchange))
                                                           (query-of exchange))
                                                    (catch Exception _
                                                      {:status 500}))))))
                 (.setExecutor (Executors/newCachedThreadPool))
                 (.start))]
    (reset! served-arrangement arrangement)
    (str "http://127.0.0.1:" (.getPort (.getAddress server)))))

(defn installed?
  "Whether this process was launched with stand-in weather services. The
   acceptance runner asks before it trusts a scenario; the alternative is a run
   that reaches ECCC and passes or fails on what it serves that day."
  []
  (some? @served-arrangement))

(defn- arrange! [f & args]
  (if-let [arrangement @served-arrangement]
    (apply swap! arrangement f args)
    (throw (ex-info "This process was not launched with stand-in weather services" {}))))

(defn has-no-realtime-observation-for!
  "`provider`'s realtime service answers with no observation for `station`.
   `provider` is the keyword the scenarios name it by: :eccc for ECCC, :nws for
   the National Weather Service. `station` is the keyword the scenarios name it
   by: :mechanic-settlement (ECCC's \"8102848\"), :five-mile (\"BC_WMB_1029\"),
   :shearwater (\"8205090\") or :sacramento-executive (the NWS's \"KSAC\")."
  [^clojure.lang.Keyword provider ^clojure.lang.Keyword station]
  (arrange! assoc [provider station] :no-observation)
  nil)

(defn stopped-updating-the-realtime-observation-for!
  "`provider`'s realtime service keeps answering for `station` with the observation
   made at `at-ms`, epoch ms. `provider` is the keyword the scenarios name it by:
   :eccc for ECCC, :nws for the National Weather Service. `station` is the
   keyword the scenarios name it by: :mechanic-settlement (ECCC's \"8102848\"),
   :five-mile (\"BC_WMB_1029\"), :shearwater (\"8205090\") or
   :sacramento-executive (the NWS's \"KSAC\")."
  [^clojure.lang.Keyword provider ^clojure.lang.Keyword station ^long at-ms]
  (arrange! assoc [provider station] [:stopped-updating at-ms])
  nil)

(defn is-down!
  "Every service `provider` publishes through fails, for every station. `provider`
   is the keyword the scenarios name it by: :eccc for ECCC, :nws for the
   National Weather Service."
  [^clojure.lang.Keyword provider]
  (arrange! assoc provider :down)
  nil)

(defn stops-answering!
  "Every service `provider` publishes through takes each request and never
   answers it, for every station, until `reset-weather-service!`. `provider` is
   the keyword the scenarios name it by: :eccc for ECCC, :nws for the National
   Weather Service."
  [^clojure.lang.Keyword provider]
  (arrange! assoc provider [:not-answering (promise)])
  nil)

(defn cannot-list-the-stations-of!
  "The Datamart's listing of the stations `network` filed today fails. `network`
   is the keyword the scenarios name it by: :bc-wildfire-service (the
   Datamart's \"bc-forestry\")."
  [^clojure.lang.Keyword network]
  (arrange! assoc [:unlisted network] true)
  nil)

(defn reset-weather-service!
  "Every station current again, and every request a stopped service is
   holding answered."
  []
  (doseq [arranged (vals (arrange! identity))]
    (when (not-answering? arranged)
      (deliver (second arranged) true)))
  (arrange! empty)
  nil)