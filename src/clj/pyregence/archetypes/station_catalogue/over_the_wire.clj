(ns pyregence.archetypes.station-catalogue.over-the-wire
  "The station catalogue as ECCC and the National Weather Service list their
   stations, read from their web services."
  (:require [clj-http.client                    :as client]
            [pyregence.api.station-catalogue    :as station-catalogue]
            [pyregence.api.station-list-parser  :as station-list-parser]
            [pyregence.datatypes.station-list   :as station-list])
  (:import [java.io IOException]))

(defn- page-request
  "How the page of STATION-LIST, a station list
   (pyregence.datatypes.station-list), at URL is asked for, the connection and
   its answer each waited on for no longer than TIMEOUT-MS. URL is where the
   page is: the station list's first page, or the next page its parser names,
   such as
   \"https://api.weather.gc.ca/collections/swob-stations/items?f=json&lang=en&limit=5000\"
   or \"https://api.weather.gov/stations?cursor=<opaque token>\"."
  [station-list ^long timeout-ms ^String url]
  {:method             :get
   :url                url
   :headers            (station-list/headers station-list)
   :connection-timeout timeout-ms
   :socket-timeout     timeout-ms
   :throw-exceptions   false})

(def ^:private no-page
  "Stands in for a page its agency did not send."
  ::no-page)

(defn- served?
  "Whether RESPONSE serves the page asked for. RESPONSE is the map clj-http
   answers with, whose :status is the HTTP status code, such as 200."
  [^clojure.lang.IPersistentMap response]
  (= 200 (:status response)))

(defn- a-page-of?
  "Whether RESPONSE serves a page of STATION-LIST, a station list
   (pyregence.datatypes.station-list): served, and a page of a station list as
   the list's parser reads one, not an error page in its place. RESPONSE is
   the map clj-http answers with."
  [station-list ^clojure.lang.IPersistentMap response]
  (and (served? response)
       (station-list-parser/station-list? (station-list/station-list-parser station-list) (:body response))))

(defn- page-at!
  "The page of STATION-LIST, a station list (pyregence.datatypes.station-list),
   at URL, as its agency sends it, or no page when the agency cannot be reached,
   does not serve it, or serves something that is not a page of it. URL is where the page is: the station list's first
   page, or the next page its parser names, such as
   \"https://api.weather.gc.ca/collections/swob-stations/items?f=json&lang=en&limit=5000\"
   or \"https://api.weather.gov/stations?cursor=<opaque token>\"."
  [station-list ^long timeout-ms ^String url]
  (try
    (let [response (client/request (page-request station-list timeout-ms url))]
      (if (a-page-of? station-list response)
        (:body response)
        no-page))
    (catch IOException _
      no-page)))

(def ^:private not-listed
  "Stands in for the stations of a station list its agency did not send in
   full."
  ::not-listed)

(defn- listings-in!
  "Every station STATION-LIST, a station list
   (pyregence.datatypes.station-list), lists, page after page, or not listed
   when its agency did not send every page."
  [station-list ^long timeout-ms]
  (let [parser (station-list/station-list-parser station-list)]
    (loop [url      (station-list/first-page station-list)
           listings []]
      (let [page (page-at! station-list timeout-ms url)]
        (if (= no-page page)
          not-listed
          (let [listed (into listings (station-list-parser/parse-station-list parser page))]
            (if-let [next-url (station-list-parser/next-page parser page)]
              (recur next-url listed)
              listed)))))))

(defn- listed-anything?
  "Whether LISTED, as `listings-in!` answers, names any station at all. An
   agency that did not send every page has listed nothing, and no agency
   PyreCast reads has no stations, so a list of none is not believed either."
  [listed]
  (and (not= not-listed listed)
       (seq listed)))

(defn- listed-again
  "Every station STATION-LIST, a station list
   (pyregence.datatypes.station-list), lists now, LISTED, as `listings-in!`
   answers, or those HELD for it when its agency cannot list them or lists
   none. HELD maps each station list to the station listings
   (pyregence.datatypes.station-listing) last read of it."
  [^clojure.lang.IPersistentMap held station-list listed]
  (if (listed-anything? listed)
    listed
    (get held station-list [])))

(defrecord ^{:doc "A station catalogue reading STATION-LISTS, a vector of station lists (pyregence.datatypes.station-list), over the wire, each request waited on for no longer than TIMEOUT-MS, holding in LISTINGS, an atom of a map from each station list to the station listings (pyregence.datatypes.station-listing), what it last read of each."}
  OverTheWireStationCatalogue [^clojure.lang.IPersistentVector station-lists ^long timeout-ms ^clojure.lang.Atom listings]
  station-catalogue/IStationCatalogue
  (get-stations! [_]
    (let [held @listings]
      (into [] (mapcat (fn [station-list] (get held station-list))) station-lists)))
  (refresh-stations! [_]
    (let [held   @listings
          listed (->> station-lists
                      (map (fn [station-list] [station-list (listings-in! station-list timeout-ms)]))
                      (into {}))]
      (->> listed
           (map (fn [[station-list listed-now]] [station-list (listed-again held station-list listed-now)]))
           (into {})
           (reset! listings))
      (every? listed-anything? (vals listed)))))

(defn StationCatalogue
  "Named for the concept, as every realization's one exported constructor is.
   STATION-LISTS is a vector of station lists (pyregence.datatypes.station-list)."
  [^clojure.lang.IPersistentVector station-lists ^long timeout-ms]
  (->OverTheWireStationCatalogue station-lists timeout-ms (atom {})))
