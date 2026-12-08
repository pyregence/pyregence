(ns pyregence.api.partner-networks
  "Which of ECCC's partner networks publishes each partner station's SWOB-ML
   files. ECCC's station lists do not say; its Datamart files each partner
   station's observations under the network that runs it.")

(defprotocol IPartnerNetworks
  (networks-of [partner-networks station-directory]
    "The networks whose files hold a directory named STATION-DIRECTORY, a
     string, as of the last refresh: usually one, none before the station is
     first seen. STATION-DIRECTORY is the directory the Datamart files a
     partner station under, its IATA id lower-cased, e.g. \"1029\"; each
     network is a Datamart partner-network directory name, e.g.
     \"bc-forestry\".")
  (refresh-networks! [partner-networks]
    "Learn again which networks hold which station directories, for
     `networks-of` to answer with from now on. Answers true when every
     listing was read, and false when the refresh fell short: a network
     whose listing could not be read keeps what was last learned of it."))
