(ns pyregence.weather-stations.observations
  (:require [clojure.string :as str]))

(defn- format-string
  [allcaps]
  (->> (str/split allcaps #" ")
       (map str/lower-case)
       (map str/capitalize)
       (str/join " ")))

(defn weather-station->cmpt-info
  [{:keys [stationIdentifier msc_id name_en name]}]
  {:id (or stationIdentifier msc_id)
   :name (format-string (or name name_en))})
