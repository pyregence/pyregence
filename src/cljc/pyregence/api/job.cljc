(ns pyregence.api.job
  "Work PyreCast does on its own behalf, for as long as it runs."
  (:refer-clojure :exclude [run!]))

(defprotocol IJob
  (run! [job]
    "Start JOB's work. It goes on, on its own schedule, until stop!.")
  (stop! [job]
    "End JOB's work."))
