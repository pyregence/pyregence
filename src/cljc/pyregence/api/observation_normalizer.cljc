(ns pyregence.api.observation-normalizer)

(defprotocol IObservationNormalizer
  (normalize [observation-normalizer published]
    "The observation in PUBLISHED, an agency's reply body, or a stand-in for one."))

(defn observation-normalizer?
  [x]
  (satisfies? IObservationNormalizer x))