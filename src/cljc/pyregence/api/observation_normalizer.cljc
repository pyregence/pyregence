(ns pyregence.api.observation-normalizer
  "Observations as the agencies publish them, made into observations PyreCast
   can take in.")

(defprotocol IObservationNormalizer
  (normalize [observation-normalizer published]
    "The observation PUBLISHED holds, PUBLISHED being a String, an observation
     exactly as an agency published it: the body of the agency's reply, such
     as a SWOB-ML XML document from dd.weather.gc.ca, a swob-realtime GeoJSON
     FeatureCollection from api.weather.gc.ca, or a GeoJSON Feature from
     api.weather.gov's /stations/{id}/observations/latest. The observation is
     an observation (pyregence.datatypes.observation) or the stand-in for
     one."))

(defn observation-normalizer?
  "Whether X answers as an observation normalizer."
  [x]
  (satisfies? IObservationNormalizer x))