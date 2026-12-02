(ns pyregence.api.unit-normalizer
  "Units as the agencies spell them, made into the one unit each spelling means.")

(defprotocol IUnitNormalizer
  (canonical-unit [unit-normalizer spelled]
    "The unit SPELLED means, SPELLED being a unit exactly as an agency spelled it."))

(defn unit-normalizer?
  "Whether X answers as a unit normalizer."
  [x]
  (satisfies? IUnitNormalizer x))