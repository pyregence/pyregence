(ns pyregence.archetypes.source-registry.in-memory
  "A source registry held in this process."
  (:require [pyregence.api.source           :as source]
            [pyregence.api.source-group     :as source-group]
            [pyregence.api.source-registry  :as source-registry]
            [pyregence.datatypes.observation :as observation]
            [pyregence.datatypes.strategy    :as strategy]))

(defn- observation-through
  "What the source SOURCE-REGISTRY, an ISourceRegistry, holds under
   SOURCE-TYPE, a source type (pyregence.datatypes.source-type), reports for
   STATION, a station (pyregence.datatypes.station)."
  [source-registry station source-type]
  (source/retrieve! (source-registry/get-source source-registry source-type)
                    station))

(defn- first-accepted
  "The first observation STATION's sources, tried in TRIES order, report that
   its source's strategy accepts; unavailable when none does. Stops at the
   first, so no later source is asked. STATION is a station
   (pyregence.datatypes.station), and its sources are found in
   SOURCE-REGISTRY, an ISourceRegistry.

   tries  [source-type strategy] pairs, each a source type
          (pyregence.datatypes.source-type) and a strategy
          (pyregence.datatypes.strategy)"
  [source-registry ^clojure.lang.IPersistentVector tries station]
  (or (some (fn [[source-type a-strategy]]
              (let [observation (observation-through source-registry station source-type)]
                (when (strategy/accepts? a-strategy observation)
                  observation)))
            tries)
      observation/unavailable))

(defn- group-of
  "The sources SOURCE-REGISTRY, an ISourceRegistry, holds under the
   source-types in TRIES, tried in that order, each as its strategy says, and
   answering as though they were one.

   tries  [source-type strategy] pairs, each a source type
          (pyregence.datatypes.source-type) and a strategy
          (pyregence.datatypes.strategy)"
  [source-registry ^clojure.lang.IPersistentVector tries]
  (reify
    source-group/ISourceGroup
    (with-source-type [_ source-type a-strategy]
      (group-of source-registry (conj tries [source-type a-strategy])))
    (source-types [_]
      (mapv first tries))
    source/ISource
    (retrieve! [_ station]
      (first-accepted source-registry tries station))))

(defrecord ^{:doc "A source registry holding each source-type's source in SOURCES, an atom of a map from source type (pyregence.datatypes.source-type) to ISource."}
  InMemorySourceRegistry [^clojure.lang.Atom sources]
  source-registry/ISourceRegistry
  (register! [this source-type source]
    (swap! sources assoc source-type source)
    this)
  (get-source [_ source-type]
    (get @sources source-type))
  (get-source-group [this]
    (group-of this []))
  (source-types [_]
    (set (keys @sources))))

(defn SourceRegistry
  "Named for the concept, as every realization's one exported constructor is."
  []
  (->InMemorySourceRegistry (atom {})))