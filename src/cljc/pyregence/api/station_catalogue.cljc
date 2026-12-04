(ns pyregence.api.station-catalogue
  "The weather stations PyreCast puts on its map.")

(defprotocol IStationCatalogue
  (get-stations! [station-catalogue]
    "Every station PyreCast puts on its map, each as a station listing
     (pyregence.datatypes.station-listing).")
  (refresh-stations! [station-catalogue]
    "Read again every station the agencies list, for `get-stations!` to
     answer with from now on."))

(defn station-catalogue?
  "Whether X answers as a station catalogue."
  [x]
  (satisfies? IStationCatalogue x))