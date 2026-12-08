(ns pyregence.weather-stations.panel
  "What the Weather Station Tool's panel shows for an observation PyreCast
   sent: each reading by its name, in its unit."
  (:require [clojure.string                          :as str]
            [pyregence.weather-stations.observations :as observations]))

(defn- reading-name
  "`:dew-point-temperature` is \"Dew Point Temperature\"."
  [reading]
  (->> (str/split (name reading) #"-")
       (map str/capitalize)
       (str/join " ")))

(defn- in-its-unit
  "{:value 15.1 :unit \"°C\"} is \"15.1 °C\"."
  [{:keys [value unit]}]
  (if unit
    (str value " " unit)
    (str value)))

(defn- shown-readings
  "{:air-temperature {:value 15.1 :unit \"°C\"}} is
   {\"Air Temperature\" \"15.1 °C\"}."
  [readings]
  (into {}
        (map (fn [[reading quantity]]
               [(reading-name reading) (in-its-unit quantity)]))
        readings))

(defn as-shown
  "The observation PyreCast SENT for the station with the map's `properties`, as
   the panel shows it."
  [properties {:keys [observed-at readings]}]
  {:station      (assoc (observations/weather-station->cmpt-info properties)
                        :timestamp observed-at)
   :observations (shown-readings readings)})
