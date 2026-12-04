(ns pyregence.api.unit-normalizer
  "Units as the agencies spell them, made into the one unit each spelling means.")

(defprotocol IUnitNormalizer
  (canonical-unit [unit-normalizer spelled]
    "The unit (pyregence.datatypes.unit) SPELLED means, SPELLED being a String,
     a unit exactly as an agency spelled it, e.g. ECCC's \"°C\" or \"km/h\",
     the NWS's WMO code \"wmoUnit:degC\" or \"wmoUnit:km_h-1\"."))

(defn unit-normalizer?
  "Whether X answers as a unit normalizer."
  [x]
  (satisfies? IUnitNormalizer x))