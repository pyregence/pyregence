(ns pyregence.datatypes.quantity-test
  (:require [clojure.test                 :refer [deftest is]]
            [pyregence.datatypes.quantity :as quantity]
            [pyregence.datatypes.unit     :as unit]))

(deftest can-create-quantity
  (is (quantity/quantity? (quantity/->quantity 15.1 unit/degrees-celsius))))

(deftest a-quantity-nothing-measured-is-not-measured
  (is (not (quantity/measured? quantity/not-measured))))

(deftest a-quantity-with-a-value-is-measured
  (is (quantity/measured? (quantity/->quantity 15.1 unit/degrees-celsius))))

(deftest a-quantity-has-the-value-it-was-measured-at
  (is (= 15.1 (quantity/value (quantity/->quantity 15.1 unit/degrees-celsius)))))

(deftest a-quantity-was-measured-in-its-unit
  (is (= unit/degrees-celsius (quantity/unit (quantity/->quantity 15.1 unit/degrees-celsius)))))