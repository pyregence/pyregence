(ns pyregence.weather-stations.catalogue
  "The stations PyreCast puts on its map, as ECCC and the NWS list them.

   A catalogue is an atom of a map from each station list's first page to the
   stations it listed. A list that cannot be read keeps the stations it last
   listed."
  (:require [clojure.data.json                  :as json]
            [pyregence.weather-stations.sources :as sources]))

(defn eccc-page
  "One page of an ECCC station list: its stations, and the page its \"next\"
   link names. Core stations are named under :name, partner stations under
   :name_en."
  [^String page]
  (let [{:keys [features links]} (json/read-str page :key-fn keyword)]
    {:stations (for [{{[longitude latitude] :coordinates} :geometry
                      {:keys [msc_id name name_en]}       :properties} features]
                 {:agency :eccc :id msc_id :name (or name name_en) :longitude longitude :latitude latitude})
     :next     (:href (first (filter #(= "next" (:rel %)) links)))}))

(def ^:private nws-shown-providers
  #{"MesoWest" "RAWS" "ASOS"})

(def ^:private nws-left-off-station-ids
  #{"0007W"})

(defn nws-page
  "One page of the NWS station list: its stations from a provider PyreCast
   shows, and the next page. The NWS names a next page on every page, the
   empty one past its last station included."
  [^String page]
  (let [{:keys [features pagination]} (json/read-str page :key-fn keyword)]
    {:stations (for [{{[longitude latitude] :coordinates}      :geometry
                      {:keys [stationIdentifier name provider]} :properties} features
                     :when (and (nws-shown-providers provider)
                                (not (nws-left-off-station-ids stationIdentifier)))]
                 {:agency :nws :id stationIdentifier :name name :longitude longitude :latitude latitude})
     :next     (when (seq features)
                 (:next pagination))}))

(defn station-lists
  "Each agency's station list, at SERVICES, as `pyregence.weather-stations.sources`
   names them. The NWS names a station's provider only when asked to by
   Feature-Flags."
  [{:keys [eccc-api-uri nws-api-uri]}]
  [{:first-page (str eccc-api-uri "/collections/swob-stations/items?f=json&lang=en&limit=5000")
    :parse      eccc-page}
   {:first-page (str eccc-api-uri "/collections/swob-partner-stations/items?f=json&lang=en&limit=5000")
    :parse      eccc-page}
   {:first-page (str nws-api-uri "/stations")
    :parse      nws-page
    :headers    {"Feature-Flags" "obs_station_provider"}}])

(defn- listed!
  "Every station on every page of STATION-LIST, or nil when a page cannot be
   read."
  [timeout-ms {:keys [first-page parse headers]}]
  (loop [url      first-page
         stations []]
    (when-let [page (sources/fetch! timeout-ms url {} headers)]
      (let [{listed :stations next-url :next} (parse page)
            stations                          (into stations listed)]
        (if next-url
          (recur next-url stations)
          stations)))))

(defn refresh!
  "Read every station list at `services` again into `catalogue`."
  [catalogue {:keys [request-timeout-ms] :as services}]
  (let [listed (into {}
                     (keep (fn [{:keys [first-page] :as station-list}]
                             (some->> (listed! request-timeout-ms station-list)
                                      (vector first-page))))
                     (station-lists services))]
    (swap! catalogue merge listed)))

(defn stations
  "Every station in `catalogue`."
  [catalogue]
  (mapcat val @catalogue))
