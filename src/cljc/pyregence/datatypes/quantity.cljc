(ns pyregence.datatypes.quantity
  "An amount of something, in the unit it was measured in.")

(defrecord ^{:doc "VALUE, a Number in UNIT, whole or fractional as the agency
                   published it, e.g. 15.1 or 100, measured in UNIT, a unit
                   (pyregence.datatypes.unit)."}
  Quantity [^Number value unit])

(defrecord ^{:doc "Stands in for a quantity nothing measured."} NotMeasured [])

(defn ->quantity
  "VALUE, a Number in UNIT, whole or fractional as the agency published it, e.g.
   15.1 or 100, measured in UNIT, a unit (pyregence.datatypes.unit)."
  [^Number value unit]
  (->Quantity value unit))

(def not-measured
  "Stands in for a quantity nothing measured."
  (->NotMeasured))

(defn quantity?
  "Whether X is a quantity, or stands in for one."
  [x]
  (or (instance? Quantity x)
      (instance? NotMeasured x)))

(defn value
  "How much QUANTITY, a quantity (pyregence.datatypes.quantity), is, in its
   unit."
  [quantity]
  (:value quantity))

(defn unit
  "The unit QUANTITY, a quantity (pyregence.datatypes.quantity), was
   measured in."
  [quantity]
  (:unit quantity))

(defn measured?
  "Whether QUANTITY, a quantity (pyregence.datatypes.quantity) or the
   stand-in for one, was measured."
  [quantity]
  (instance? Quantity quantity))