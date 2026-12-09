(ns pyregence.archetypes.station-catalogue.in-memory
  (:require [pyregence.api.station-catalogue :as station-catalogue]))

(defrecord InMemoryStationCatalogue [^clojure.lang.IPersistentVector listings]
  station-catalogue/IStationCatalogue
  (get-stations! [_]
    listings)
  (refresh-stations! [_]
    true))

(defn StationCatalogue
  [^clojure.lang.IPersistentVector listings]
  (->InMemoryStationCatalogue listings))