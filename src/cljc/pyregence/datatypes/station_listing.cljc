(ns pyregence.datatypes.station-listing)

(defrecord StationListing [station
                  ^String station-name
                  ^Number longitude
                  ^Number latitude])

(defn ->station-listing
  [station ^String station-name ^Number longitude ^Number latitude]
  (->StationListing station station-name longitude latitude))

(defn station-listing?
  [x]
  (instance? StationListing x))

(defn station
  [listing]
  (:station listing))

(defn station-name
  [listing]
  (:station-name listing))

(defn longitude
  [listing]
  (:longitude listing))

(defn latitude
  [listing]
  (:latitude listing))
