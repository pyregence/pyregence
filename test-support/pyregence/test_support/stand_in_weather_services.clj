(ns pyregence.test-support.stand-in-weather-services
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
  {:eccc-core    [{"msc_id" "8102848" "name" "MECHANIC SETTLEMENT" :at [-65.165 45.693611]}
                  {"msc_id" "8205090" "name" "Shearwater" :at [-63.50 44.64]}]
   :eccc-partner [{"msc_id" "BC_WMB_1029" "name_en" "FIVE MILE" :at [-122.68889 50.91089]}]
   :nws          [{"stationIdentifier" "KSAC" "name" "Sacramento Executive Airport" "provider" "ASOS" :at [-121.49 38.51]}]
   :later        {:sable-island      [:eccc-core {"msc_id" "8204700" "name" "SABLE ISLAND" :at [-59.96 43.93]}]
                  :sacramento-mather [:nws {"stationIdentifier" "KMHR"
                                            "name"              "Sacramento Mather Airport"
                                            "provider"          "ASOS"
                                            :at                 [-121.2978 38.5545]}]}})

(def ^:private providers
  {agency/environment-canada       :eccc
   agency/national-weather-service :nws})

(def ^:private scenario-stations
  {"8102848"     :mechanic-settlement
   "BC_WMB_1029" :five-mile
   "8205090"     :shearwater
   "KSAC"        :sacramento-executive
   "KMHR"        :sacramento-mather
   "8204700"     :sable-island})

(defn- provider-of
  [station]
  (providers (station/agency station)))

(defn- down?
  [^clojure.lang.IPersistentMap arranged station]
  (= :down (get arranged (provider-of station))))

(defn- not-answering?
  [arranged]
  (and (vector? arranged) (= :not-answering (first arranged))))

(defn- wait-for-release!
  [arranged]
  (deref (second arranged)))

(defn- arranged-for
  [^clojure.lang.IPersistentMap arranged station]
  (get arranged [(provider-of station) (scenario-stations (station/id station))]))

(def ^:private captured-replies
  {agency/environment-canada       "pyregence/test_support/captured/swob_realtime_8102848.json"
   agency/national-weather-service "pyregence/test_support/captured/nws_latest_observation_KSAC.json"})

(defn captured-readings
  [observation-normalizer]
  (update-vals captured-replies
               (fn [captured-reply]
                 (->> (slurp (io/resource captured-reply))
                      (observation-normalizer/normalize observation-normalizer)
                      observation/readings))))

(defn- observation-at
  [^clojure.lang.IPersistentMap captured station ^long at-ms]
  (observation/->observation (moment/iso-8601 (moment/->moment at-ms))
                             (get captured (station/agency station))))

(defn- realtime-observation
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

(defrecord StandInRealtimeSource [^clojure.lang.Atom arrangement ^clojure.lang.IPersistentMap captured clock]
  source/ISource
  (retrieve! [_ station]
    (realtime-observation @arrangement captured clock station)))

(defn shared-arrangement
  []
  (atom {}))

(defn realtime-source
  [^clojure.lang.Atom arrangement ^clojure.lang.IPersistentMap captured clock]
  (->StandInRealtimeSource arrangement captured clock))

(def ^:private captured-eccc
  {:core-station    {"8102848" "pyregence/test_support/captured/swob_stations_8102848.json"
                     "8205090" "pyregence/test_support/captured/swob_stations_8205090.json"}
   :partner-station {"BC_WMB_1029" "pyregence/test_support/captured/swob_partner_stations_BC_WMB_1029.json"}
   :no-station      "pyregence/test_support/captured/swob_stations_BC_WMB_1029.json"
   :core-file       {"CAMS-AUTO" "pyregence/test_support/captured/swob_ml_CAMS-AUTO.xml"
                     "CYAW-MAN"  "pyregence/test_support/captured/swob_ml_CYAW-MAN.xml"}
   :partner-file    {"bc-wmb-1029-AUTO" "pyregence/test_support/captured/swob_ml_bc-wmb-1029.xml"}
   :partners        "pyregence/test_support/captured/datamart_partners_listing.html"
   :network         {"bc-forestry" "pyregence/test_support/captured/datamart_bc-forestry_listing.html"}})

(def ^:private captured-realtime-at "2026-11-30T21:00:00.000Z")
(def ^:private captured-station-file-at "2026-12-04T21:00:00.000Z")

(def ^:private scenario-networks
  {"bc-forestry" :bc-wildfire-service})

(defn- observed-at
  [^String text ^String was at]
  (str/replace text was (moment/iso-8601 at)))

(defn- hour-of
  [^String stamp]
  (let [[_ date hours minutes] (re-matches #"(\d{4}-\d{2}-\d{2})-(\d{2})(\d{2})" stamp)]
    (moment/from-iso-8601 (str date "T" hours ":" minutes ":00Z"))))

(defn- served [^String body] {:status 200 :body body})
(def ^:private not-served {:status 404})
(def ^:private failing {:status 503})

(defn- captured-or-not-served
  [captured-path]
  (if captured-path
    (served (slurp (io/resource captured-path)))
    not-served))

(defn- realtime-reply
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
  [^clojure.lang.IPersistentMap arranged]
  (let [not-filed (->> scenario-networks
                       (keep (fn [[network word]] (when (get arranged [:not-filed-today word]) network)))
                       (into #{}))]
    (served (->> (str/split-lines (slurp (io/resource (:partners captured-eccc))))
                 (remove (fn [line] (some (fn [network] (str/includes? line (str "href=\"" network "/\""))) not-filed)))
                 (str/join "\n")))))

(def ^:private station-directories
  {:five-mile "1029"})

(defn- network-listing-reply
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
  [captured-path at]
  (if captured-path
    (served (observed-at (slurp (io/resource captured-path)) captured-station-file-at at))
    not-served))

(defn- listed
  [^clojure.lang.IPersistentMap arranged station-list]
  (into (get listed-stations station-list)
        (keep (fn [[word [later-list properties]]]
                (when (and (= station-list later-list) (get arranged [:listed word]))
                  properties)))
        (:later listed-stations)))

(defn- as-feature
  [{:keys [at] :as station}]
  {"type"       "Feature"
   "geometry"   {"type" "Point" "coordinates" at}
   "properties" (dissoc station :at)})

(def ^:private garbled
  (served "<html><body><h1>Service temporarily unavailable</h1></body></html>"))

(defn- garbles-its-station-list?
  [^clojure.lang.IPersistentMap arranged ^clojure.lang.Keyword provider]
  (get arranged [:garbled provider]))

(defn- lists-no-stations?
  [^clojure.lang.IPersistentMap arranged ^clojure.lang.Keyword provider]
  (get arranged [:no-stations provider]))

(defn- eccc-station-list-reply
  [^clojure.lang.IPersistentMap arranged station-list]
  (cond
    (garbles-its-station-list? arranged :eccc) garbled
    (lists-no-stations? arranged :eccc)        (served (json/write-str {"type" "FeatureCollection" "features" [] "links" []}))
    :else                                         (served (json/write-str {"type"     "FeatureCollection"
                                                                           "features" (map as-feature (listed arranged station-list))
                                                                           "links"    []}))))

(defn- nws-station-list-reply
  [^clojure.lang.IPersistentMap arranged ^String base-uri past-the-end]
  (if (garbles-its-station-list? arranged :nws)
    garbled
    (served (json/write-str {"type"       "FeatureCollection"
                             "features"   (if (or past-the-end (lists-no-stations? arranged :nws))
                                            []
                                            (map as-feature (listed arranged :nws)))
                             "pagination" {"next" (str base-uri "/stations?cursor=past-the-end")}}))))

(def ^:private realtime-items
  #"/collections/swob-realtime/items")

(def ^:private core-station-items
  #"/collections/swob-stations/items")

(def ^:private partner-station-items
  #"/collections/swob-partner-stations/items")

(def ^:private core-station-file
  #"/today/observations/swob-ml/latest/(.+)-swob\.xml")

(def ^:private partners-listing
  #"/\d{8}/WXO-DD/observations/swob-ml/partners/")

(def ^:private network-listing
  #"/\d{8}/WXO-DD/observations/swob-ml/partners/([^/]+)/\d{8}/")

(def ^:private partner-station-file
  #"/\d{8}/WXO-DD/observations/swob-ml/partners/[^/]+/\d{8}/[^/]+/(\d{4}-\d{2}-\d{2}-\d{4})-(.+)-swob\.xml")

(defn- route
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
  [^clojure.lang.IPersistentMap arranged clock ^String path ^clojure.lang.IPersistentMap query]
  (let [for-eccc (get arranged :eccc)]
    (cond
      (= :down for-eccc)         failing
      (not-answering? for-eccc)  (do (wait-for-release! for-eccc)
                                     failing)
      :else                      (route arranged clock path query))))

(def ^:private nws-station-list
  #"/stations")

(defn- reply
  [^clojure.lang.IPersistentMap arranged clock ^String base-uri ^String path ^clojure.lang.IPersistentMap query]
  (if (re-matches nws-station-list path)
    (if (= :down (get arranged :nws))
      failing
      (nws-station-list-reply arranged base-uri (contains? query "cursor")))
    (eccc-reply arranged clock path query)))

(defn- query-of
  [^HttpExchange exchange]
  (->> (str/split (or (.getRawQuery (.getRequestURI exchange)) "") #"&")
       (keep (fn [pair]
               (let [[k v] (str/split pair #"=" 2)]
                 (when v
                   [(URLDecoder/decode ^String k "UTF-8") (URLDecoder/decode ^String v "UTF-8")]))))
       (into {})))

(defn- answer!
  [^HttpExchange exchange {:keys [status ^String body]}]
  (if body
    (let [body-bytes (.getBytes body "UTF-8")]
      (.sendResponseHeaders exchange (int status) (alength body-bytes))
      (with-open [out (.getResponseBody exchange)]
        (.write out body-bytes)))
    (do (.sendResponseHeaders exchange (int status) -1)
        (.close exchange))))

(defn serve-eccc!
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
  []
  (try
    (let [source (source-registry/get-source (world/source-registry) source-type/nws-latest-observation)]
      (when (instance? StandInRealtimeSource source) source))
    (catch clojure.lang.ExceptionInfo _ nil)))

(defn installed?
  "Whether stand-in weather services are installed. The acceptance runner checks
   before trusting a scenario, so a run never reaches the real ECCC."
  []
  (some? (installed)))

(defn- arrange! [f & args]
  (if-let [source (installed)]
    (apply swap! (:arrangement source) f args)
    (throw (ex-info "This process was not launched with stand-in weather services" {}))))

(defn has-no-realtime-observation-for!
  [^clojure.lang.Keyword provider ^clojure.lang.Keyword station]
  (arrange! assoc [provider station] :no-observation)
  nil)

(defn stopped-updating-the-realtime-observation-for!
  [^clojure.lang.Keyword provider ^clojure.lang.Keyword station ^long at-ms]
  (arrange! assoc [provider station] [:stopped-updating at-ms])
  nil)

(defn is-down!
  [^clojure.lang.Keyword provider]
  (arrange! assoc provider :down)
  nil)

(defn is-back-up!
  [^clojure.lang.Keyword provider]
  (arrange! dissoc provider)
  nil)

(defn stops-answering!
  [^clojure.lang.Keyword provider]
  (arrange! assoc provider [:not-answering (promise)])
  nil)

(defn cannot-list-the-stations-of!
  [^clojure.lang.Keyword network]
  (arrange! assoc [:unlisted network] true)
  nil)

(defn garbles-its-station-list!
  [^clojure.lang.Keyword provider]
  (arrange! assoc [:garbled provider] true)
  nil)

(defn has-not-filed-for-today!
  [^clojure.lang.Keyword station]
  (arrange! assoc [:station-not-filed-today station] true)
  nil)

(defn has-not-filed-today!
  [^clojure.lang.Keyword network]
  (arrange! assoc [:not-filed-today network] true)
  nil)

(defn lists-no-stations!
  [^clojure.lang.Keyword provider]
  (arrange! assoc [:no-stations provider] true)
  nil)

(defn starts-listing!
  [^clojure.lang.Keyword station]
  (arrange! assoc [:listed station] true)
  nil)

(defn reset-weather-service!
  []
  (doseq [arranged (vals (arrange! identity))]
    (when (not-answering? arranged)
      (deliver (second arranged) true)))
  (arrange! empty)
  nil)