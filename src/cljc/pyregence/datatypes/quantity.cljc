(ns pyregence.datatypes.quantity)

(defrecord Quantity [^Number value unit])

(defrecord NotMeasured [])

(defn ->quantity
  [^Number value unit]
  (->Quantity value unit))

(def not-measured
  (->NotMeasured))

(defn quantity?
  [x]
  (or (instance? Quantity x)
      (instance? NotMeasured x)))

(defn value
  [quantity]
  (:value quantity))

(defn unit
  [quantity]
  (:unit quantity))

(defn measured?
  [quantity]
  (instance? Quantity quantity))