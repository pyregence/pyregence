(ns pyregence.api.partner-networks
  "Which of ECCC's partner networks publishes each partner station's SWOB-ML
   files. ECCC's station lists do not say; its Datamart files each partner
   station's observations under the network that runs it.")

(defprotocol IPartnerNetworks
  (networks-of [partner-networks station-directory]
    "The networks whose files hold a directory named STATION-DIRECTORY, as of
     the last refresh: usually one, none before the station is first seen.")
  (refresh-networks! [partner-networks]
    "Learn again which networks hold which station directories, for
     `networks-of` to answer with from now on."))
