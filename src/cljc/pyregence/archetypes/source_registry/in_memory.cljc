(ns pyregence.archetypes.source-registry.in-memory
  (:require [pyregence.api.source           :as source]
            [pyregence.api.source-group     :as source-group]
            [pyregence.api.source-registry  :as source-registry]
            [pyregence.datatypes.observation :as observation]
            [pyregence.datatypes.strategy    :as strategy]))

(defn- observation-through
  [source-registry station source-type]
  (source/retrieve! (source-registry/get-source source-registry source-type)
                    station))

(defn- first-accepted
  [source-registry ^clojure.lang.IPersistentVector tries station]
  (or (some (fn [[source-type a-strategy]]
              (let [observation (observation-through source-registry station source-type)]
                (when (strategy/accepts? a-strategy observation)
                  observation)))
            tries)
      observation/unavailable))

(defn- group-of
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

(defrecord InMemorySourceRegistry [^clojure.lang.Atom sources]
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
  []
  (->InMemorySourceRegistry (atom {})))