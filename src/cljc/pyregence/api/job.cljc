(ns pyregence.api.job
  (:refer-clojure :exclude [run!]))

(defprotocol IJob
  (run! [job]
    "Start the job; it runs on its own schedule until `stop!`.")
  (stop! [job]
    "Stop the job."))
