(ns pyregence.api.observation-normalizer
  "Observations as the agencies publish them, made into observations PyreCast
   can take in.")

(defprotocol IObservationNormalizer
  (normalize [observation-normalizer published]
    "The observation PUBLISHED holds, PUBLISHED being an observation exactly as
     an agency published it."))

(defn observation-normalizer?
  "Whether X answers as an observation normalizer."
  [x]
  (satisfies? IObservationNormalizer x))