(ns pyregence.datatypes.station
  "One weather station, known by the id the agency that runs it gave it.")

(defrecord ^{:doc "The station AGENCY, an agency (pyregence.datatypes.agency),
                   knows by ID, a String, the agency's own id for the station:
                   ECCC's msc_id such as \"8102848\" or \"BC_WMB_1029\", the
                   NWS's stationIdentifier such as \"KSAC\"."}
  Station [agency ^String id])

(defn ->station
  "The station AGENCY, an agency (pyregence.datatypes.agency), knows by ID, a
   String, the agency's own id for the station: ECCC's msc_id such as
   \"8102848\" or \"BC_WMB_1029\", the NWS's stationIdentifier such as
   \"KSAC\"."
  [agency ^String id]
  (->Station agency id))

(defn station?
  "Whether X is a station."
  [x]
  (instance? Station x))

(defn id
  "The id STATION's agency knows it by, STATION being
   a station (pyregence.datatypes.station)."
  [station]
  (:id station))

(defn agency
  "The agency that runs STATION, a station (pyregence.datatypes.station)."
  [station]
  (:agency station))