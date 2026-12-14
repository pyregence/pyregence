(ns pyregence.psps-zonal
  "How a PSPS zonal selection names its GeoServer column and style.")

(def ^:private model-prefixes
  "Models whose option key is not their column prefix. ADSWRF's is `a`, which is
   also the key of the Mean statistic, and `:disabled-for` matches a selected
   option by its key alone."
  {:adswrf "a"})

(defn column-name
  "The attribute holding a selection's values, e.g. `r_ws_a` for HRRR mean wind speed."
  [{:keys [model quantity statistic]}]
  (str (model-prefixes model (name model)) "_" (name quantity) "_" (name statistic)))

(defn style
  "The style request parameter for a selection. One style serves a whole quantity,
   because its color breaks do not depend on the model or statistic. `env` tells
   GeoServer which column that style reads."
  [{:keys [quantity] :as selection}]
  (str "poly-" (name quantity) "-css&env=col:" (column-name selection)))

^:rct/test
(comment
  (def hrrr-mean-wind {:model :r :quantity :ws :statistic :a})

  (column-name hrrr-mean-wind)
  ;=> "r_ws_a"

  (style hrrr-mean-wind)
  ;=> "poly-ws-css&env=col:r_ws_a"

  (column-name {:model :adswrf :quantity :ws :statistic :a})
  ;=> "a_ws_a"
  )
