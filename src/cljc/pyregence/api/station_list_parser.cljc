(ns pyregence.api.station-list-parser)

(defprotocol IStationListParser
  (station-list? [station-list-parser reply]
    "Whether REPLY is a page of the station list at all, not, say, a proxy's
     error page served with a 200.")
  (parse-station-list [station-list-parser reply]
    "The station listings in REPLY, one page of an agency's station list.")
  (next-page [station-list-parser reply]
    "The URL of the page after REPLY, or nil on the last page."))
