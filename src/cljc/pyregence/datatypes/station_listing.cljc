(ns pyregence.datatypes.station-listing
  "One weather station as PyreCast lists it on its map: which station, what its
   agency calls it, and where it stands.")

(defrecord ^{:doc "STATION, a station (pyregence.datatypes.station), called
                   STATION-NAME, a String, by its agency, in the agency's own
                   spelling and case, e.g. \"MECHANIC SETTLEMENT\" or
                   \"Sacramento Executive Airport\", standing at LONGITUDE and
                   LATITUDE, each a Number of decimal degrees in WGS 84 as the
                   agency's GeoJSON gives them, west and south negative, e.g.
                   -65.165 and 45.693611."}
  StationListing [station
                  ^String station-name
                  ^Number longitude
                  ^Number latitude])

(defn ->station-listing
  "STATION, a station (pyregence.datatypes.station), called STATION-NAME, a
   String, by its agency, in the agency's own spelling and case, e.g. \"MECHANIC
   SETTLEMENT\" or \"Sacramento Executive Airport\", standing at LONGITUDE and
   LATITUDE, each a Number of decimal degrees in WGS 84 as the agency's GeoJSON
   gives them, west and south negative, e.g. -65.165 and 45.693611."
  [station ^String station-name ^Number longitude ^Number latitude]
  (->StationListing station station-name longitude latitude))

(defn station-listing?
  "Whether X is a station listing."
  [x]
  (instance? StationListing x))

(defn station
  "The station LISTING, a station listing
   (pyregence.datatypes.station-listing), lists."
  [listing]
  (:station listing))

(defn station-name
  "What its agency calls the station LISTING,
   a station listing (pyregence.datatypes.station-listing), lists."
  [listing]
  (:station-name listing))

(defn longitude
  "The longitude its agency gives the station LISTING,
   a station listing (pyregence.datatypes.station-listing), lists."
  [listing]
  (:longitude listing))

(defn latitude
  "The latitude its agency gives the station LISTING,
   a station listing (pyregence.datatypes.station-listing), lists."
  [listing]
  (:latitude listing))
