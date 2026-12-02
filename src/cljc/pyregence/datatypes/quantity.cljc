(ns pyregence.datatypes.quantity
  "An amount of something, in the unit it was measured in.")

(defrecord ^{:doc "VALUE, measured in UNIT."} Quantity [value unit])

(defrecord ^{:doc "Stands in for a quantity nothing measured."} NotMeasured [])

(defn ->quantity
  "VALUE, measured in UNIT."
  [value unit]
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
  "How much QUANTITY is, in its unit."
  [quantity]
  (:value quantity))

(defn unit
  "The unit QUANTITY was measured in."
  [quantity]
  (:unit quantity))

(defn measured?
  "Whether QUANTITY was measured."
  [quantity]
  (instance? Quantity quantity))