(ns pyregence.api.unit-normalizer)

(defprotocol IUnitNormalizer
  (canonical-unit [unit-normalizer spelled]
    "The unit SPELLED means, as an agency spelled it, e.g. \"°C\" or
     \"wmoUnit:degC\"."))

(defn unit-normalizer?
  [x]
  (satisfies? IUnitNormalizer x))