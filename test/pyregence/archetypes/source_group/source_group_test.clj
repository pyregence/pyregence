(ns pyregence.archetypes.source-group.source-group-test
  (:require [clojure.test                                   :refer [deftest is use-fixtures]]
            [pyregence.api.source                           :as source]
            [pyregence.api.source-group                     :as source-group]
            [pyregence.api.source-registry                  :as source-registry]
            [pyregence.archetypes.source-registry           :as arch.source-registry]
            [pyregence.archetypes.source-registry.in-memory :as arch.source-registry.in-memory]
            [pyregence.datatypes.agency                     :as agency]
            [pyregence.datatypes.moment                     :as moment]
            [pyregence.datatypes.observation                :as observation]
            [pyregence.datatypes.quantity                   :as quantity]
            [pyregence.datatypes.source-type                :as source-type]
            [pyregence.datatypes.station                    :as station]
            [pyregence.datatypes.strategy                   :as strategy]
            [pyregence.datatypes.unit                       :as unit]
            [pyregence.wiring                               :as wiring]))

(use-fixtures :each (fn [f]
                      (wiring/with-wiring
                        (reify
                          wiring/IWiring
                          (-source-registry [_]
                            (arch.source-registry.in-memory/SourceRegistry)))
                        (f))))

(deftest a-source-registry-hands-out-a-source-group
  (let [registry (arch.source-registry/=>SourceRegistry)]
    (is (source-group/source-group?
         (source-registry/get-source-group registry)))))

(deftest a-source-registry-hands-out-an-empty-source-group
  (let [registry (arch.source-registry/=>SourceRegistry)]
    (is (= []
           (source-group/source-types (source-registry/get-source-group registry))))))

(deftest a-source-group-says-which-source-types-it-tries-in-order
  (let [swob-realtime-source (reify
                               source/ISource
                               (retrieve! [_ _station]
                                 "published as GeoJSON"))
        swob-ml-source       (reify
                               source/ISource
                               (retrieve! [_ _station]
                                 "published as XML"))
        registry             (-> (arch.source-registry/=>SourceRegistry)
                                 (source-registry/register! source-type/swob-realtime swob-realtime-source)
                                 (source-registry/register! source-type/swob-ml swob-ml-source))
        source-group         (-> (source-registry/get-source-group registry)
                                 (source-group/with-source-type source-type/swob-ml strategy/once)
                                 (source-group/with-source-type source-type/swob-realtime strategy/once))]
    (is (= [source-type/swob-ml source-type/swob-realtime]
           (source-group/source-types source-group)))))

(deftest a-source-group-answers-with-what-its-one-source-published
  (let [swob-realtime-source (reify
                               source/ISource
                               (retrieve! [_ _station]
                                 (observation/->observation "2026-11-06T17:00:00.000Z"
                                                            {:air-temperature   (quantity/->quantity 15.1 unit/degrees-celsius)
                                                             :relative-humidity (quantity/->quantity 100 unit/percent)})))
        registry             (-> (arch.source-registry/=>SourceRegistry)
                                 (source-registry/register! source-type/swob-realtime swob-realtime-source))
        source-group         (-> (source-registry/get-source-group registry)
                                 (source-group/with-source-type source-type/swob-realtime strategy/once))
        mechanic-settlement  (station/->station agency/environment-canada "8102848")]
    (is (= (observation/->observation "2026-11-06T17:00:00.000Z"
                                      {:air-temperature   (quantity/->quantity 15.1 unit/degrees-celsius)
                                       :relative-humidity (quantity/->quantity 100 unit/percent)})
           (source/retrieve! source-group mechanic-settlement)))))

(deftest when-every-source-is-unavailable-a-source-group-answers-unavailable
  (let [unreachable-source  (reify
                              source/ISource
                              (retrieve! [_ _station]
                                observation/unavailable))
        unreadable-source   (reify
                              source/ISource
                              (retrieve! [_ _station]
                                observation/unreadable))
        registry            (-> (arch.source-registry/=>SourceRegistry)
                                (source-registry/register! source-type/swob-realtime unreachable-source)
                                (source-registry/register! source-type/swob-ml unreadable-source))
        source-group        (-> (source-registry/get-source-group registry)
                                (source-group/with-source-type source-type/swob-realtime strategy/once)
                                (source-group/with-source-type source-type/swob-ml strategy/once))
        mechanic-settlement (station/->station agency/environment-canada "8102848")]
    (is (= observation/unavailable
           (source/retrieve! source-group mechanic-settlement)))))

(deftest when-its-first-source-is-unavailable-a-source-group-answers-with-the-next
  (let [unreachable-source  (reify
                              source/ISource
                              (retrieve! [_ _station]
                                observation/unavailable))
        fallback-source     (reify
                              source/ISource
                              (retrieve! [_ _station]
                                (observation/->observation "2026-11-06T17:00:00.000Z"
                                                           {:air-temperature   (quantity/->quantity 15.1 unit/degrees-celsius)
                                                            :relative-humidity (quantity/->quantity 100 unit/percent)})))
        registry            (-> (arch.source-registry/=>SourceRegistry)
                                (source-registry/register! source-type/swob-realtime unreachable-source)
                                (source-registry/register! source-type/swob-ml fallback-source))
        source-group        (-> (source-registry/get-source-group registry)
                                (source-group/with-source-type source-type/swob-realtime strategy/once)
                                (source-group/with-source-type source-type/swob-ml strategy/once))
        mechanic-settlement (station/->station agency/environment-canada "8102848")]
    (is (= (observation/->observation "2026-11-06T17:00:00.000Z"
                                      {:air-temperature   (quantity/->quantity 15.1 unit/degrees-celsius)
                                       :relative-humidity (quantity/->quantity 100 unit/percent)})
           (source/retrieve! source-group mechanic-settlement)))))

(deftest a-source-group-passes-over-an-answer-its-source-strategy-does-not-accept
  (let [stale-source       (reify
                             source/ISource
                             (retrieve! [_ _station]
                               (observation/->observation "2026-11-03T17:00:00Z"
                                                          {:air-temperature (quantity/->quantity 9.0 unit/degrees-celsius)})))
        current-source     (reify
                             source/ISource
                             (retrieve! [_ _station]
                               (observation/->observation "2026-11-06T16:00:00Z"
                                                          {:air-temperature (quantity/->quantity 15.1 unit/degrees-celsius)})))
        registry           (-> (arch.source-registry/=>SourceRegistry)
                               (source-registry/register! source-type/swob-realtime stale-source)
                               (source-registry/register! source-type/swob-ml current-source))
        source-group       (-> (source-registry/get-source-group registry)
                               (source-group/with-source-type source-type/swob-realtime
                                 (strategy/once-if-current-at (moment/from-iso-8601 "2026-11-06T17:00:00Z")
                                                              (* 2 60 60 1000)))
                               (source-group/with-source-type source-type/swob-ml strategy/once))
        shearwater         (station/->station agency/environment-canada "8205090")]
    (is (= (observation/->observation "2026-11-06T16:00:00Z"
                                      {:air-temperature (quantity/->quantity 15.1 unit/degrees-celsius)})
           (source/retrieve! source-group shearwater)))))