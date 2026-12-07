(ns pyregence.wiring-test
  (:require [clojure.test                           :refer [deftest is]]
            [pyregence.api.source                   :as source]
            [pyregence.api.source-registry          :as source-registry]
            [pyregence.archetypes.source-registry   :as arch.source-registry]
            [pyregence.datatypes.source-type        :as source-type]
            [pyregence.wiring                       :as wiring]))

(deftest on-the-server-a-source-registry-gives-back-what-a-root-registered
  (wiring/with-wiring (wiring/->ServerWiring)
    (let [a-source (reify
                     source/ISource
                     (retrieve! [_ _station]
                       "published"))
          registry (-> (arch.source-registry/=>SourceRegistry)
                       (source-registry/register! source-type/swob-realtime a-source))]
      (is (identical? a-source
                      (source-registry/get-source registry source-type/swob-realtime))))))
