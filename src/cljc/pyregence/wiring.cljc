(ns pyregence.wiring
  "Which concretion answers each concept, and the one place a run says so.

   One file and not two. Splitting the protocol into `api/` and the ambient into
   `composition/` puts the arrow the wrong way round -- an archetype sits below
   composition and would have to import upward to reach it -- and leaves a
   reader two addresses for one decision."
  #?@(:clj  [(:require [pyregence.archetypes.observation-normalizer.registry :as arch.observation-normalizer.registry]
                       [pyregence.archetypes.source-registry.in-memory :as arch.source-registry.in-memory]
                       [pyregence.archetypes.unit-normalizer.registry :as arch.unit-normalizer.registry])]
      :cljs [(:require [pyregence.archetypes.directory.over-the-wire :as arch.directory.over-the-wire]
                       [pyregence.archetypes.session-activity.local-storage :as arch.session-activity.local-storage])
             (:require-macros [pyregence.wiring])]))

(defprotocol IWiring
  "Every row *is* a constructor: it builds this realization's concept and
   answers with it. A row answering with a constructor for the caller to invoke
   was tried and is worse -- every call site reads `((-directory w) a-session)`,
   and the arity a row expects is written down nowhere.

   Each row's arguments after the wiring are the concept's dependency set."
  (-directory [wiring a-session]
    "The directory answering for A-SESSION.")

  (-session-activity [wiring]
    "The activity shared by every tab in this browser session.")

  (-station-catalogue [wiring]
    "The weather stations PyreCast puts on its map. Answers with an
     IStationCatalogue (pyregence.api.station-catalogue).")

  (-station-list-parser [wiring]
    "What reads an agency's list of its stations into station listings.
     Answers with an IStationListParser (pyregence.api.station-list-parser).")

  (-observation-normalizer [wiring unit-normalizer]
    "What turns an observation, as an agency published it, into one PyreCast
     can take in, reading the units it was published in by UNIT-NORMALIZER, an
     IUnitNormalizer (pyregence.api.unit-normalizer). Answers with an
     IObservationNormalizer (pyregence.api.observation-normalizer).")

  (-unit-normalizer [wiring]
    "What turns a unit, as an agency spelled it, into the unit it means.
     Answers with an IUnitNormalizer (pyregence.api.unit-normalizer).")

  (-source-registry [wiring]
    "The sources PyreCast can reach, each found by its source-type. Answers
     with an ISourceRegistry (pyregence.api.source-registry).")

  (-partner-networks [wiring]
    "Which of ECCC's partner networks publishes each partner station's files.
     Answers with an IPartnerNetworks (pyregence.api.partner-networks).")

  (-source [wiring uri timeout-ms observation-normalizer]
    "Where an agency publishes what its stations report, reached at URI, a
     String naming the root of the agency's API, such as
     \"https://api.weather.gc.ca\" or \"https://api.weather.gov\", and waited
     on for no longer than TIMEOUT-MS, a long count of milliseconds, its
     observations read by OBSERVATION-NORMALIZER, an IObservationNormalizer
     (pyregence.api.observation-normalizer). Answers with an ISource
     (pyregence.api.source)."))

#?(:cljs
   ;; No fields: nothing is assembled here, so there is nothing to hold. Which
   ;; concretion, and that is all.
   (defrecord BrowserWiring []
     IWiring
     (-directory [_ a-session]
       (arch.directory.over-the-wire/Directory a-session))

     (-session-activity [_]
       (arch.session-activity.local-storage/SessionActivity))))

#?(:clj
   (defrecord ServerWiring []
     IWiring
     (-source-registry [_]
       (arch.source-registry.in-memory/SourceRegistry))

     (-observation-normalizer [_ unit-normalizer]
       (arch.observation-normalizer.registry/ObservationNormalizer unit-normalizer))

     (-unit-normalizer [_]
       (arch.unit-normalizer.registry/UnitNormalizer))))

(def ^:dynamic *wiring*
  "Nil outside a composition, deliberately: an archetype asked without one
   installed should say so rather than guess."
  nil)

(defn current
  "The wiring in force."
  []
  (or *wiring*
      (throw (ex-info (str "No wiring is installed. An archetype was asked for "
                           "a concretion outside any composition -- the caller "
                           "is above a composition root, or there is a second "
                           "one.")
                      {:ambient '*wiring*}))))

(defmacro with-wiring
  "Install WIRING for the duration of BODY. Named by a composition root only;
   anywhere else is a second composition root."
  [wiring & body]
  `(binding [*wiring* ~wiring] ~@body))
