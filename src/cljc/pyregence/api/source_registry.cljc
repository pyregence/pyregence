(ns pyregence.api.source-registry
  "The sources PyreCast can reach, each found by the source-type it was
   registered under.")

(defprotocol ISourceRegistry
  (register! [source-registry source-type source]
    "Make SOURCE, an ISource (pyregence.api.source), the one SOURCE-REGISTRY
     answers with for SOURCE-TYPE, a source type
     (pyregence.datatypes.source-type), and answer with SOURCE-REGISTRY, so
     registrations can be threaded.")
  (get-source [source-registry source-type]
    "The source SOURCE-REGISTRY holds for SOURCE-TYPE, a source type
     (pyregence.datatypes.source-type).")
  (get-source-group [source-registry]
    "A group with no sources in it yet, whose source-types SOURCE-REGISTRY will
     find the sources of.")
  (source-types [source-registry]
    "The source-types SOURCE-REGISTRY holds a source for, in no order."))