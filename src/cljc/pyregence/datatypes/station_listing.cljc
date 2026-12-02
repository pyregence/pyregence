(ns pyregence.datatypes.station-listing
  "One weather station as PyreCast lists it on its map: which station, what its
   agency calls it, and where it stands.")

(defrecord ^{:doc "STATION, called STATION-NAME by its agency, standing at LONGITUDE and LATITUDE."}
  StationListing [station station-name longitude latitude])

(defn ->station-listing
  "STATION, called STATION-NAME by its agency, standing at LONGITUDE and LATITUDE."
  [station station-name longitude latitude]
  (->StationListing station station-name longitude latitude))

(defn station-listing?
  "Whether X is a station listing."
  [x]
  (instance? StationListing x))

(defn station
  "The station LISTING lists."
  [listing]
  (:station listing))

(defn station-name
  "What its agency calls the station LISTING lists."
  [listing]
  (:station-name listing))

(defn longitude
  "The longitude its agency gives the station LISTING lists."
  [listing]
  (:longitude listing))

(defn latitude
  "The latitude its agency gives the station LISTING lists."
  [listing]
  (:latitude listing))
