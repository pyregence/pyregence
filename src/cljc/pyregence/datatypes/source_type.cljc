(ns pyregence.datatypes.source-type
  "The kinds of place an agency publishes what its stations report, each named
   once, so a source can be asked for by what it is.")

(def swob-realtime
  "Environment Canada's swob-realtime collection on api.weather.gc.ca, which
   answers in GeoJSON."
  ::swob-realtime)

(def swob-ml
  "Environment Canada's SWOB-ML files on dd.weather.gc.ca, one XML document
   per station per hour."
  ::swob-ml)

(def nws-latest-observation
  "The National Weather Service's latest observation for a station on
   api.weather.gov, which answers in GeoJSON."
  ::nws-latest-observation)