(ns pyregence.test-support.stand-in-weather-services
  "Stand-ins for the places ECCC publishes what its stations report, arranged by
   the acceptance suite over nREPL.

   Not production code, for the reason `advanceable-clock` is not: test-support
   is on no artifact's classpath. `acceptance-main` registers these where a
   production root registers the live sources. Every station is current in both
   until a scenario arranges otherwise."
  (:require [clojure.data.json                   :as json]
            [clojure.java.io                     :as io]
            [clojure.string                      :as str]
            [pyregence.api.observation-normalizer :as observation-normalizer]
            [pyregence.api.source                :as source]
            [pyregence.api.source-registry       :as source-registry]
            [pyregence.clock                     :as clock]
            [pyregence.datatypes.agency          :as agency]
            [pyregence.datatypes.moment          :as moment]
            [pyregence.datatypes.observation     :as observation]
            [pyregence.datatypes.source-type     :as source-type]
            [pyregence.datatypes.station         :as station]
            [pyregence.runtime.world             :as world])
  (:import [com.sun.net.httpserver HttpExchange HttpHandler HttpServer]
           [java.net InetSocketAddress URLDecoder]
           [java.util.concurrent Executors]))

(def ^:private listed-stations
  "The stations the weather-station scenarios name, as each agency lists them:
   ECCC's core stations in swob-stations, its partner stations in
   swob-partner-stations, and the National Weather Service's in /stations.
   :later are listed only once a scenario says their agency starts listing
   them."
  {:eccc-core    [{"msc_id" "8102848" "name" "MECHANIC SETTLEMENT" :at [-65.165 45.693611]}
                  {"msc_id" "8205090" "name" "Shearwater" :at [-63.50 44.64]}]
   :eccc-partner [{"msc_id" "BC_WMB_1029" "name_en" "FIVE MILE" :at [-122.68889 50.91089]}]
   :nws          [{"stationIdentifier" "KSAC" "name" "Sacramento Executive Airport" "provider" "ASOS" :at [-121.49 38.51]}]
   :later        {:sable-island      [:eccc-core {"msc_id" "8204700" "name" "SABLE ISLAND" :at [-59.96 43.93]}]
                  :sacramento-mather [:nws {"stationIdentifier" "KMHR"
                                            "name"              "Sacramento Mather Airport"
                                            "provider"          "ASOS"
                                            :at                 [-121.2978 38.5545]}]}})

;; The acceptance suite names a provider by the word its scenarios use.
(def ^:private providers
  {agency/environment-canada       :eccc
   agency/national-weather-service :nws})

;; ... and a station by the word its scenarios use.
(def ^:private scenario-stations
  {"8102848"     :mechanic-settlement
   "BC_WMB_1029" :five-mile
   "8205090"     :shearwater
   "KSAC"        :sacramento-executive
   "KMHR"        :sacramento-mather
   "8204700"     :sable-island})

(defn- provider-of
  "The word scenarios use for the provider running STATION, a station
   (pyregence.datatypes.station): :eccc or :nws."
  [station]
  (providers (station/agency station)))

(defn- down?
  "Whether a scenario took down the provider running STATION, a station
   (pyregence.datatypes.station), as ARRANGED says. ARRANGED is what the
   atom `shared-arrangement` makes holds, read once by the caller."
  [^clojure.lang.IPersistentMap arranged station]
  (= :down (get arranged (provider-of station))))

(defn- not-answering?
  "Whether ARRANGED, what a scenario arranged for a provider, says it takes
   each request and never answers: [:not-answering released], RELEASED a
   promise `reset-weather-service!` delivers."
  [arranged]
  (and (vector? arranged) (= :not-answering (first arranged))))

(defn- wait-for-release!
  "Blocks until `reset-weather-service!` releases ARRANGED, a provider's
   [:not-answering released]."
  [arranged]
  (deref (second arranged)))

(defn- arranged-for
  "What a scenario arranged, in ARRANGED, for STATION's realtime
   observation, if anything. STATION is a station
   (pyregence.datatypes.station). ARRANGED is what the atom
   `shared-arrangement` makes holds, read once by the caller."
  [^clojure.lang.IPersistentMap arranged station]
  (get arranged [(provider-of station) (scenario-stations (station/id station))]))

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
   is a station (pyregence.datatypes.station). ARRANGED is what the atom
   `shared-arrangement` makes holds, read once by the caller. CAPTURED is what `captured-readings` answers.
   CLOCK, a pyregence.clock/IClock, says when now is."
  [^clojure.lang.IPersistentMap arranged ^clojure.lang.IPersistentMap captured clock station]
  (let [for-station  (arranged-for arranged station)
        for-provider (get arranged (provider-of station))]
    (cond
      (not-answering? for-provider)     (do (wait-for-release! for-provider)
                                            observation/unavailable)
      (down? arranged station)          observation/unavailable
      (= :no-observation for-station)   observation/unavailable
      (and (vector? for-station)
           (= :stopped-updating
              (first for-station)))     (observation-at captured station (second for-station))
      :else                             (observation-at captured station (clock/now-ms clock)))))

;; ARRANGEMENT is what scenarios arranged, shared by this stand-in and the
;; stand-in ECCC, as `shared-arrangement` describes, read once for each
;; observation asked for. CAPTURED is each agency's captured readings. CLOCK,
;; a pyregence.clock/IClock, says when now is.
(defrecord StandInRealtimeSource [^clojure.lang.Atom arrangement ^clojure.lang.IPersistentMap captured clock]
  source/ISource
  (retrieve! [_ station]
    (realtime-observation @arrangement captured clock station)))

(defn shared-arrangement
  "Called once, at startup, by `pyregence.test-support.acceptance-main`, and
   handed to both stand-ins: an atom of what scenarios arranged, empty while
   every station is current. Keyed by [provider station], such as
   [:eccc :mechanic-settlement], it holds :no-observation or
   [:stopped-updating at-ms], at-ms a long count of milliseconds since the
   epoch; keyed by a provider alone, such as :nws, it holds :down or
   [:not-answering released], RELEASED a promise; keyed by
   [:unlisted network] or [:not-filed-today network], such as
   [:unlisted :bc-wildfire-service], or [:station-not-filed-today station],
   such as [:station-not-filed-today :five-mile], or
   [:listed station], such as [:listed :sacramento-mather], or
   [:garbled provider] or [:no-stations provider], such as [:garbled :nws],
   it holds true."
  []
  (atom {}))

(defn realtime-source
  "Called once, at startup, by `pyregence.test-support.acceptance-main`.
   ARRANGEMENT is the atom `shared-arrangement` makes. CAPTURED is what
   `captured-readings` answers. CLOCK is a pyregence.clock/IClock."
  [^clojure.lang.Atom arrangement ^clojure.lang.IPersistentMap captured clock]
  (->StandInRealtimeSource arrangement captured clock))

;;; ECCC over the wire, for the live sources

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
  "TEXT, a capture that names its observation time as WAS, naming AT, a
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
  "What CAPTURED-PATH, a capture's resource path or nil, holds, or not served
   when there is none."
  [captured-path]
  (if captured-path
    (served (slurp (io/resource captured-path)))
    not-served))

(defn- realtime-reply
  "What swob-realtime answers for MSC-ID: no feature when a scenario says the
   station has no realtime observation, the observation it stopped at when it
   stopped updating, and otherwise one observed now, as CLOCK, a
   pyregence.clock/IClock, reckons it."
  [^clojure.lang.IPersistentMap arranged clock ^String msc-id]
  (let [station  (station/->station agency/environment-canada msc-id)
        for-station (arranged-for arranged station)
        captured (slurp (io/resource (get captured-replies agency/environment-canada)))]
    (cond
      (= :no-observation for-station)     (served (json/write-str {"type" "FeatureCollection" "features" []}))
      (and (vector? for-station)
           (= :stopped-updating
              (first for-station)))       (served (observed-at captured captured-realtime-at (moment/->moment (second for-station))))
      :else                               (served (observed-at captured captured-realtime-at (moment/->moment (clock/now-ms clock)))))))

(defn- partners-listing-reply
  "The Datamart's listing of the partner networks that filed today, without
   any a scenario says has not filed today."
  [^clojure.lang.IPersistentMap arranged]
  (let [not-filed (->> scenario-networks
                       (keep (fn [[network word]] (when (get arranged [:not-filed-today word]) network)))
                       (into #{}))]
    (served (->> (str/split-lines (slurp (io/resource (:partners captured-eccc))))
                 (remove (fn [line] (some (fn [network] (str/includes? line (str "href=\"" network "/\""))) not-filed)))
                 (str/join "\n")))))

(def ^:private station-directories
  "The Datamart's directory for each station a scenario names, under its
   partner network's day directory."
  {:five-mile "1029"})

(defn- network-listing-reply
  "The Datamart's listing of the stations NETWORK filed today, without any a
   scenario says has not filed today, or failing when a scenario says it
   cannot be listed."
  [^clojure.lang.IPersistentMap arranged ^String network]
  (let [not-filed (->> station-directories
                       (keep (fn [[word directory]] (when (get arranged [:station-not-filed-today word]) directory)))
                       (into #{}))
        captured  (get-in captured-eccc [:network network])]
    (cond
      (get arranged [:unlisted (scenario-networks network)]) failing
      (nil? captured)                                            not-served
      :else                                                      (served (->> (str/split-lines (slurp (io/resource captured)))
                                                                              (remove (fn [line] (some (fn [directory] (str/includes? line (str "href=\"" directory "/\""))) not-filed)))
                                                                              (str/join "\n"))))))

(defn- station-file-reply
  "The station file CAPTURED-PATH holds, observed at AT, a moment
   (pyregence.datatypes.moment)."
  [captured-path at]
  (if captured-path
    (served (observed-at (slurp (io/resource captured-path)) captured-station-file-at at))
    not-served))

(defn- listed
  "The stations of STATION-LIST, a key of `listed-stations` such as :nws,
   that its agency lists as ARRANGED stands: those it always lists, and
   any a scenario said it starts listing."
  [^clojure.lang.IPersistentMap arranged station-list]
  (into (get listed-stations station-list)
        (keep (fn [[word [later-list properties]]]
                (when (and (= station-list later-list) (get arranged [:listed word]))
                  properties)))
        (:later listed-stations)))

(defn- as-feature
  "One listed station, as a GeoJSON feature: its agency's own properties, at
   [longitude latitude]."
  [{:keys [at] :as station}]
  {"type"       "Feature"
   "geometry"   {"type" "Point" "coordinates" at}
   "properties" (dissoc station :at)})

(def ^:private garbled
  "What an agency answers in place of a station list when a scenario says it
   garbles it: a page that is served, and is not a station list, as a proxy's
   error page is."
  (served "<html><body><h1>Service temporarily unavailable</h1></body></html>"))

(defn- garbles-its-station-list?
  "Whether a scenario said PROVIDER, :eccc or :nws, garbles its station list,
   as ARRANGED says."
  [^clojure.lang.IPersistentMap arranged ^clojure.lang.Keyword provider]
  (get arranged [:garbled provider]))

(defn- lists-no-stations?
  "Whether a scenario said PROVIDER, :eccc or :nws, answers its station list
   with no stations at all, as ARRANGED says."
  [^clojure.lang.IPersistentMap arranged ^clojure.lang.Keyword provider]
  (get arranged [:no-stations provider]))

(defn- eccc-station-list-reply
  "ECCC's list of the stations of STATION-LIST, :eccc-core or :eccc-partner,
   on one page, as its OGC API sends a collection with no next link, or
   garbled, or listing none, when a scenario says so."
  [^clojure.lang.IPersistentMap arranged station-list]
  (cond
    (garbles-its-station-list? arranged :eccc) garbled
    (lists-no-stations? arranged :eccc)        (served (json/write-str {"type" "FeatureCollection" "features" [] "links" []}))
    :else                                         (served (json/write-str {"type"     "FeatureCollection"
                                                                           "features" (map as-feature (listed arranged station-list))
                                                                           "links"    []}))))

(defn- nws-station-list-reply
  "A page of the National Weather Service's station list, at BASE-URI: every
   station on the first, and none on the one after, as the NWS ends its list
   with an empty page that still names a next one. PAST-THE-END is whether
   this is that empty page. Garbled, or with no stations on the first page
   either, when a scenario says so."
  [^clojure.lang.IPersistentMap arranged ^String base-uri past-the-end]
  (if (garbles-its-station-list? arranged :nws)
    garbled
    (served (json/write-str {"type"       "FeatureCollection"
                             "features"   (if (or past-the-end (lists-no-stations? arranged :nws))
                                            []
                                            (map as-feature (listed arranged :nws)))
                             "pagination" {"next" (str base-uri "/stations?cursor=past-the-end")}}))))

(def ^:private realtime-items
  "ECCC's swob-realtime collection, as the swob-realtime source asks it for
   one station's latest observation: /collections/swob-realtime/items, the
   station named by the msc_id-value query parameter."
  #"/collections/swob-realtime/items")

(def ^:private core-station-items
  "ECCC's swob-stations collection, as the SWOB-ML source asks it whether a
   station is a core one: /collections/swob-stations/items, the station named
   by the msc_id query parameter."
  #"/collections/swob-stations/items")

(def ^:private partner-station-items
  "ECCC's swob-partner-stations collection, as the SWOB-ML source asks it
   about a partner station: /collections/swob-partner-stations/items, the
   station named by the msc_id query parameter."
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
  "What ECCC's API or Datamart answers for PATH with QUERY, a map of query
   parameter names to values, as arranged in ARRANGED and as CLOCK, a
   pyregence.clock/IClock, reckons the time. Each pattern must match the
   whole of PATH; a path none matches is not served, which the sources take
   as the weather service being unavailable. swob-stations and
   swob-partner-stations asked for no msc_id answer with their station
   list."
  [^clojure.lang.IPersistentMap arranged clock ^String path ^clojure.lang.IPersistentMap query]
  (condp re-matches path
    realtime-items
    :>> (fn [_] (realtime-reply arranged clock (get query "msc_id-value")))

    core-station-items
    :>> (fn [_] (if-let [msc-id (get query "msc_id")]
                  (captured-or-not-served (get-in captured-eccc [:core-station msc-id]
                                                  (:no-station captured-eccc)))
                  (eccc-station-list-reply arranged :eccc-core)))

    partner-station-items
    :>> (fn [_] (if-let [msc-id (get query "msc_id")]
                  (captured-or-not-served (get-in captured-eccc [:partner-station msc-id]
                                                  (:no-station captured-eccc)))
                  (eccc-station-list-reply arranged :eccc-partner)))

    core-station-file
    :>> (fn [[_ stem]] (station-file-reply (get-in captured-eccc [:core-file stem])
                                           (-> (clock/now-ms clock) moment/->moment moment/start-of-hour)))

    partners-listing
    :>> (fn [_] (partners-listing-reply arranged))

    network-listing
    :>> (fn [[_ network]] (network-listing-reply arranged network))

    partner-station-file
    :>> (fn [[_ stamp stem]] (station-file-reply (get-in captured-eccc [:partner-file stem])
                                                 (hour-of stamp)))

    not-served))

(defn- eccc-reply
  "What ECCC answers for PATH with QUERY: failing while a scenario has taken it
   down, nothing until released while it stops answering, and otherwise as
   `route` says."
  [^clojure.lang.IPersistentMap arranged clock ^String path ^clojure.lang.IPersistentMap query]
  (let [for-eccc (get arranged :eccc)]
    (cond
      (= :down for-eccc)         failing
      (not-answering? for-eccc)  (do (wait-for-release! for-eccc)
                                     failing)
      :else                      (route arranged clock path query))))

(def ^:private nws-station-list
  "The National Weather Service's station list: /stations, its next page
   named by a cursor query parameter."
  #"/stations")

(defn- reply
  "What the stand-in answers for PATH with QUERY, at BASE-URI: the National
   Weather Service's station list, failing while a scenario has taken the NWS
   down, and otherwise what ECCC answers."
  [^clojure.lang.IPersistentMap arranged clock ^String base-uri ^String path ^clojure.lang.IPersistentMap query]
  (if (re-matches nws-station-list path)
    (if (= :down (get arranged :nws))
      failing
      (nws-station-list-reply arranged base-uri (contains? query "cursor")))
    (eccc-reply arranged clock path query)))

(defn- query-of
  "EXCHANGE's query parameters, a map of names to values."
  [^HttpExchange exchange]
  (->> (str/split (or (.getRawQuery (.getRequestURI exchange)) "") #"&")
       (keep (fn [pair]
               (let [[k v] (str/split pair #"=" 2)]
                 (when v
                   [(URLDecoder/decode ^String k "UTF-8") (URLDecoder/decode ^String v "UTF-8")]))))
       (into {})))

(defn- answer!
  "Sends REPLY, a map of :status and, when served, :body, down EXCHANGE."
  [^HttpExchange exchange {:keys [status ^String body]}]
  (if body
    (let [body-bytes (.getBytes body "UTF-8")]
      (.sendResponseHeaders exchange (int status) (alength body-bytes))
      (with-open [out (.getResponseBody exchange)]
        (.write out body-bytes)))
    (do (.sendResponseHeaders exchange (int status) -1)
        (.close exchange))))

(defn serve-eccc!
  "Called once, at startup, by `pyregence.test-support.acceptance-main`:
   serves ECCC's API and Datamart from what they answered on 2026-12-04, and
   ECCC's and the National Weather Service's station lists, as
   ARRANGEMENT, read once for each request, says and CLOCK, a
   pyregence.clock/IClock, reckons the time, on
   a local port, and answers with the base URI both are
   reached at, e.g. \"http://127.0.0.1:41234\". Each request is answered on a
   thread of its own, so one that is never answered holds up no other."
  [^clojure.lang.Atom arrangement clock]
  (let [server (doto (HttpServer/create (InetSocketAddress. "127.0.0.1" 0) 0)
                 (.createContext "/" (reify
                                       HttpHandler
                                       (handle [_ exchange]
                                         (answer! exchange
                                                  (try
                                                    (reply @arrangement
                                                           clock
                                                           (str "http://127.0.0.1:" (.getPort (.getLocalAddress exchange)))
                                                           (.getPath (.getRequestURI exchange))
                                                           (query-of exchange))
                                                    (catch Exception _
                                                      {:status 500}))))))
                 (.setExecutor (Executors/newCachedThreadPool))
                 (.start))]
    (str "http://127.0.0.1:" (.getPort (.getAddress server)))))

(defn- installed
  "The realtime stand-in the running system's registry holds for the National
   Weather Service, ECCC's being served by the stand-in ECCC -- nil rather than
   a throw when no root set a world, or the source is a live one. `installed?`
   is asked precisely in order to find out."
  []
  (try
    (let [source (source-registry/get-source (world/source-registry) source-type/nws-latest-observation)]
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

(defn is-back-up!
  "Every service PROVIDER publishes through answers again, after `is-down!`.
   PROVIDER is the keyword the scenarios name it by: :eccc for ECCC, :nws for
   the National Weather Service."
  [^clojure.lang.Keyword provider]
  (arrange! dissoc provider)
  nil)

(defn stops-answering!
  "Every service PROVIDER publishes through takes each request and never
   answers it, for every station, until `reset-weather-service!`. PROVIDER is
   the keyword the scenarios name it by: :eccc for ECCC, :nws for the National
   Weather Service."
  [^clojure.lang.Keyword provider]
  (arrange! assoc provider [:not-answering (promise)])
  nil)

(defn cannot-list-the-stations-of!
  "The Datamart's listing of the stations NETWORK filed today fails. NETWORK
   is the keyword the scenarios name it by: :bc-wildfire-service (the
   Datamart's \"bc-forestry\")."
  [^clojure.lang.Keyword network]
  (arrange! assoc [:unlisted network] true)
  nil)

(defn garbles-its-station-list!
  "PROVIDER answers each request for its station list with a page that is not
   one. PROVIDER is the keyword the scenarios name it by: :eccc for ECCC, :nws
   for the National Weather Service."
  [^clojure.lang.Keyword provider]
  (arrange! assoc [:garbled provider] true)
  nil)

(defn has-not-filed-for-today!
  "STATION's partner network's listing of the stations it filed today does
   not name STATION yet, as early in the UTC day. STATION is the keyword the
   scenarios name it by: :five-mile (the Datamart's \"1029\", filed by
   bc-forestry)."
  [^clojure.lang.Keyword station]
  (arrange! assoc [:station-not-filed-today station] true)
  nil)

(defn has-not-filed-today!
  "The Datamart's listing of today's partner networks does not name NETWORK,
   as before a network's first file of the day. NETWORK is the keyword the
   scenarios name it by: :bc-wildfire-service (the Datamart's
   \"bc-forestry\")."
  [^clojure.lang.Keyword network]
  (arrange! assoc [:not-filed-today network] true)
  nil)

(defn lists-no-stations!
  "PROVIDER answers each request for its station list with a list of no
   stations at all. PROVIDER is the keyword the scenarios name it by: :eccc
   for ECCC, :nws for the National Weather Service."
  [^clojure.lang.Keyword provider]
  (arrange! assoc [:no-stations provider] true)
  nil)

(defn starts-listing!
  "STATION's agency lists it from now on. STATION is the keyword the scenarios
   name it by: :sacramento-mather (the NWS's \"KMHR\") or :sable-island
   (ECCC's \"8204700\"), listed by no agency until then."
  [^clojure.lang.Keyword station]
  (arrange! assoc [:listed station] true)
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