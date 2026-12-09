(ns pyregence.api.partner-networks)

(defprotocol IPartnerNetworks
  (networks-of [partner-networks station-directory]
    "The networks holding STATION-DIRECTORY as of the last refresh; #{} when
     none.")
  (refresh-networks! [partner-networks]
    "Learn again which networks hold which station directories. Answers false if
     any listing could not be read."))
