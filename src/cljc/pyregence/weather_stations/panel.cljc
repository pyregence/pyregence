(ns pyregence.weather-stations.panel
  "What the Weather Station Tool's panel shows for an observation PyreCast
   sent: each reading by its name, in its unit."
  (:require [clojure.string                          :as str]
            [pyregence.datatypes.unit                :as unit]
            [pyregence.weather-stations.observations :as observations]))

(defn- reading-name
  "READING as the panel names it: its words, each capitalized, so
   `:dew-point-temperature` is \"Dew Point Temperature\"."
  [reading]
  (->> (str/split (name reading) #"-")
       (map str/capitalize)
       (str/join " ")))

(def ^:private unit-symbols
  {unit/degrees-celsius            "°C"
   unit/percent                    "%"
   unit/kilometres-per-hour        "km/h"
   unit/degrees-of-arc             "°"
   unit/hectopascals               "hPa"
   unit/pascals                    "Pa"
   unit/millimetres                "mm"
   unit/centimetres                "cm"
   unit/metres                     "m"
   unit/kilograms-per-square-metre "kg/m²"})

(defn- in-its-unit
  "A reading's VALUE followed by its UNIT's symbol, or the value alone when
   the panel has no symbol for the unit."
  [{:keys [value unit]}]
  (if-let [unit-symbol (unit-symbols unit)]
    (str value " " unit-symbol)
    (str value)))

(defn- shown-readings [readings]
  (into {}
        (map (fn [[reading quantity]]
               [(reading-name reading) (in-its-unit quantity)]))
        readings))

(defn as-shown
  "The observation PyreCast SENT for the station with PROPERTIES, as the
   panel's info shows it."
  [properties {:keys [observed-at readings]}]
  {:station      (assoc (observations/weather-station->cmpt-info properties)
                        :timestamp observed-at)
   :observations (shown-readings readings)})
