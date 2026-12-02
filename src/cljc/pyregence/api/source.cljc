(ns pyregence.api.source
  "Where an agency publishes what its stations report, reached one attempt at a
   time. The edge of the system: nothing past it is ours.")

(defprotocol ISource
  (retrieve! [source station]
    "One attempt at what SOURCE publishes for STATION, a station
     (pyregence.datatypes.station), in our words: its observation, or a
     stand-in saying why there is none."))

(defn source?
  "Whether X answers as a source."
  [x]
  (satisfies? ISource x))