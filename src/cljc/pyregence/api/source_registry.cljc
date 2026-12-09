(ns pyregence.api.source-registry)

(defprotocol ISourceRegistry
  (register! [source-registry source-type source]
    "Register SOURCE under SOURCE-TYPE. Answers SOURCE-REGISTRY.")
  (get-source [source-registry source-type]
    "The source registered under SOURCE-TYPE.")
  (get-source-group [source-registry]
    "An empty source group drawing on SOURCE-REGISTRY.")
  (source-types [source-registry]
    "The source types SOURCE-REGISTRY holds, in no order."))