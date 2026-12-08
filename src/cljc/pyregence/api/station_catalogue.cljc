(ns pyregence.api.station-catalogue
  "The weather stations PyreCast puts on its map.")

(defprotocol IStationCatalogue
  (get-stations! [station-catalogue]
    "Every station PyreCast puts on its map, each as a station listing
     (pyregence.datatypes.station-listing).")
  (refresh-stations! [station-catalogue]
    "Read again every station the agencies list, for `get-stations!` to
     answer with from now on. Answers true when every agency's list was
     read, and false when the refresh fell short: a list that could not be
     read, or named no stations, keeps the stations last read of it."))

(defn station-catalogue?
  "Whether X answers as a station catalogue."
  [x]
  (satisfies? IStationCatalogue x))