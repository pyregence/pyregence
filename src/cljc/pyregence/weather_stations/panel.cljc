(ns pyregence.weather-stations.panel
  (:require [clojure.string                          :as str]
            [pyregence.datatypes.unit                :as unit]
            [pyregence.weather-stations.observations :as observations]))

(defn- reading-name
  [^clojure.lang.Keyword reading]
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
  [{:keys [value unit]}]
  (if-let [unit-symbol (unit-symbols unit)]
    (str value " " unit-symbol)
    (str value)))

(defn- shown-readings
  [^clojure.lang.IPersistentMap readings]
  (into {}
        (map (fn [[reading quantity]]
               [(reading-name reading) (in-its-unit quantity)]))
        readings))

(defn as-shown
  [^clojure.lang.IPersistentMap properties {:keys [observed-at readings]}]
  {:station      (assoc (observations/weather-station->cmpt-info properties)
                        :timestamp observed-at)
   :observations (shown-readings readings)})
