(ns pyregence.archetypes.station-catalogue.in-memory
  "The station catalogue as a model held in this process, so its meaning can be
   settled, and scenarios run, without reaching Canada or the United States."
  (:require [pyregence.api.station-catalogue :as station-catalogue]))

(defrecord ^{:doc "A station catalogue listing LISTINGS."}
  InMemoryStationCatalogue [listings]
  station-catalogue/IStationCatalogue
  (get-stations! [_]
    listings)
  (refresh-stations! [_]
    nil))

(defn StationCatalogue
  "Named for the concept, as every realization's one exported constructor is."
  [listings]
  (->InMemoryStationCatalogue listings))