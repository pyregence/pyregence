(ns pyregence.archetypes.partner-networks.datamart
  "Directory listings are read once a refresh, never per click: the MSC usage
   policy forbids using them to find new data."
  (:require [clj-http.client                :as client]
            [pyregence.api.partner-networks :as partner-networks]
            [pyregence.clock                :as clock]
            [pyregence.datatypes.moment     :as moment])
  (:import [java.io IOException]))

(def ^:private asked-by
  "Sent as the User-Agent: the MSC usage policy requires a meaningful one."
  "(pyrecast.org, support@sig-gis.com)")

(defn- day-of
  [clock]
  (let [today (moment/->moment (clock/now-ms clock))]
    (format "%04d%02d%02d" (moment/utc-year today) (moment/utc-month today) (moment/utc-day today))))

(defn- partners-url
  [^String uri ^String day]
  (str uri "/" day "/WXO-DD/observations/swob-ml/partners/"))

(defn- network-url
  [^String uri ^String day ^String network]
  (str (partners-url uri day) network "/" day "/"))

(defn- listing-request
  [^long timeout-ms ^String url]
  {:method             :get
   :url                url
   :headers            {"User-Agent" asked-by}
   :connection-timeout timeout-ms
   :socket-timeout     timeout-ms
   :throw-exceptions   false})

(def ^:private no-listing
  ::no-listing)

(defn- served?
  [^clojure.lang.IPersistentMap response]
  (= 200 (:status response)))

(defn- listing-at!
  [^long timeout-ms ^String url]
  (try
    (let [response (client/request (listing-request timeout-ms url))]
      (if (served? response)
        (:body response)
        no-listing))
    (catch IOException _
      no-listing)))

(defn- directories-in
  [^String listing]
  (->> (re-seq #"href=\"([^\"/]+)/\"" listing)
       (map second)
       distinct))

(defn- station-directories!
  [^String uri ^long timeout-ms ^String day ^String network]
  (let [listing (listing-at! timeout-ms (network-url uri day network))]
    (if (= no-listing listing)
      no-listing
      (directories-in listing))))

(defn- held-directories
  [^clojure.lang.IPersistentMap held ^String network]
  (keep (fn [[station-directory networks]]
          (when (contains? networks network)
            station-directory))
        held))

(defn- held-networks
  [^clojure.lang.IPersistentMap held]
  (into #{} cat (vals held)))

(defn- station-directories-today!
  [^String uri timeout-ms ^String day ^clojure.lang.IPersistentSet listed-today ^String network]
  (if (contains? listed-today network)
    (station-directories! uri timeout-ms day network)
    []))

(defn- station-directories-by-network!
  [^String uri timeout-ms ^String day ^clojure.lang.IPersistentMap held ^clojure.lang.Sequential listed-today]
  (->> (into (held-networks held) listed-today)
       (map (fn [network]
              [network (station-directories-today! uri timeout-ms day (set listed-today) network)]))
       (into {})))

(defn- known-station-directories
  [^clojure.lang.IPersistentMap held ^String network listed]
  (distinct (concat (held-directories held network)
                    (when-not (= no-listing listed) listed))))

(defn- networks-by-station-directory
  [^clojure.lang.IPersistentMap held ^clojure.lang.IPersistentMap listed-by-network]
  (->> listed-by-network
       (mapcat (fn [[network listed]]
                 (->> (known-station-directories held network listed)
                      (map (fn [station-directory] [station-directory network])))))
       (reduce (fn [learned [station-directory network]]
                 (update learned station-directory (fnil conj #{}) network))
               {})))

(defn- read-every-listing?
  [^clojure.lang.IPersistentMap listed-by-network]
  (not-any? (fn [listed] (= no-listing listed)) (vals listed-by-network)))

(defrecord DatamartPartnerNetworks [^String uri ^long timeout-ms clock ^clojure.lang.Atom learned]
  partner-networks/IPartnerNetworks
  (networks-of [_ station-directory]
    (get @learned station-directory #{}))
  (refresh-networks! [_]
    (let [day     (day-of clock)
          held    @learned
          listing (listing-at! timeout-ms (partners-url uri day))]
      (if (= no-listing listing)
        false
        (let [listed-by-network (->> (directories-in listing)
                                     (station-directories-by-network! uri timeout-ms day held))]
          (reset! learned (networks-by-station-directory held listed-by-network))
          (read-every-listing? listed-by-network))))))

(defn PartnerNetworks
  [^String uri ^long timeout-ms clock]
  (->DatamartPartnerNetworks uri timeout-ms clock (atom {})))
