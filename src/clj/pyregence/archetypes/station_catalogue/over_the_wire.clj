(ns pyregence.archetypes.station-catalogue.over-the-wire
  (:require [clj-http.client                    :as client]
            [pyregence.api.station-catalogue    :as station-catalogue]
            [pyregence.api.station-list-parser  :as station-list-parser]
            [pyregence.datatypes.station-list   :as station-list])
  (:import [java.io IOException]))

(defn- page-request
  [station-list ^long timeout-ms ^String url]
  {:method             :get
   :url                url
   :headers            (station-list/headers station-list)
   :connection-timeout timeout-ms
   :socket-timeout     timeout-ms
   :throw-exceptions   false})

(def ^:private no-page
  ::no-page)

(defn- served?
  [^clojure.lang.IPersistentMap response]
  (= 200 (:status response)))

(defn- a-page-of?
  [station-list ^clojure.lang.IPersistentMap response]
  (and (served? response)
       (station-list-parser/station-list? (station-list/station-list-parser station-list) (:body response))))

(defn- page-at!
  [station-list ^long timeout-ms ^String url]
  (try
    (let [response (client/request (page-request station-list timeout-ms url))]
      (if (a-page-of? station-list response)
        (:body response)
        no-page))
    (catch IOException _
      no-page)))

(def ^:private not-listed
  ::not-listed)

(defn- listings-in!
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
  [listed]
  (and (not= not-listed listed)
       (seq listed)))

(defn- listed-again
  [^clojure.lang.IPersistentMap held station-list listed]
  (if (listed-anything? listed)
    listed
    (get held station-list [])))

(defrecord OverTheWireStationCatalogue [^clojure.lang.IPersistentVector station-lists ^long timeout-ms ^clojure.lang.Atom listings]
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
  [^clojure.lang.IPersistentVector station-lists ^long timeout-ms]
  (->OverTheWireStationCatalogue station-lists timeout-ms (atom {})))
