(ns pyregence.archetypes.partner-networks.datamart
  "Partner networks as ECCC's Datamart files them: one directory per network,
   one per day under it, one per station under that.

   Read once a refresh, which runs daily: the MSC usage policy asks that
   directory listings not be used to find new data, and these are read only
   to learn where each partner station's files are kept."
  (:require [clj-http.client                :as client]
            [pyregence.api.partner-networks :as partner-networks]
            [pyregence.clock                :as clock]
            [pyregence.datatypes.moment     :as moment])
  (:import [java.io IOException]))

(def ^:private asked-by
  "Who PyreCast tells ECCC is asking. The MSC open-data usage policy asks for
   a meaningful User-Agent."
  "(pyrecast.org, support@sig-gis.com)")

(defn- day-of
  "The UTC day CLOCK, a pyregence.clock/IClock, reads, as the Datamart names
   its day directories: 20261130."
  [clock]
  (let [today (moment/->moment (clock/now-ms clock))]
    (format "%04d%02d%02d" (moment/utc-year today) (moment/utc-month today) (moment/utc-day today))))

(defn- partners-url
  "Where the Datamart at URI lists DAY's partner networks. URI is the
   Datamart's base URI with no trailing slash, e.g.
   \"https://dd.weather.gc.ca\"; DAY is the UTC date as yyyyMMdd, e.g.
   \"20261130\"."
  [^String uri ^String day]
  (str uri "/" day "/WXO-DD/observations/swob-ml/partners/"))

(defn- network-url
  "Where the Datamart at URI lists the stations NETWORK filed on DAY. URI is
   the Datamart's base URI with no trailing slash, e.g.
   \"https://dd.weather.gc.ca\"; DAY is the UTC date as yyyyMMdd, e.g.
   \"20261130\"; NETWORK is a Datamart partner-network directory name, e.g.
   \"bc-forestry\"."
  [^String uri ^String day ^String network]
  (str (partners-url uri day) network "/" day "/"))

(defn- listing-request
  "How the directory listing at URL is asked for, the connection and its
   answer each waited on for no longer than TIMEOUT-MS. URL is a Datamart
   directory's full URL, ending in a slash, e.g.
   \"https://dd.weather.gc.ca/20261130/WXO-DD/observations/swob-ml/partners/\"."
  [^long timeout-ms ^String url]
  {:method             :get
   :url                url
   :headers            {"User-Agent" asked-by}
   :connection-timeout timeout-ms
   :socket-timeout     timeout-ms
   :throw-exceptions   false})

(def ^:private no-listing
  "Stands in for a directory listing the Datamart did not send."
  ::no-listing)

(defn- served?
  "Whether RESPONSE, a clj-http response, serves the listing asked for: read
   here, :status, the HTTP status code, 200 when served."
  [^clojure.lang.IPersistentMap response]
  (= 200 (:status response)))

(defn- listing-at!
  "The directory listing at URL, or no listing when the Datamart cannot be
   reached or does not serve it. URL is a Datamart directory's full URL,
   ending in a slash, e.g.
   \"https://dd.weather.gc.ca/20261130/WXO-DD/observations/swob-ml/partners/\"."
  [^long timeout-ms ^String url]
  (try
    (let [response (client/request (listing-request timeout-ms url))]
      (if (served? response)
        (:body response)
        no-listing))
    (catch IOException _
      no-listing)))

(defn- directories-in
  "The directories LISTING names, as the Datamart's HTML index links them.
   LISTING is the index page's HTML, each subdirectory an anchor whose href
   is its name and a slash, e.g. <a href=\"bc-forestry/\">bc-forestry/</a>."
  [^String listing]
  (->> (re-seq #"href=\"([^\"/]+)/\"" listing)
       (map second)
       distinct))

(defn- station-directories!
  "The station directories NETWORK filed on DAY, or no listing when its
   listing cannot be read. URI is the Datamart's base URI with no trailing
   slash, e.g. \"https://dd.weather.gc.ca\"; DAY is the UTC date as yyyyMMdd,
   e.g. \"20261130\"; NETWORK is a Datamart partner-network directory name,
   e.g. \"bc-forestry\"."
  [^String uri ^long timeout-ms ^String day ^String network]
  (let [listing (listing-at! timeout-ms (network-url uri day network))]
    (if (= no-listing listing)
      no-listing
      (directories-in listing))))

(defn- held-directories
  "The station directories HELD files under NETWORK. HELD is what a refresh
   last learned, a map from each station directory to the set of
   partner-network directory names that hold it, e.g.
   {\"1029\" #{\"bc-forestry\"}}; NETWORK is a Datamart partner-network
   directory name, e.g. \"bc-forestry\"."
  [^clojure.lang.IPersistentMap held ^String network]
  (keep (fn [[station-directory networks]]
          (when (contains? networks network)
            station-directory))
        held))

(defn- held-networks
  "Every network HELD names, HELD being what a refresh last learned, as
   `held-directories` reads it."
  [^clojure.lang.IPersistentMap held]
  (into #{} cat (vals held)))

(defn- station-directories-today!
  "The station directories NETWORK filed on DAY: none when LISTED-TODAY, the
   set of networks the day's partners listing names, does not name it, and
   no listing when its listing cannot be read. URI, TIMEOUT-MS and DAY as
   `station-directories!` takes them."
  [^String uri timeout-ms ^String day ^clojure.lang.IPersistentSet listed-today ^String network]
  (if (contains? listed-today network)
    (station-directories! uri timeout-ms day network)
    []))

(defn- station-directories-by-network!
  "For each network LISTED-TODAY names, and each HELD names, the station
   directories it filed on DAY, as `station-directories-today!` answers:
   e.g. {\"bc-forestry\" (\"1002\" \"1029\")}. URI is the Datamart's base URI
   with no trailing slash, e.g. \"https://dd.weather.gc.ca\"; DAY is the UTC
   date as yyyyMMdd, e.g. \"20261130\"; LISTED-TODAY is a sequence of the
   Datamart partner-network directory names the day's partners listing
   names, e.g. (\"ab-firewx\" \"bc-forestry\"); HELD is what the last refresh
   learned, as `held-directories` reads it."
  [^String uri timeout-ms ^String day ^clojure.lang.IPersistentMap held ^clojure.lang.Sequential listed-today]
  (->> (into (held-networks held) listed-today)
       (map (fn [network]
              [network (station-directories-today! uri timeout-ms day (set listed-today) network)]))
       (into {})))

(defn- known-station-directories
  "The station directories NETWORK is known to file: every one HELD for it,
   as `held-directories` reads it, and every one LISTED today, LISTED being
   what `station-directories-today!` answered, or no listing."
  [^clojure.lang.IPersistentMap held ^String network listed]
  (distinct (concat (held-directories held network)
                    (when-not (= no-listing listed) listed))))

(defn- networks-by-station-directory
  "For each network in LISTED-BY-NETWORK, as `station-directories-by-network!`
   answers, the station directories it is known to file, as the networks
   that hold each directory: e.g. {\"1029\" #{\"bc-forestry\"}}. HELD is what
   the last refresh learned, as `held-directories` reads it.

   What a refresh learns is added to what it held and nothing is dropped: a
   network's day listing names only the stations that have filed so far
   that day, and a listing that cannot be read, or a network the day's
   listing does not name yet, says nothing about where a station files. A
   station that moved networks keeps its old one too, which costs a lookup
   that is not served before the one that is."
  [^clojure.lang.IPersistentMap held ^clojure.lang.IPersistentMap listed-by-network]
  (->> listed-by-network
       (mapcat (fn [[network listed]]
                 (->> (known-station-directories held network listed)
                      (map (fn [station-directory] [station-directory network])))))
       (reduce (fn [learned [station-directory network]]
                 (update learned station-directory (fnil conj #{}) network))
               {})))

(defn- read-every-listing?
  "Whether every network in LISTED-BY-NETWORK, as
   `station-directories-by-network!` answers, had its listing read."
  [^clojure.lang.IPersistentMap listed-by-network]
  (not-any? (fn [listed] (= no-listing listed)) (vals listed-by-network)))

(defrecord ^{:doc "Partner networks read from the Datamart at URI, each request waited on for no longer than TIMEOUT-MS, the day read from CLOCK, a pyregence.clock/IClock, holding what it last learned in LEARNED, an atom. URI is the Datamart's base URI with no trailing slash, e.g. \"https://dd.weather.gc.ca\". LEARNED holds a map from each station directory, a partner station's IATA id lower-cased, to the set of partner-network directory names that hold it, e.g. {\"1029\" #{\"bc-forestry\"}}; {} before the first refresh."}
  DatamartPartnerNetworks [^String uri ^long timeout-ms clock ^clojure.lang.Atom learned]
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
  "Named for the concept, as every realization's one exported constructor is.
   CLOCK is a pyregence.clock/IClock. URI is the Datamart's base URI with no
   trailing slash, e.g. \"https://dd.weather.gc.ca\"."
  [^String uri ^long timeout-ms clock]
  (->DatamartPartnerNetworks uri timeout-ms clock (atom {})))
