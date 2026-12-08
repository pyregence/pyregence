(ns pyregence.api.station-list-parser
  "What reads an agency's list of its stations, as the agency sends it, into
   station listings.")

(defprotocol IStationListParser
  (station-list? [station-list-parser reply]
    "Whether REPLY, a String, the body of an agency's answer to a request for
     its stations, is a page of its station list at all, as
     `parse-station-list` takes one. An error page a proxy serves in its
     place, with a 200, is not.")
  (parse-station-list [station-list-parser reply]
    "The station listings (pyregence.datatypes.station-listing) in REPLY, a
     String, the body of an agency's answer to a request for its stations: one
     page of a GeoJSON FeatureCollection, one feature per station, as
     api.weather.gc.ca's swob-stations and swob-partner-stations collections
     and api.weather.gov/stations send it.")
  (next-page [station-list-parser reply]
    "Where the agency says the page of stations after REPLY, a String, is: a
     URL String, such as
     \"https://api.weather.gc.ca/collections/swob-stations/items?offset=2&lang=en&limit=2\"
     or \"https://api.weather.gov/stations?cursor=<opaque token>\", or nil when REPLY is the
     last page. REPLY is one page of a station list, as `parse-station-list`
     takes it."))
