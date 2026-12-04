(ns pyregence.datatypes.agency
  "The weather agencies whose stations PyreCast shows, each named once, so a
   station's id can be read as the agency that issued it means it.")

(def environment-canada
  "Environment and Climate Change Canada, whose stations are known by their
   msc_id."
  ::environment-canada)

(def national-weather-service
  "The United States' National Weather Service, whose stations are known by
   their ICAO identifier."
  ::national-weather-service)