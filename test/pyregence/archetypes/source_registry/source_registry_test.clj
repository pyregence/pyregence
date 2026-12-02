(ns pyregence.archetypes.source-registry.source-registry-test
  (:require [clojure.test                                   :refer [deftest is use-fixtures]]
            [pyregence.api.source                           :as source]
            [pyregence.api.source-registry                  :as source-registry]
            [pyregence.archetypes.source-registry           :as arch.source-registry]
            [pyregence.archetypes.source-registry.in-memory :as arch.source-registry.in-memory]
            [pyregence.datatypes.source-type                :as source-type]
            [pyregence.wiring                               :as wiring]))

(use-fixtures :each (fn [f]
                      (wiring/with-wiring
                        (reify
                          wiring/IWiring
                          (-source-registry [_]
                            (arch.source-registry.in-memory/SourceRegistry)))
                        (f))))

(deftest what-is-registered-under-a-source-type-is-what-it-gets-back
  (let [a-source (reify
                   source/ISource
                   (retrieve! [_ _station-id]
                     "published"))
        registry (-> (arch.source-registry/=>SourceRegistry)
                     (source-registry/register! source-type/swob-realtime a-source))]
    (is (identical? a-source
                    (source-registry/get-source registry source-type/swob-realtime)))))

(deftest a-source-registry-says-which-source-types-it-holds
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
                                 (source-registry/register! source-type/swob-ml swob-ml-source))]
    (is (= #{source-type/swob-realtime source-type/swob-ml}
           (source-registry/source-types registry)))))