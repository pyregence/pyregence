(ns pyregence.archetypes.station-catalogue.over-the-wire
  "The station catalogue as ECCC and the National Weather Service list their
   stations, read from their web services."
  (:require [clj-http.client                    :as client]
            [pyregence.api.station-catalogue    :as station-catalogue]
            [pyregence.api.station-list-parser  :as station-list-parser]
            [pyregence.datatypes.station-list   :as station-list])
  (:import [java.io IOException]))

(defn- page-request
  "How the page of STATION-LIST at URL is asked for, the connection and its
   answer each waited on for no longer than TIMEOUT-MS."
  [station-list timeout-ms url]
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
  "Whether RESPONSE serves the page asked for."
  [response]
  (= 200 (:status response)))

(defn- page-at!
  "The page of STATION-LIST at URL, as its agency sends it, or no page when
   the agency cannot be reached or does not serve it."
  [station-list timeout-ms url]
  (try
    (let [response (client/request (page-request station-list timeout-ms url))]
      (if (served? response)
        (:body response)
        no-page))
    (catch IOException _
      no-page)))

(def ^:private not-listed
  "Stands in for the stations of a station list its agency did not send in
   full."
  ::not-listed)

(defn- listings-in!
  "Every station STATION-LIST lists, page after page, or not listed when its
   agency did not send every page."
  [station-list timeout-ms]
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

(defn- listed-again
  "Every station STATION-LIST lists now, or those HELD for it when its agency
   cannot list them."
  [held station-list timeout-ms]
  (let [listed (listings-in! station-list timeout-ms)]
    (if (= not-listed listed)
      (get held station-list [])
      listed)))

(defrecord ^{:doc "A station catalogue reading STATION-LISTS over the wire, each request waited on for no longer than TIMEOUT-MS, holding in LISTINGS, an atom, what it last read of each."}
  OverTheWireStationCatalogue [station-lists timeout-ms listings]
  station-catalogue/IStationCatalogue
  (get-stations! [_]
    (let [held @listings]
      (into [] (mapcat (fn [station-list] (get held station-list))) station-lists)))
  (refresh-stations! [_]
    (let [held @listings]
      (->> station-lists
           (map (fn [station-list] [station-list (listed-again held station-list timeout-ms)]))
           (into {})
           (reset! listings)))
    nil))

(defn StationCatalogue
  "Named for the concept, as every realization's one exported constructor is."
  [station-lists timeout-ms]
  (->OverTheWireStationCatalogue station-lists timeout-ms (atom {})))
