(ns pyregence.weather-stations.partner-networks
  "Which of ECCC's partner networks files each partner station, as the
   Datamart lists them: one directory per network, one per day under it, one
   per station under that.

   Partner networks are an atom of a map from each station directory, a
   partner station's IATA id lower-cased, to the networks that file it, e.g.
   {\"1029\" #{\"bc-forestry\"}}; {} before the first refresh. The listings
   are read once a refresh, which runs daily: the MSC usage policy asks that
   directory listings not be used to find new data."
  (:require [pyregence.datatypes.moment         :as moment]
            [pyregence.weather-stations.sources :as sources]))

(defn- directories-in
  "The directories an HTML index `listing` links, e.g.
   <a href=\"bc-forestry/\">bc-forestry/</a>."
  [^String listing]
  (->> (re-seq #"href=\"([^\"/]+)/\"" listing)
       (map second)
       distinct))

(defn refresh!
  "Learn again, from the Datamart at SERVICES, which networks filed which
   station directories on `now`'s UTC day. A network whose listing cannot be
   read keeps the directories last learned for it; when the list of networks
   cannot be read, nothing changes."
  [partner-networks {:keys [eccc-datamart-uri request-timeout-ms]} now]
  (let [day          (format "%04d%02d%02d" (moment/utc-year now) (moment/utc-month now) (moment/utc-day now))
        partners-url (str eccc-datamart-uri "/" day "/WXO-DD/observations/swob-ml/partners/")
        held         @partner-networks]
    (when-let [listing (sources/fetch! request-timeout-ms partners-url)]
      (reset! partner-networks
              (reduce (fn [learned [directory network]]
                        (update learned directory (fnil conj #{}) network))
                      {}
                      (for [network   (directories-in listing)
                            directory (if-let [network-listing (sources/fetch! request-timeout-ms (str partners-url network "/" day "/"))]
                                        (directories-in network-listing)
                                        (keep (fn [[directory networks]]
                                                (when (contains? networks network) directory))
                                              held))]
                        [directory network]))))))
