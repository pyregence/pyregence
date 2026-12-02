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
  "Where the Datamart at URI lists DAY's partner networks."
  [uri day]
  (str uri "/" day "/WXO-DD/observations/swob-ml/partners/"))

(defn- network-url
  "Where the Datamart at URI lists the stations NETWORK filed on DAY."
  [uri day network]
  (str (partners-url uri day) network "/" day "/"))

(defn- listing-request
  "How the directory listing at URL is asked for, the connection and its
   answer each waited on for no longer than TIMEOUT-MS."
  [timeout-ms url]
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
  "Whether RESPONSE serves the listing asked for."
  [response]
  (= 200 (:status response)))

(defn- listing-at!
  "The directory listing at URL, or no listing when the Datamart cannot be
   reached or does not serve it."
  [timeout-ms url]
  (try
    (let [response (client/request (listing-request timeout-ms url))]
      (if (served? response)
        (:body response)
        no-listing))
    (catch IOException _
      no-listing)))

(defn- directories-in
  "The directories LISTING names, as the Datamart's HTML index links them."
  [listing]
  (->> (re-seq #"href=\"([^\"/]+)/\"" listing)
       (map second)
       distinct))

(defn- station-directories!
  "The station directories NETWORK filed on DAY, none when its listing cannot
   be read."
  [uri timeout-ms day network]
  (let [listing (listing-at! timeout-ms (network-url uri day network))]
    (if (= no-listing listing)
      []
      (directories-in listing))))

(defn- networks-by-station-directory
  "For each of NETWORKS, its station directories on DAY, as the networks that
   hold each directory."
  [uri timeout-ms day networks]
  (->> networks
       (mapcat (fn [network]
                 (map (fn [station-directory] [station-directory network])
                      (station-directories! uri timeout-ms day network))))
       (reduce (fn [learned [station-directory network]]
                 (update learned station-directory (fnil conj #{}) network))
               {})))

(defrecord ^{:doc "Partner networks read from the Datamart at URI, each request waited on for no longer than TIMEOUT-MS, the day read from CLOCK, holding what it last learned in LEARNED, an atom."}
  DatamartPartnerNetworks [uri timeout-ms clock learned]
  partner-networks/IPartnerNetworks
  (networks-of [_ station-directory]
    (get @learned station-directory #{}))
  (refresh-networks! [_]
    (let [day     (day-of clock)
          listing (listing-at! timeout-ms (partners-url uri day))]
      (when-not (= no-listing listing)
        (->> (directories-in listing)
             (networks-by-station-directory uri timeout-ms day)
             (reset! learned))))
    nil))

(defn PartnerNetworks
  "Named for the concept, as every realization's one exported constructor is."
  [uri timeout-ms clock]
  (->DatamartPartnerNetworks uri timeout-ms clock (atom {})))
