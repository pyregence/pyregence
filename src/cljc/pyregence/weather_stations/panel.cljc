(ns pyregence.weather-stations.panel
  "What the Weather Station Tool's panel shows for an observation PyreCast
   sent: each reading by its name, in its unit."
  (:require [clojure.string                          :as str]
            [pyregence.datatypes.unit                :as unit]
            [pyregence.weather-stations.observations :as observations]))

(defn- reading-name
  "READING, a Keyword, as the panel names it: its words, each capitalized, so
   `:dew-point-temperature` is \"Dew Point Temperature\"."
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
  "A reading's VALUE, a Number in UNIT, whole or fractional, followed by its
   UNIT's symbol, UNIT being a unit (pyregence.datatypes.unit), or the value
   alone when the panel has no symbol for the unit. The reading is a quantity
   as the server sent it: a map of VALUE and UNIT, e.g.
   {:value 15.1 :unit unit/degrees-celsius} is \"15.1 °C\"."
  [{:keys [value unit]}]
  (if-let [unit-symbol (unit-symbols unit)]
    (str value " " unit-symbol)
    (str value)))

(defn- shown-readings
  "READINGS, a map of each reading's Keyword to its quantity as the server
   sent it, as the panel shows them, e.g. {:air-temperature {:value 15.1 :unit
   unit/degrees-celsius}} is {\"Air Temperature\" \"15.1 °C\"}."
  [^clojure.lang.IPersistentMap readings]
  (into {}
        (map (fn [[reading quantity]]
               [(reading-name reading) (in-its-unit quantity)]))
        readings))

(defn as-shown
  "The observation PyreCast SENT for the station with PROPERTIES, as the
   panel's info shows it. PROPERTIES is a map, the station's feature
   properties as the map gave them to the page, keyword keys; read here: the
   id under :msc_id (ECCC, e.g. \"8102848\") or :stationIdentifier (NWS,
   e.g. \"KSAC\"), and the name under :name_en (ECCC, e.g. \"MECHANIC
   SETTLEMENT\") or :name (NWS). SENT is a map of the observation's
   OBSERVED-AT, a String in ISO 8601 as the agency wrote it, e.g.
   \"2026-11-06T17:00:00.000Z\", and its READINGS, as `shown-readings`
   takes them."
  [^clojure.lang.IPersistentMap properties {:keys [observed-at readings]}]
  {:station      (assoc (observations/weather-station->cmpt-info properties)
                        :timestamp observed-at)
   :observations (shown-readings readings)})
