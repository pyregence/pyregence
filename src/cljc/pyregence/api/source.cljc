(ns pyregence.api.source)

(defprotocol ISource
  (retrieve! [source station]
    "One attempt at STATION's observation, or a stand-in saying why there is
     none."))

(defn source?
  [x]
  (satisfies? ISource x))