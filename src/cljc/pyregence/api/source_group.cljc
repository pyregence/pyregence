(ns pyregence.api.source-group)

(defprotocol ISourceGroup
  (with-source-type [source-group source-type strategy]
    "SOURCE-GROUP, also trying the source registered under SOURCE-TYPE, after
     those already in it, under STRATEGY.")
  (source-types [source-group]
    "The source types SOURCE-GROUP tries, in order."))

(defn source-group?
  [x]
  (satisfies? ISourceGroup x))