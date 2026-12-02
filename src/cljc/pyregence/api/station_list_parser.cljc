(ns pyregence.api.station-list-parser
  "What reads an agency's list of its stations, as the agency sends it, into
   station listings.")

(defprotocol IStationListParser
  (parse-station-list [station-list-parser reply]
    "The station listings in REPLY, the body of an agency's answer to a request
     for its stations.")
  (next-page [station-list-parser reply]
    "Where the agency says the page of stations after REPLY is."))
