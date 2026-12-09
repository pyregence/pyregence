(ns pyregence.api.station-catalogue)

(defprotocol IStationCatalogue
  (get-stations! [station-catalogue]
    "Every station listing PyreCast puts on its map.")
  (refresh-stations! [station-catalogue]
    "Read every agency's station list again. Answers false if any list could not
     be read or named no stations."))

(defn station-catalogue?
  [x]
  (satisfies? IStationCatalogue x))