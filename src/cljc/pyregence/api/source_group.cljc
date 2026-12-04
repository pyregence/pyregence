(ns pyregence.api.source-group
  "Sources tried in turn, answering as though they were one.")

(defprotocol ISourceGroup
  (with-source-type [source-group source-type strategy]
    "SOURCE-GROUP, with the source registered under SOURCE-TYPE, a source type
     (pyregence.datatypes.source-type), tried after those already in it, as
     persistently as STRATEGY, a strategy (pyregence.datatypes.strategy),
     says.")
  (source-types [source-group]
    "The source-types SOURCE-GROUP tries, in the order it tries them."))

(defn source-group?
  "Whether X answers as a source group."
  [x]
  (satisfies? ISourceGroup x))