(ns pyregence.pages.near-term-forecast
  (:require
   [cljs.core.async.interop                                                   :refer-macros [<p!]]
   [clojure.core.async                                                        :refer [<! go]]
   [clojure.edn                                                               :as edn]
   [clojure.set                                                               :as set]
   [clojure.spec.alpha                                                        :as s]
   [clojure.string                                                            :as str]
   [cognitect.transit                                                         :as t]
   [herb.core                                                                 :refer [<class]]
   [pyregence.analytics                                                       :refer [gtag]]
   [pyregence.api.directory                                                   :as directory]
   [pyregence.datatypes.organizations                                         :as organizations]
   [pyregence.datatypes.session                                               :as session]
   [pyregence.datatypes.viewer                                                :as viewer]
   [pyregence.components.map-controls.camera-tool                             :refer [camera-tool]]
   [pyregence.components.map-controls.weather-station-observation-latest-tool :as weather-obs]
   [pyregence.components.map-controls.collapsible-panel                       :refer [collapsible-panel]]
   [pyregence.components.map-controls.information-tool                        :refer [information-tool]]
   [pyregence.components.map-controls.legend-box                              :refer [legend-box]]
   [pyregence.components.map-controls.match-drop-tool                         :refer [match-drop-tool refresh-fire-names!]]
   [pyregence.components.map-controls.measure-tool                            :refer [measure-tool]]
   [pyregence.components.map-controls.mouse-lng-lat                           :refer [mouse-lng-lat]]
   [pyregence.components.map-controls.scale-bar                               :refer [scale-bar]]
   [pyregence.components.map-controls.time-slider                             :refer [time-slider]]
   [pyregence.components.map-controls.tool-bar                                :refer [tool-bar]]
   [pyregence.components.map-controls.zoom-bar                                :refer [zoom-bar]]
   [pyregence.components.mapbox                                               :as mb]
   [pyregence.components.messaging                                            :refer [message-box-modal
                                                                                      toast-message!]]
   [pyregence.components.nav-bar                                              :refer [nav-bar]]
   [pyregence.components.popups                                               :refer [fire-popup]]
   [pyregence.components.svg-icons                                            :as svg]
   [pyregence.config                                                          :as c]
   [pyregence.state                                                           :as !]
   [pyregence.styles                                                          :as $]
   [pyregence.utils.async-utils                                               :as u-async]
   [pyregence.utils.browser-utils                                             :as u-browser]
   [pyregence.utils.data-utils                                                :as u-data]
   [pyregence.utils.misc-utils                                                :as u-misc]
   [pyregence.utils.number-utils                                              :as u-num]
   [pyregence.utils.time-utils                                                :as u-time]
   [react                                                                     :as react]
   [reagent.core                                                              :as r]
   [reagent.dom.server                                                        :as rs]))

;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;
;; Spec
;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;

(s/def ::clear-point?  boolean?)
(s/def ::filter        string?)
(s/def ::filter-set    set?)
(s/def ::geoserver-key keyword?)
(s/def ::opt-label     string?)
(s/def ::units         string?)
(s/def ::z-index       int?)
(s/def ::layer-config  (s/keys :req-un [::opt-label (or ::filter ::filter-set)]
                               :opt-un [::clear-point? ::geoserver-key ::units ::z-index]))
(s/def ::layer-path    (s/and (s/coll-of keyword? :kind vector? :min-count 2)
                              (s/cat :forecast #{:fuels :fire-weather :fire-risk :active-fire :psps-zonal}
                                     :second   #(or (= % :params)
                                                    (= % :underlays))
                                     :etc      (s/+ keyword?))))

;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;
;; State
;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;

(def ^:private roles-who-can-see-admin-btn #{"super_admin" "organization_admin"})

;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;
;; Helper Functions
;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;

(defn- get-forecast-opt [key-name]
  (get-in @!/capabilities [@!/*forecast key-name]))

(defn- current-layer []
  (if (= (count @!/param-layers) 1)
    (first @!/param-layers)
    (get @!/param-layers @!/*layer-idx)))

(defn- get-current-layer-name []
  (:layer (current-layer) ""))

(defn- get-current-layer-time []
  (when-let [times (:times (current-layer))]
    (when (and (seq times) (< @!/*layer-idx (count times)))
      (nth times @!/*layer-idx))))

(defn- layer-at-idx [idx]
  (if (= (count @!/param-layers) 1)
    (first @!/param-layers)
    (get @!/param-layers idx)))

(defn- get-layer-time-for-idx [idx]
  (when-let [layer (layer-at-idx idx)]
    (when-let [times (:times layer)]
      (when (and (seq times) (< idx (count times)))
        (nth times idx)))))

(defn- get-layer-name-for-idx [idx]
  (:layer (layer-at-idx idx) ""))

(defn- hours-since-init
  "Hours since model init, matching the `:hour` capabilities.clj stamps on
   non-mosaic layers. Vega plots this as a quantitative axis, so it has to stay
   numeric."
  [model-init layer-time]
  (/ (- (.getTime (u-time/js-date-from-string layer-time))
        (.getTime (u-time/js-date-from-string (str model-init "0000"))))
     1000.0 60 60))

(defn- get-current-layer-hour []
  (if-let [current-layer-time (get-current-layer-time)]
    (hours-since-init (:model-init (current-layer)) current-layer-time)
    (:hour (current-layer) 0)))

(defn- get-current-layer-full-time []
  (if-let [sim-time (or (get-current-layer-time)
                        (:sim-time (current-layer)))]
    (u-time/date-string->iso-string sim-time @!/show-utc?)
    ""))

(defn- get-current-layer-extent []
  (let [current-extent (:extent (current-layer))]
    (cond
      (= current-extent ["0.0" "0.0" "-1.0" "-1.0"]) c/california-extent
      (seq current-extent) current-extent
      :else c/california-extent)))

(defn- get-current-layer-group []
  (:layer-group (current-layer) ""))

(defn- get-current-layer-key [key-name]
  (->> (get-forecast-opt :params)
       (map (fn [[key {:keys [options]}]]
              (get-in options [(get-in @!/*params [@!/*forecast key]) key-name])))
       (remove nil?)
       (first)))

(defn- get-current-option-key
  "Retreive the value for a particular parameter's option."
  [param-key option-key key-name]
  (get-in (get-forecast-opt :params) [param-key :options option-key key-name]))

(defn- get-options-key [key-name]
  (some #(get % key-name)
        (vals (get-forecast-opt :params))))

;; TODO, can we make this the default everywhere?
(defn- get-any-level-key
  "Gets the first non-nil value of a given key starting from the bottom level in
   a forecast in `config.cljs` and going to the top. Allows for bottom level keys
   to override a default top level key (such as for `:time-slider?`)."
  [key-name]
  (first (filter some?
                 [(get-current-layer-key key-name)
                  (get-options-key       key-name)
                  (get-forecast-opt      key-name)])))

(defn- get-psps-layer-style
  "Returns the name of the CSS style for a PSPS layer."
  []
  (when (= @!/*forecast :psps-zonal)
    (str "poly-"
         (name (get-in @!/*params [:psps-zonal :model]))
         "-"
         (name (get-in @!/*params [:psps-zonal :quantity]))
         "-"
         (name (get-in @!/*params [:psps-zonal :statistic]))
         "-css")))

(defn- fire-weather-metric-model?
  "Is a metric weather model currently selected on the Weather tab?"
  []
  (and (= @!/*forecast :fire-weather) (c/metric-weather-model?)))

(defn- get-metric-weather-style
  "Returns the name of the metric style for the selected weather layer, or nil.

   The default band styles bake imperial breaks and labels into the SLD, so a model
   publishing metric data (see `c/metric-weather-models`) renders against the wrong
   scale with a legend to match. Naming a metric style here fixes both at once: the
   same name is sent as `&STYLE=` on the tile and the GetLegendGraphic requests.

   Returns nil for bands that read the same either way (relative humidity, wind
   direction), which lets GeoServer fall back to the layer's default style.

   Gated behind the :metric-weather-styles feature flag because the metric SLDs live
   on the GeoServer: asking for one that hasn't been published yet fails the tile
   request, so the flag stays off until they are deployed."
  []
  (when (and (fire-weather-metric-model?)
             (c/feature-enabled? :metric-weather-styles))
    (get-current-layer-key :style-metric)))

(defn- get-layer-style
  "Returns the GeoServer style to request for the current layer, or nil to let
   GeoServer use the layer's default. PSPS layers pick a per-quantity style; weather
   layers from a metric model pick a metric style."
  []
  (or (get-psps-layer-style)
      (get-metric-weather-style)))

(defn- get-current-layer-units
  "Returns the unit label for the current layer.

   Point info reads the raw raster value, so a metric model's numbers are metric
   whether or not a metric style exists to colour them. The label follows the data
   rather than the styling, and so is deliberately not behind the
   :metric-weather-styles flag; bands that read the same either way have no
   :units-metric and fall back to :units."
  []
  (or (when (fire-weather-metric-model?)
        (get-current-layer-key :units-metric))
      (get-current-layer-key :units)))

(defn- get-animation-layer-info
  "Returns layer information needed for animation."
  []
  {:geoserver-key (get-any-level-key :geoserver-key)
   :style        (get-layer-style)})

(defn- get-psps-column-name
  "Returns the name of the point info column for a PSPS layer."
  []
  (when (= @!/*forecast :psps-zonal)
    (str (name (get-in @!/*params [:psps-zonal :model]))
         "_"
         (name (get-in @!/*params [:psps-zonal :quantity]))
         "_"
         (name (get-in @!/*params [:psps-zonal :statistic])))))

(defn- utc-time->opt-label
  [utc-time]
  (u-time/date-string->iso-string
   utc-time
   (or (get-in @!/capabilities [@!/*forecast :always-utc?])
       @!/show-utc?)))

;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;
;; Data Processing Functions
;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;

(defn- process-model-times!
  "Updates the necessary atoms based on the given model-times. This updates the
   :model-init values for each tab in config.cljs that are initially set to 'Loading...'"
  [model-times]
  (let [processed-times (into (u-data/reverse-sorted-map)
                              (map (fn [utc-time]
                                     [(keyword utc-time)
                                      {:opt-label (utc-time->opt-label utc-time)
                                       :utc-time  utc-time ; TODO is utc-time redundant?
                                       :filter    utc-time}])
                                   model-times))]
    (reset! !/processed-params
            (assoc-in (get-forecast-opt :params)
                      [:model-init :options]
                      processed-times))
    (swap! !/*params assoc-in [@!/*forecast :model-init]
           (or (when (processed-times @!/*last-start-time) @!/*last-start-time)
               (ffirst processed-times)))))

(defn- get-layers! [get-model-times?]
  (go
    (when @!/animate?
      (reset! !/animate? false))
    (mb/reset-animation!)
    (reset! !/layers-ready? false)

    (let [params       (dissoc (get @!/*params @!/*forecast) (when get-model-times? :model-init))
          ;; Check for the presence of an :exclusive-filter-set
          exclusive-filter-set (->> @!/processed-params
                                    (keep (fn [[k {:keys [options]}]]
                                            (:exclusive-filter-set (get options (params k)))))
                                    (apply set/union #{}))
          ;; Merges all non top-level filter-sets and filters into one set
          merged-filters       (->> @!/processed-params
                                    (map (fn [[key {:keys [options]}]]
                                           (let [option (get options (params key))]
                                             (cond
                                               (:filter-set option) (:filter-set option)
                                               (:filter option)     #{(:filter option)}
                                               :else                #{}))))
                                    (apply set/union #{}))
          ;; Default to exclusive-filter-set and ignore all other filters/filter-sets
          selected-set         (if (seq exclusive-filter-set)
                                 exclusive-filter-set
                                 ;; If here's a top level filter we need to include it
                                 (if-let [top (get-forecast-opt :filter)]
                                   (conj merged-filters top)
                                   merged-filters))
          {:keys [layers model-times]} (t/read (t/reader :json)
                                               (:body (<! (u-async/call-clj-async! "get-layers"
                                                                                   (get-any-level-key :geoserver-key)
                                                                                   (pr-str selected-set)))))]
      (when model-times (process-model-times! model-times))
      (reset! !/param-layers layers)
      (swap! !/*layer-idx #(max 0 (min % (- (count (or (:times (first @!/param-layers)) @!/param-layers)) 1))))
      (when-not (= (:type (current-layer)) "active-fires") (mb/remove-layer! "fire-active-background"))
      (cond
        (and
         (= :active-fire @!/*forecast)
         (zero? @!/active-fire-count))
        (toast-message! "There are currently no active fire forecasts in the system.")

        ;; Not when the session ended. Then the parameters are not the reason there
        ;; is nothing here, and saying they are is what sent an organization looking
        ;; for its missing data (PYR1-1623). call-clj-async! has already said what
        ;; actually happened.
        (and (not (seq @!/param-layers))
             (not @!/session-ended?))
        (toast-message! "There are no layers available for the selected parameters. Please try another combination.")))))

(defn- create-share-link
  "Generates a link with forecast and parameters encoded in a URL"
  []
  (let [center          (mb/get-center)
        zoom            (get (mb/get-zoom-info) 0)
        selected-params (get @!/*params @!/*forecast)
        page-params     (merge selected-params
                               center
                               {:forecast  @!/*forecast
                                :layer-idx @!/*layer-idx
                                :zoom      zoom})]
    (->> page-params
         (map (fn [[k v]] (cond
                            (keyword? v)
                            (str (name k) "=" (name v))

                            (or (string? v) (number? v))
                            (str (name k) "=" v))))
         (str/join "&")
         (str js/location.origin js/location.pathname "?"))))

(defn- wms-request-headers
  "`accept` has to line up with the INFO_FORMAT in the URL. It stays broad enough
   to cover an XML ServiceExceptionReport, which is how GeoServer reports a
   failure even when it answers 200."
  ([basic-auth] (wms-request-headers basic-auth "application/json, text/xml"))
  ([basic-auth accept]
   (cond-> {"Accept"       accept
            "Content-Type" "application/json"}
     basic-auth (assoc "Authorization" (str "Basic " (js/window.btoa basic-auth))))))

(defn- fetch-text
  "Asynchronously fetches url and hands back the raw response body. Returns a
   channel containing the body, or nil when the request failed."
  [url basic-auth accept]
  (u-async/fetch-and-process url
                             {:method  "get"
                              :headers (wms-request-headers basic-auth accept)}
                             (fn [response] (.text response))))

(defn- get-data
  "Asynchronously fetches the JSON or XML resource at url. Returns a
   channel containing the result of calling process-fn on the response
   or nil if an error occurred. Takes in a loading-atom which should be true when
   passed in. The loading-atom is set to false after the resource has been fetched."
  [process-fn url & {:keys [loading-atom basic-auth]}]
  (go
    (<! (u-async/fetch-and-process url
                                   {:method  "get"
                                    :headers (wms-request-headers basic-auth)}
                                   process-fn))
    (when loading-atom
      (reset! loading-atom false))))

(defn- wrap-wms-errors [type response success-fn]
  (go
    (let [json-res (<p! (.json response))]
      (if-let [exceptions (u-misc/try-js-aget json-res "exceptions")]
        (do
          (println exceptions)
          (toast-message! (str "Error retrieving " type ". See console for more details.")))
        (success-fn json-res)))))

;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;
;; Legend Functions
;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;

(defn- process-vector-layer-legend
  "Parses the JSON data from GetLegendGraphic from a vector layer."
  [rules polygon-layer?]
  (as-> rules %
    (js->clj %)
    (map (fn [rule]
           (let [label (get rule "title")]
             (if (= label "nolegend")
               nil ; We don't add any nolegend values to the legend, those values are just there to add extra colors to the actual layer when previewing it on Pyrecast
               {"label"    label
                "quantity" (if (= label "nodata")
                             "-9999" ; FIXME: if we end up having different nodata values later on, we will need to do regex on the "filter" key from the returned JSON
                             label)
                "color"    (if polygon-layer?
                             (get-in rule ["symbolizers" 0 "Polygon" "fill"])
                             (get-in rule ["symbolizers" 0 "Line" "stroke"]))
                "opacity"  "1.0"})))
         %)
    (filter identity %)))

(defn- process-raster-colormap-legend
  "Parses the JSON data from GetLegendGraphic from a layer using raster colormap styling."
  [rules]
  (as-> rules %
    (u-misc/try-js-aget % 0 "symbolizers" 0 "Raster" "colormap" "entries")
    (js->clj %)))

(defn- process-legend!
  "Populates the legend-list atom with the result of the request from GetLegendGraphic.
   Also populates the no-data-quantities atom with all quantities associated
   with `nodata` points."
  [json-res]
  (let [rules (u-misc/try-js-aget json-res "Legend" 0 "rules")]
    (!/set-state-legend-list! (as-> rules %
                                (cond
                                  (u-misc/try-js-aget % 0 "symbolizers" 0 "Raster")
                                  (process-raster-colormap-legend %)

                                  (u-misc/try-js-aget % 0 "symbolizers" 0 "Polygon")
                                  (process-vector-layer-legend % true)

                                  (u-misc/try-js-aget % 0 "symbolizers" 0 "Line")
                                  (process-vector-layer-legend % false)

                                  :else (process-raster-colormap-legend %))
                                (remove (fn [leg] (nil? (get leg "label"))) %)
                                (doall %)))))

(def ^:private shared-weather-layer-ids
  "Layer ids every PSPS company can access: the Euro (`ecmwf`) forecast and the NFDRS
   and CFFDRS weather layers. They aren't utility-specific, so any PSPS org's GeoServer
   credentials will authenticate them."
  #{"ecmwf" "nfdrs-constant" "nfdrs-variable" "cffdrs"})

(def ^:private forecast->credential-keypath
  "For each forecast type, the path into `@!/*params` holding the selected layer's
   org/model id (a utility `org-unique-id`, or a shared-weather model like `ecmwf`).
   `:only-underlays` flags tabs with no utility-specific layers. A forecast absent
   from this map doesn't require GeoServer credentials."
  {:fuels        :only-underlays
   :fire-weather [:fire-weather :model]
   :fire-risk    [:fire-risk :pattern]
   :active-fire  :only-underlays
   :psps-zonal   [:psps-zonal :utility]})

(defn- selected-layer-cred-match
  "Describes how to resolve GeoServer credentials for the currently selected
   layer, as a map:

     {:match :any}             shared weather layers -- any PSPS org's creds work
     {:match :underlay}        tabs exposing only underlays -- match via the optional layer
     {:match :org, :org-unique-id id} a utility-specific layer -- match that org (or its underlay)

   Returns nil when the current forecast needs no GeoServer credentials. Strips the
   `-planning` suffix used by utility fire-risk-planning keys.

   TODO we shouldn't force the layer_path key to equal org-unique-id from the DB; we
   should encode the org-unique-id in the layer_config itself."
  []
  (when-some [keypath (forecast->credential-keypath @!/*forecast)]
    (if (= keypath :only-underlays)
      {:match :underlay}
      ;; nil when the param isn't populated yet (e.g. tiles requested before
      ;; process-capabilities! sets @!/*params) -> resolves to no credentials.
      (when-some [layer-id (some-> (get-in @!/*params keypath)
                                   name
                                   (str/replace #"-planning$" ""))]
        (if (shared-weather-layer-ids layer-id)
          {:match :any}
          {:match :org :org-unique-id layer-id})))))

(defn- get-current-layer-geoserver-credentials
  "Returns the GeoServer credentials a PSPS user should send for the currently
   selected layer, or nil when the user belongs to no PSPS org or the layer needs no
   credentials.

   Credentials are resolved by matching the layer's org-unique-id against the user's
   PSPS orgs in `@!/user-psps-orgs-list`. This assumes the layer's org key is exactly
   the `org-unique-id` from the organizations DB table. Super_admins can resolve
   credentials from *all* orgs.

   Edge case: the Euro/NFDRS weather layers are shared across every PSPS company."
  []
  (let [mine                       @!/user-psps-orgs-list
        optional-layer             @!/most-recent-optional-layer
        served-by-the-optional-layer  (organizations/backed-by
                                       mine (or (:filter-set optional-layer) #{}))
        {:keys [match org-unique-id]} (selected-layer-cred-match)]
    (when (organizations/any? mine)
      (case match
        ;; Shared weather layers aren't utility-specific, so any org's creds work.
        :any      (organizations/a-credential mine)
        ;; Underlay-only tabs (fuels/active-fire): match via the optional layer.
        :underlay (organizations/a-credential served-by-the-optional-layer)
        ;; Utility-specific layer: match the org directly, or via its optional
        ;; layer. Only one org can match since each id is unique.
        :org      (or (organizations/credential-for mine org-unique-id)
                      (organizations/a-credential served-by-the-optional-layer))
        nil))))

(comment
  ;; Worked examples for the GeoServer-credential resolution above. These read the
  ;; global state atoms, so evaluate them one-by-one in a figwheel cljs REPL (they
  ;; aren't run by `bb test`, which is JVM-only and can't load this namespace).

  ;; --- Pure lookups -------------------------------------------------------------

  ;; Shared (non-utility) weather layers: every PSPS company has access.
  (shared-weather-layer-ids "ecmwf")           ;=> "ecmwf"
  (shared-weather-layer-ids "nfdrs-variable")  ;=> "nfdrs-variable"
  (shared-weather-layer-ids "pge")             ;=> nil

  ;; Forecast -> where the selected layer's org-unique-id lives in @!/*params.
  (forecast->credential-keypath :fire-weather) ;=> [:fire-weather :model]
  (forecast->credential-keypath :fuels)        ;=> :only-underlays
  (forecast->credential-keypath :not-a-tab)    ;=> nil  ; unlisted -> needs no creds

  ;; --- selected-layer-cred-match (reads @!/*forecast + @!/*params) --------------

  ;; A utility layer id -> match that org.
  (do (reset! !/*forecast :fire-risk)
      (reset! !/*params   {:fire-risk {:pattern :pge}})
      (selected-layer-cred-match))             ;=> {:match :org, :org-unique-id "pge"}

  ;; The "-planning" suffix is normalized away ("pge-planning" -> "pge").
  (do (reset! !/*forecast :fire-risk)
      (reset! !/*params   {:fire-risk {:pattern :pge-planning}})
      (selected-layer-cred-match))             ;=> {:match :org, :org-unique-id "pge"}

  ;; A shared (non-utility) weather layer -> any org's creds work.
  (do (reset! !/*forecast :fire-weather)
      (reset! !/*params   {:fire-weather {:model :ecmwf}})
      (selected-layer-cred-match))             ;=> {:match :any}

  ;; Tabs without utility-specific layers -> match via the optional layer.
  (do (reset! !/*forecast :fuels)
      (selected-layer-cred-match))             ;=> {:match :underlay}

  ;; Param not populated yet (e.g. tiles requested before process-capabilities!
  ;; sets @!/*params) -> nil, so no creds resolve instead of throwing on (name nil).
  (do (reset! !/*forecast :fire-weather)
      (reset! !/*params   {})
      (selected-layer-cred-match))             ;=> nil

  ;; --- get-current-layer-geoserver-credentials (end-to-end) ---------------------

  (def sample-orgs [{:org-unique-id "pge" :geoserver-credentials "pge-creds"}
                    {:org-unique-id "sce" :geoserver-credentials "sce-creds"}])

  ;; Shared weather layer: not utility-specific, so the first org's creds are used.
  (do (reset! !/user-psps-orgs-list sample-orgs)
      (reset! !/most-recent-optional-layer {})
      (reset! !/*forecast :fire-weather)
      (reset! !/*params   {:fire-weather {:model :ecmwf}})
      (get-current-layer-geoserver-credentials)) ;=> "pge-creds"

  ;; Utility-specific layer: matches that exact org by :org-unique-id.
  (do (reset! !/user-psps-orgs-list sample-orgs)
      (reset! !/most-recent-optional-layer {})
      (reset! !/*forecast :fire-risk)
      (reset! !/*params   {:fire-risk {:pattern :sce}})
      (get-current-layer-geoserver-credentials)) ;=> "sce-creds"

  ;; No matching org (and no optional layer) -> nil credentials.
  (do (reset! !/user-psps-orgs-list sample-orgs)
      (reset! !/most-recent-optional-layer {})
      (reset! !/*forecast :fire-risk)
      (reset! !/*params   {:fire-risk {:pattern :some-other-utility}})
      (get-current-layer-geoserver-credentials)) ;=> nil

  ;; Selected layer's param not populated yet -> nil credentials (no NPE); the
  ;; caller (mapbox transformRequest) then sends the tile with no auth header.
  (do (reset! !/user-psps-orgs-list sample-orgs)
      (reset! !/most-recent-optional-layer {})
      (reset! !/*forecast :fire-weather)
      (reset! !/*params   {})
      (get-current-layer-geoserver-credentials)) ;=> nil
  )

;; Use <! for synchronous behavior or leave it off for asynchronous behavior.
(defn- get-legend!
  "Makes a call to GetLegendGraphic and passes the resulting JSON to process-legend!"
  [layer]
  (when (u-data/has-data? layer)
    (get-data #(wrap-wms-errors "legend" % process-legend!)
              (c/legend-url layer
                            (get-any-level-key :geoserver-key)
                            (get-layer-style))
              :basic-auth (when (c/utility-geoserver-keys (get-any-level-key :geoserver-key))
                            (get-current-layer-geoserver-credentials)))))

;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;
;; Point Information Functions
;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;

(defn- feature-band
  "Return the band value in one GetFeatureInfo feature's JS `properties`.

  Without `column`, read `val`: vector layers can carry other columns before
  it (some risk layers send `source_fid` and `assigned_cases`). A raster
  has no `val` and answers with its only band. With `column`, read that
  column, as PSPS zonal layers answer with every forecast column."
  ([properties]
   (if (.hasOwnProperty properties "val")
     (u-misc/try-js-aget properties "val")
     (first (js/Object.values properties))))
  ([column properties]
   (u-misc/try-js-aget properties column)))

(comment
  ;; Real properties from the dev GeoServers on 2026-12-15, one per shape.
  ;; Evaluate in a figwheel cljs REPL: `bb test` can't load this namespace.

  ;; Plain vector: fire-risk-forecast_<org>_20261214_06:elmfire_landfire_impacted-structures
  (feature-band #js {"val" -1}) ;=> -1

  ;; Vector with extra columns: fire-risk-forecast_<org>_20261215_06:elmfire_landfire_impacted-structures
  (feature-band #js {"source_fid" 28042 "assigned_cases" 3 "val" 13.33}) ;=> 13.33

  ;; Raster: fire-weather-forecast_nfdrs-variable_20261215_06:erc
  (feature-band #js {"GRAY_INDEX" 12.72}) ;=> 12.72

  ;; RGB raster: fire-detections_goes-16:goes16-rgb_20261005_225617
  (feature-band #js {"RED_BAND" 42 "GREEN_BAND" 61 "BLUE_BAND" 78}) ;=> 42

  ;; Vector without val: match-drop-forecast_az-marsh-2-pr17-12min_20261213_211600:pyretec_landfire_combined_isochrones_...
  (feature-band #js {"FID" 0}) ;=> 0

  ;; PSPS zonal: psps-zonal_<org>_20261214_06:deenergization-zones
  (feature-band "b_ffwi_a" #js {"zone" "Zone 01" "b_ffwi_a" -9999}) ;=> -9999
  )

(defn- process-timeline-point-info!
  "Reset `!/last-clicked-info` to the time series in `json-res`, the
  GetFeatureInfo answer for a layer group, or to `[]` when the click hit nothing.

  The answer has one feature per timestep, and per line or zone on vector
  layers. Read each value with `feature-band`, keep the line or zone with the
  most timesteps, and pair its values with `@!/param-layers` for their times."
  [json-res]
  (let [features (u-misc/try-js-aget json-res "features")]
    (if (empty? features)
      (reset! !/last-clicked-info [])
      (let [psps-column   (get-psps-column-name)
            feature-info  (map (fn [feature]
                                 (let [properties (u-misc/try-js-aget feature "properties")]
                                   {:band   (if psps-column
                                              (feature-band psps-column properties)
                                              (feature-band properties))
                                    ;; `:vec-id` is the line or zone id, the same in every timestep:
                                    ;; "elmfire_landfire_impacted-structures_20261215_120000.249667" -> "249667"
                                    :vec-id (some-> feature
                                                    (u-misc/try-js-aget "id")
                                                    (str/split #"\.")
                                                    (peek))}))
                               features)
            vec-id-counts (frequencies (map :vec-id feature-info))
            ;; A click can hit several lines or zones: keep the one with the most timesteps.
            vec-id-max    (key (apply max-key val vec-id-counts))]
        (reset! !/last-clicked-info
                (->> feature-info
                     (filter (fn [info] (= (:vec-id info) vec-id-max)))
                     (mapv (fn [{:keys [sim-time hour]} info]
                             (let [js-time (u-time/js-date-from-string sim-time)]
                               (assoc info
                                      :js-time js-time
                                      :date    (u-time/get-date-from-js js-time @!/show-utc?)
                                      :time    (u-time/get-time-from-js js-time @!/show-utc?)
                                      :hour    hour)))
                           @!/param-layers)))))))

(defn- process-single-point-info!
  "Resets the !/last-clicked-info atom according the the JSON resulting from a
   call to GetFeatureInfo for single-point-info layers."
  [json-res]
  (let [features (u-misc/try-js-aget json-res "features")]
    (if (empty? features)
      (reset! !/last-clicked-info [])
      (reset! !/last-clicked-info
              (u-num/to-precision 2 (some-> features
                                            (first)
                                            (u-misc/try-js-aget "properties")
                                            (js/Object.values)
                                            (first)))))))

(defn- mosaic-point-entry
  "Builds one series entry from the timestep we asked for, rather than from a
   positional zip against @!/param-layers - a mosaic collapses param-layers to a
   single entry, so there is nothing to zip against."
  [model-init layer-time band]
  (let [js-time (u-time/js-date-from-string layer-time)]
    {:band    band
     :js-time js-time
     :date    (u-time/get-date-from-js js-time @!/show-utc?)
     :time    (u-time/get-time-from-js js-time @!/show-utc?)
     :hour    (hours-since-init model-init layer-time)}))

(def ^:private iso-instant-re
  ;; Rows are keyed off this rather than off line position because a layer whose
  ;; coverage lacks band metadata answers 200 with an XML ServiceExceptionReport,
  ;; and that message contains a comma - positional parsing turns it into one
  ;; plausible-looking row rather than an empty series.
  #"^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}")

(defn- parse-time-series-csv
  "Pulls `[timestamp band]` pairs out of an ncWMS GetTimeSeries CSV body, which
   is two `#` comment lines, a header, then one row per timestep. Values come
   back as floats even when integral. A row with no value is left out rather
   than carried as a hole, since hours come off the timestamp either way."
  [csv]
  (when csv
    (->> (str/split-lines csv)
         (keep (fn [line]
                 (let [[timestamp value] (str/split line #",")]
                   (when (and timestamp value (re-find iso-instant-re timestamp))
                     (let [band (js/parseFloat value)]
                       [timestamp (when-not (js/isNaN band) band)])))))
         (vec))))

(defn- get-mosaic-point-info!
  "Resets !/last-clicked-info with an ImageMosaic's whole series, read in one
   ncWMS GetTimeSeries request.

   Core WMS cannot do this. It answers a TIME range with a single merged feature
   rather than one per granule, and that merged value looks plausible while
   belonging to no timestep. A layer only answers GetTimeSeries once its coverage
   carries band metadata; without it the series comes back empty."
  [layer bbox times geoserver-key basic-auth]
  (let [model-init (:model-init (current-layer))]
    (go
      (let [rows (parse-time-series-csv
                  (<! (fetch-text (c/point-time-series-url layer
                                                           bbox
                                                           geoserver-key
                                                           (first times)
                                                           (last times))
                                  basic-auth
                                  "text/csv, text/xml")))]
        (reset! !/last-clicked-info
                (mapv (fn [[timestamp band]]
                        (mosaic-point-entry model-init timestamp band))
                      rows))
        (reset! !/point-info-loading? false)))))

;; Use <! for synchronous behavior or leave it off for asynchronous behavior.
(defn get-point-info!
  "Called when you use the point information tool and click a point on the map.
   Processes the JSON result from GetFeatureInfo differently depending on whether or not
   the layer has single-point-info or timeline-point-info. This processing is used
   to reset! the !/last-clicked-info atom for use in rendering the information-tool.
   Takes in one argument, the bounding box of the currently selected point."
  [point-info-bbox]
  (let [layer-group   (get-current-layer-group)
        single?       (str/blank? layer-group)
        times         (:times (current-layer))
        ;; A mosaic folds the series into one GeoServer layer, so it is queried
        ;; by layer name; its layer group answers with a single timestep.
        mosaic?       (and (not single?) (seq times))
        layer         (if (or single? mosaic?) (get-current-layer-name) layer-group)
        bbox          (str/join "," point-info-bbox)
        geoserver-key (get-any-level-key :geoserver-key)
        basic-auth    (when (c/utility-geoserver-keys geoserver-key)
                        (get-current-layer-geoserver-credentials))]
    (when-not (u-data/missing-data? layer point-info-bbox)
      (reset! !/point-info-loading? true)
      (if mosaic?
        (get-mosaic-point-info! layer bbox times geoserver-key basic-auth)
        (get-data #(wrap-wms-errors "point information"
                                    %
                                    (if single? process-single-point-info! process-timeline-point-info!))
                  (c/point-info-url layer
                                    bbox
                                    (if single? 1 50000)
                                    geoserver-key
                                    (when (= @!/*forecast :psps-zonal)
                                      c/all-psps-columns))
                  :loading-atom !/point-info-loading?
                  :basic-auth   basic-auth)))))

;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;
;; More Data Processing Functions
;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;

(defn- select-layer!
  ([new-layer] (select-layer! new-layer nil))
  ([new-layer on-complete]
   (let [geoserver   (get-any-level-key :geoserver-key)
         opacity     (/ @!/active-opacity 100)
         style       (get-layer-style)
         layer-name  (get-layer-name-for-idx new-layer)
         layer-time  (get-layer-time-for-idx new-layer)
         total       (count (or (:times (first @!/param-layers)) @!/param-layers))]
     (when (and (not @!/layers-ready?) (pos? total))
       (let [{:keys [succeeded]} (mb/create-animation-layers! geoserver style)]
         (when (pos? succeeded)
           (reset! !/layers-ready? true)
           (reset! !/total-frames total))))
     (if @!/animate?
       (mb/swap-animation-layer! layer-name geoserver opacity style layer-time new-layer
                                 (fn []
                                   (reset! !/*layer-idx new-layer)
                                   (when on-complete (on-complete))))
       (do
         (reset! !/*layer-idx new-layer)
         (mb/swap-animation-layer! layer-name geoserver opacity style layer-time new-layer nil)
         (when on-complete (on-complete)))))))

(defn- select-layer-by-hour! [hour]
  (let [{:keys [model-init times]} (current-layer)]
    (select-layer! (first (if (seq times)
                            ;; A mosaic is one param-layer, so its timesteps live in :times.
                            (keep-indexed (fn [idx layer-time]
                                            (when (= hour (hours-since-init model-init layer-time)) idx))
                                          times)
                            (keep-indexed (fn [idx layer]
                                            (when (= hour (:hour layer)) idx))
                                          @!/param-layers))))))

(defn- clear-info! []
  (mb/remove-markers!)
  (reset! !/last-clicked-info [])
  (reset! !/show-measure-tool? false)
  (when (get-forecast-opt :block-info?)
    (reset! !/show-info? false)))

(declare select-param!) ;; FIXME: Look at ways to decouple callbacks

(defn- forecast-exists? [fire-name]
  (contains? (get-in @!/capabilities [:active-fire :params :fire-name :options])
             (keyword fire-name)))

(defn fire-properties->pop-up
  [{:keys [name source] :as fire-properties}]
  (assoc fire-properties
         :icon        ({"Cal Fire"   [svg/cal-fire]
                        "Watch Duty" [svg/watch-duty]} source)
         :on-click    #(select-param! (keyword name) :fire-name)
         :show-link?  (forecast-exists? name)))

(defn- init-fire-popup! [feature _]
  (let [{:keys [longitude latitude] :as fire-properties}
        (-> feature (aget "properties") (js->clj :keywordize-keys true))
        lnglat     [longitude latitude]
        body       [fire-popup (-> fire-properties fire-properties->pop-up)]]
    (mb/init-popup! "fire" lnglat body {:width "350px"})
    (mb/set-center! lnglat 0)))

(defn- change-type!
  "Changes the type of data that is being shown on the map."
  [get-model-times? clear? auto-zoom? max-zoom]
  (go
    (<! (get-layers! get-model-times?))
    (let [source   (get-current-layer-name)
          style-fn (get-current-layer-key :style-fn)]
      (<! (mb/reset-active-layer! source
                                  style-fn
                                  (get-any-level-key :geoserver-key)
                                  (/ @!/active-opacity 100)
                                  (get-layer-style)
                                  (get-current-layer-time)))
      (mb/clear-popup!)
      ; When we have a style-fn (which indicates a WFS layer) add the feature highlight.
      ; For now, the only dropdown layer that is WFS is the *Active Fires layer.
      (when style-fn
        (mb/add-feature-highlight! "fire-active" "fire-active" :click-fn init-fire-popup!))
      (get-legend! source))
    (if clear?
      (clear-info!)
      (get-point-info! (mb/get-overlay-bbox)))
    (when auto-zoom?
      (mb/zoom-to-extent! (get-current-layer-extent) (current-layer) max-zoom))))

(defn- auto-switch-disabled-params!
  "When a param changes, other params' selected options may become unavailable.
   Detects this and switches them to the default option, or to the first available one."
  []
  (let [params       (get-forecast-opt :params)
        current-vals (get @!/*params @!/*forecast)
        selected-set (->> current-vals (vals) (filter keyword?) (set))]
    (doseq [[param-key {:keys [options default-option]}] params
            :let  [selected-option (get current-vals param-key)]
            :when (c/option-unavailable? (get options selected-option) selected-set)
            :let  [available (->> options
                                  (remove (fn [[_ {:as option :keys [hidden?]}]]
                                            (or hidden?
                                                (c/option-unavailable? option selected-set))))
                                  (map first))
                   ;; default first, so leaving a model that hid a param lands back on the
                   ;; median rather than on whichever option happens to be declared first
                   fallback  (or (some #{default-option} available) (first available))]
            :when fallback]
      (swap! !/*params assoc-in [@!/*forecast param-key] fallback))))

(defn- select-param!
  "The function called whenever an input dropdown is changed on the collapsible panel.
   Resets the proper state atoms with the new, selected inputs from the UI."
  [val & keys]
  (swap! !/*params assoc-in (cons @!/*forecast keys) val)
  (!/set-state-legend-list! [])
  (reset! !/last-clicked-info nil)
  (let [main-key (first keys)]
    ;; Mutual exclusivity: when a param with :resets is changed to a non-:none value,
    ;; reset the specified params to their reset values (e.g. fire-name <-> match-drop-name).
    ;; The chosen option may carry its own :resets on top, which is how a match drop selects
    ;; the model that produced it instead of leaving the user to guess.
    (when (not= val :none)
      (doseq [resets [(get-in @!/capabilities [@!/*forecast :params main-key :resets])
                      (get-in @!/capabilities [@!/*forecast :params main-key :options val :resets])]
              [reset-key reset-val] resets]
        (swap! !/*params assoc-in [@!/*forecast reset-key] reset-val)))
    (when (= main-key :model-init)
      (reset! !/*last-start-time val))
    (when (#{:fire-name :match-drop-name} main-key)
      (reset! !/*layer-idx 0)
      (swap! !/*params assoc-in (cons @!/*forecast [:burn-pct]) :50)
      (reset! !/animate? false))
    (auto-switch-disabled-params!)
    (change-type! (not (#{:burn-pct :model-init} main-key)) ;; TODO: Make this a config
                  (get-current-layer-key :clear-point?)
                  (get-current-option-key main-key val :auto-zoom?)
                  (get-any-level-key     :max-zoom))))

(defn- refresh-user-orgs-list!
  "Re-ask which organizations this user may see, and re-derive the PSPS subset of them.

   Both lists are read once, at page load, and every private layer option on the
   forecast panel is built from them. Nothing asks again, so a page that has been
   open a while goes on offering whatever was true when it loaded -- which is the
   second half of PYR1-1623, PyreCast offering an organization layers it will then
   refuse.

   It is also the only call on the forecast path that consults the session.
   get-layers authenticates with the shared client token and so answers a dead
   session exactly as happily as a live one; both routes behind this one are
   session-gated, which is what gives PyreCast a chance to refuse.

   Left alone when PyreCast will not say. An empty list would read as this user
   belonging to no organization, which is a different and wrong statement -- and
   on the refusal that matters here call-clj-async! has already started sending
   them to /login."
  [a-directory]
  (go
    (<! (directory/refresh! a-directory))
    (when-let [orgs (directory/organizations a-directory)]
      (reset! !/user-orgs-list orgs))
    (when-let [ids (directory/psps-backed-ids a-directory)]
      (reset! !/psps-orgs-list ids))
    (reset! !/user-psps-orgs-list
            (organizations/backed-by @!/user-orgs-list @!/psps-orgs-list))))

(defn select-forecast!
  "The function called whenever you select a new forecast/tab."
  [a-directory selected-forecast]
  (go
    ;; Awaited, not fired and forgotten: everything below rebuilds the option
    ;; panel out of user-orgs-list, so letting it run first is the difference
    ;; between offering what is true now and offering what was true at page load.
    (<! (refresh-user-orgs-list! a-directory))
    (!/set-state-legend-list! [])
    (reset! !/last-clicked-info nil)
    (gtag "select-forecast" {:forecast-type (str selected-forecast)})
    (reset! !/*forecast selected-forecast)
    (reset! !/processed-params (get-forecast-opt :params))
    (mb/set-multiple-layers-visibility! #"isochrones" false) ; hide isochrones underlay when switching tabs
    (when (and (= :active-fire selected-forecast)
               @!/match-drop-access?)
      (refresh-fire-names!))
    (<! (change-type! true
                      true
                      (get-any-level-key :auto-zoom?)
                      (get-any-level-key :max-zoom)))))

(defn- set-show-info! [show?]
  (if (and show? (get-forecast-opt :block-info?))
    (toast-message! "There is currently no point information available for this layer.")
    (do (reset! !/show-info? show?)
        (clear-info!))))

(defn- select-time-zone! [utc?]
  (reset! !/show-utc? utc?)
  (swap! !/last-clicked-info #(mapv (fn [{:keys [js-time] :as layer}]
                                      (assoc layer
                                             :date (u-time/get-date-from-js js-time @!/show-utc?)
                                             :time (u-time/get-time-from-js js-time @!/show-utc?)))
                                    %))
  (swap! !/processed-params  #(update-in %
                                         [:model-init :options]
                                         (fn [options]
                                           (u-data/mapm (fn [[k {:keys [utc-time] :as v}]]
                                                          [k (assoc v
                                                                    :opt-label
                                                                    (utc-time->opt-label utc-time))])
                                                        options)))))

(defn- params->selected-options
  "Parses url query parameters into the selected options"
  [options-config forecast params]
  {forecast (as-> options-config oc
              (get-in oc [forecast :params])
              (keys oc)
              (select-keys params oc)
              (u-data/mapm (fn [[k v]] [k (keyword v)]) oc))})

(defn- sort-by-opt-label [opts]
  (when opts
    ;; sorted-map-by re-runs cmp on later get/contains? for absent keys, so
    ;; guard the :opt-label lookup against nil to avoid (str/lower-case nil).
    (let [cmp (fn [a b]
                (compare (str/lower-case (or (:opt-label (opts a)) ""))
                         (str/lower-case (or (:opt-label (opts b)) ""))))]
      (into (sorted-map-by cmp) opts))))

;;; Capabilities
(defn- process-capabilities! [fire-names user-layers options-config psps-orgs-list user-psps-orgs-list {:keys [subscription-tier]} user-role & [selected-options]]
  (reset! !/capabilities
          ;; Add in all layers from the organiation_layers DB table
          (-> (reduce (fn [acc {:keys [layer_path layer_config]}]
                        (let [layer-path   (edn/read-string layer_path)
                              layer-config (edn/read-string layer_config)]
                          (if (and (s/valid? ::layer-path   layer-path)
                                   (s/valid? ::layer-config layer-config))
                            (assoc-in acc layer-path layer-config)
                            acc)))
                      options-config
                      user-layers) ; TODO the resulting array map gets turned into a hash map when we have > than 9 items
              ;; Add in available active fire names
              (update-in [:active-fire :params :fire-name :options]
                         merge
                         (:active-fires fire-names))
              ;; Add in match drop names if the user has any completed match drops
              (cond->
               (seq (:match-drops fire-names))
                (-> (update-in [:active-fire :params :match-drop-name :options]
                               merge
                               (:match-drops fire-names))
                    (assoc-in [:active-fire :params :match-drop-name :hidden?] false)))
              ;; Set the default risk tab ignition pattern option to the logged in user's organization (when applicable)
              ;; Note that we default to using the first organization in the case where a user belongs to more than one org
              (assoc-in [:fire-risk :params :pattern :default-option] (some-> (organizations/all user-psps-orgs-list) first :id keyword))
              ;; Add in the PSPS tab for all organizations that are permitted to see it
              (assoc-in [:psps-zonal :allowed-orgs] (into #{} psps-orgs-list))
              ;; Add in the specific PSPS layer options for the user's organization
              (assoc-in [:psps-zonal :params :utility :options]
                        (reduce (fn [acc {:keys [id name]}]
                                  (assoc acc
                                         (keyword id)
                                         {:opt-label  name
                                          :filter     id}))
                                {}
                                (organizations/all user-psps-orgs-list)))
              (cond->
               (or
                (#{"tier1_basic_paid" "tier2_pro" "tier3_enterprise"} subscription-tier)
                (#{"super_admin" "account_manager"} user-role))
                (as-> m
                      (reduce
                       (fn [m [k v]]
                         (assoc-in m k v))
                       m
                       [[[:fire-weather :params :model :options :nfdrs-constant]
                         {:opt-label "NFDRS Constant", :filter "nfdrs-constant", :geoserver-key :parrot05}]
                        [[:fire-weather :params :model :options :nfdrs-variable]
                         {:opt-label "NFDRS Variable", :filter "nfdrs-variable", :geoserver-key :parrot05}]])))
              ;; CFFDRS: paid orgs, Super Admins, and Account Managers (served from the PSPS/utility GeoServer).
              ;; Same gate as NFDRS above: the GeoFence rule allows every PSPS org, so this
              ;; check is what actually keeps the model out of unentitled accounts.
              (cond->
               (or
                (#{"tier1_basic_paid" "tier2_pro" "tier3_enterprise"} subscription-tier)
                (#{"super_admin" "account_manager"} user-role))
                (assoc-in [:fire-weather :params :model :options :cffdrs]
                          {:opt-label "CFFDRS", :filter "cffdrs", :geoserver-key :parrot05}))))

  ;; TODO Consider sorting the Risk tab "Ignition Pattern" options alphabetically by :opt-label
  (swap! !/capabilities update-in [:fire-risk :params :pattern :options] sort-by-opt-label)
  ;; Sort the PSPS tab "Utility Company" options alphabetically by :opt-label
  (swap! !/capabilities update-in [:psps-zonal :params :utility :options] sort-by-opt-label)
  ;; Sort underlays on each tab alphabetically
  (swap! !/capabilities
         (fn [capabilities-contents]
           (reduce (fn [acc [forecast cfg]]
                     (if-let [uds (:underlays cfg)]
                       (assoc-in acc [forecast :underlays] (sort-by-opt-label uds))
                       acc))
                   capabilities-contents
                   @!/capabilities)))
  (reset! !/*params (u-data/mapm
                     (fn [[forecast _]]
                       (let [params (get-in @!/capabilities [forecast :params])]
                         [forecast (merge (u-data/mapm (fn [[k v]]
                                                         [k (or (get-in selected-options [forecast k])
                                                                (:default-option v)
                                                                (ffirst (:options v)))])
                                                       params))]))
                     options-config)))

(defn- initialize! [a-directory {:keys [forecast-type forecast layer-idx lat lng zoom user-role] :as params}]
  (go
    (reset! !/loading? true)
    (let [{:keys [options-config layers]} (c/get-forecast forecast-type)
          admin?                          (#{"super_admin" "account_manager"} user-role)
          user-layers-chan                (u-async/call-clj-async! "get-user-layers")
          fire-names-chan                 (u-async/call-clj-async! "get-fire-names")
          fire-cameras-chan               (u-async/call-clj-async! "get-cameras")
          weather-stations-chan           (u-async/call-clj-async! "get-weather-stations")
          directory-chan                  (directory/refresh! a-directory)
          match-drop-access-chan          (u-async/call-clj-async! "get-user-match-drop-access")
          fire-names                      (edn/read-string (:body (<! fire-names-chan)))
          active-fire-count               (count (:active-fires fire-names))
          options-config                  (cond-> options-config admin?
                                                  (-> (assoc-in [:active-fire
                                                                 :params
                                                                 :burn-pct
                                                                 :options
                                                                 :combined]
                                                                {:opt-label "Combined"
                                                                 :filter    "combined"})
                                                      (assoc-in [:active-fire
                                                                 :params
                                                                 :output
                                                                 :options
                                                                 :burn-probability
                                                                 :hidden?]
                                                                false)))]
      (reset! !/admin? (boolean admin?))
      (reset! !/match-drop-access? (:success (<! match-drop-access-chan)))
      (reset! !/active-fire-count active-fire-count)
      ;; Left at their defaults when PyreCast would not say, rather than emptied.
      ;; Writing [] here would put a claim in the atoms that nobody made -- this
      ;; user belongs to no organization -- which is the sentence NV Energy read
      ;; off a dead session and reported as their data having vanished.
      (<! directory-chan)
      (when-let [orgs (directory/organizations a-directory)]
        (reset! !/user-orgs-list orgs))
      (when-let [ids (directory/psps-backed-ids a-directory)]
        (reset! !/psps-orgs-list ids))
      (reset! !/user-psps-orgs-list
              (organizations/backed-by @!/user-orgs-list @!/psps-orgs-list))
      (reset! !/*forecast-type forecast-type)
      (reset! !/*forecast
              (cond
                (= :long-term forecast-type)
                (or (keyword forecast)
                    (keyword (forecast-type @!/default-forecasts)))

                ;; other wise it's near term, default to a pssed in forecast via URL query params
                ;; TODO we ignore !/default-forecasts for near-term right now, should we remove this from the config?
                (some-> forecast keyword)
                (keyword forecast)

                (zero? active-fire-count)
                :fire-weather

                :else
                :active-fire))
      (reset! !/*layer-idx (if layer-idx (js/parseInt layer-idx) 0))
      (mb/init-map! "map"
                    layers
                    get-current-layer-geoserver-credentials
                    #(select-forecast! a-directory @!/*forecast)
                    (if (every? nil? [lng lat zoom]) {} {:center [lng lat] :zoom zoom}))
      (let [{:keys [body success]} (<! user-layers-chan)]
        (process-capabilities! fire-names
                               (when success (edn/read-string body))
                               options-config
                               @!/psps-orgs-list
                               @!/user-psps-orgs-list
                               params
                               user-role
                               (params->selected-options options-config @!/*forecast params)))
      (reset! !/the-cameras (edn/read-string (:body (<! fire-cameras-chan))))
      (reset! !/the-weather-stations (edn/read-string (:body (<! weather-stations-chan))))
      (when (and (not-empty @!/capabilities)
                 (not-empty @!/*params))
        (reset! !/loading? false)))))

;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;
;; UI Styles
;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;

(defn $control-layer []
  {:height   "100%"
   :position "absolute"
   :width    "100%"})

(defn- $message-modal [loading-message?]
  {:background-color "white"
   :border-radius    "3px"
   :display          "flex"
   :flex-direction   "column"
   :margin           (cond
                       (and @!/mobile? loading-message?) "10rem 4rem .5rem 4rem"
                       @!/mobile?                        ".25rem"
                       :else                             "8rem auto")
   :max-height       (if @!/mobile? "calc(100% - .5rem)" "50%")
   :overflow         "hidden"
   :width            (if @!/mobile? "unset" "25rem")})

(defn- $p-mb-cursor []
  (with-meta
    {}
    {:combinators {[:descendant :.mapboxgl-canvas-container] {:cursor "inherit"}}}))

;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;
;; UI Components
;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;

(defn- control-layer [logged-in? user-email]
  (let [my-box (r/atom #js {})
        ref    (react/createRef)]
    (r/create-class
     {:component-did-mount
      (fn [this]
        (let [this-node      (.-current ref)
              update-my-box! (fn [& _] (reset! my-box (.getBoundingClientRect this-node)))]
          (update-my-box!)
          (if (nil? (.-ResizeObserver js/window)) ;; Handle older mobile browsers
            (.addEventListener js/document "resize" update-my-box!)
            (-> (js/ResizeObserver. update-my-box!)
                (.observe this-node)))))
      :render
      (fn []
        [:div {:ref   ref
               :style ($control-layer)}
         [collapsible-panel
          (get @!/*params @!/*forecast)
          select-param!
          (get-any-level-key :underlays)]
         (when (aget @my-box "height")
           [:<>
            (when @!/show-info?
              [information-tool
               get-point-info!
               @my-box
               select-layer-by-hour!
               (get-current-layer-units)
               (get-current-layer-key :convert)
               (or (get-current-layer-key :no-convert) #{})
               (get-current-layer-hour)
               #(set-show-info! false)])
            (when @!/show-match-drop?
              [match-drop-tool @my-box #(reset! !/show-match-drop? false) user-email])
            (when @!/show-measure-tool?
              [measure-tool @my-box #(reset! !/show-measure-tool? false)])
            (when @!/show-camera?
              [camera-tool @my-box #(reset! !/show-camera? false)])
            (when @!/show-weather-station?
              [weather-obs/tool @my-box #(reset! !/show-weather-station? false)])])
         [legend-box
          (get-any-level-key :reverse-legend?)
          (get-any-level-key :time-slider?)
          (get-current-layer-units)]
         [tool-bar
          set-show-info!
          get-any-level-key
          logged-in?]
         [scale-bar (get-any-level-key :time-slider?)]
         (when-not @!/mobile? [mouse-lng-lat])
         [zoom-bar
          (get-current-layer-extent)
          (current-layer)
          create-share-link
          (get-any-level-key :time-slider?)]
         (when (get-any-level-key :time-slider?)
           [time-slider
            (get-current-layer-full-time)
            select-layer!
            select-time-zone!
            get-animation-layer-info])])})))

(defn- pop-up []
  [:div#pin {:style ($/fixed-size "2rem")}
   [svg/pin]])

(defn- map-layer []
  (r/with-let [mouse-down?        (r/atom false)
               red-cross-cursor   (let [svg-str (-> (svg/red-cross)
                                                    (rs/render-to-string)
                                                    (str/replace "\"" "'"))]
                                    (str "url(\"data:image/svg+xml;utf8," svg-str "\") 9 9, not-allowed"))
               cursor-fn          #(cond
                                     @mouse-down?
                                     "grabbing"

                                     @!/show-match-drop?
                                     (if (false? @!/cursor-within-fuel-bounds?)
                                       red-cross-cursor
                                       "crosshair")

                                     (or @!/show-info?
                                         @!/show-measure-tool?)
                                     "crosshair"

                                     :else
                                     "grab")]
    [:div#map {:class (<class $p-mb-cursor)
               :style {:cursor (cursor-fn) :height "100%" :position "absolute" :width "100%"}
               :on-mouse-down #(reset! mouse-down? true)
               :on-mouse-up   #(reset! mouse-down? false)}]))

(defn- message-modal []
  (r/with-let [usage-terms-and-conditions-date-local-storage-mirror-state (r/atom (:usage-terms-and-conditions-date (u-browser/get-local-storage)))]
    (let [usage-terms-and-conditions-date                      @!/usage-terms-and-conditions-date
          usage-terms-and-conditions-date-local-storage-mirror @usage-terms-and-conditions-date-local-storage-mirror-state

          link
          (fn [t h]
            [:a {:style  {:margin-right ".25rem"}
                 :href   h
                 :target "_blank"} t])

          p
          (fn [t] [:p {:style {:font-size     "1rem"
                               :font-weight   "bold"
                               :margin-bottom 0}} t])

          header
          (fn [t] [:h4 {:style {:margin-top  ".5rem"
                                :font-weight "bold"}} t])

          set-accepted!
          (fn []
            (-> (u-browser/get-local-storage)
                (assoc :usage-terms-and-conditions-date usage-terms-and-conditions-date)
                (u-browser/set-local-storage!))
            (reset! usage-terms-and-conditions-date-local-storage-mirror-state usage-terms-and-conditions-date))

          not-accepted-current-usage-terms-and-conditions?
          (and usage-terms-and-conditions-date (not= usage-terms-and-conditions-date-local-storage-mirror usage-terms-and-conditions-date))]

      (when not-accepted-current-usage-terms-and-conditions?
        [:div#message-modal {:style (merge ($/modal) {:height "100%" :position "fixed"})}
         [:div {:style ($message-modal false)}
          [:div
           [:div {:style {:background ($/color-picker :yellow)
                          :width      "100%"}}
            [:label {:style {:font-size "1.5rem" :padding ".5rem 0 0 .5rem"}}
             "USAGE TERMS & CONDITIONS"]]]
          [:div {:style {:overflow "auto" :padding ".5rem"}}
           [:label {:style {:margin-bottom ".5rem"}}
            "By accessing or using any PyreCast platform
            ("
            [:a {:href "https://pyrecast.com/"} "pyrecast.com"]
            ", "
            [:a {:href "https://pyrecast.org/"} "pyrecast.org"]
            ", "
            [:a {:href "https://data.pyrecast.org/"} "data.pyrecast.org"]
            "),
             you acknowledge that you have read, understood, and agree to be bound by these terms."]
           [:div
            [header "Permitted Uses"]
            [:label "Use of the PyreCast platform, including all data, forecasts, visualizations, and associated modeling frameworks, is provided free of charge for:"]
            [:ul
             [:li [p "Non-commercial research conducted by academic institutions, government agencies, and individual researchers"]]
             [:li [p "Educational purposes in accredited educational settings and institutions"]]
             [:li [p "Public safety applications by emergency management, fire service organizations, and government agencies"]]]]
           [:div
            [header "Commercial Use Restrictions"]
            [:label "Commercial use is strictly prohibited without prior written authorization. Commercial use includes, but is not limited to:"]
            [:ul
             [:li [p "Integration into products or services offered for sale or licensing"]]
             [:li [p "Use in fee-based consulting, analysis, or advisory services"]]
             [:li [p "Incorporation into proprietary software applications or platforms"]]
             [:li [p "Use to generate revenue directly or indirectly"]]
             [:li [p "Integration into enterprise workflows or business operations"]]
             [:li [p "Redistribution or resale of PyreCast data or derived products"]]]]
           [:div
            [header "Data Attribution Requirements"]
            [:label "All uses of PyreCast data must include appropriate attribution in any publications, presentations, reports, or derivatives as follows: \"Data source: PyreCast Wildfire Forecasting Platform (" [:a {:href "https://pyrecast.com/"} "pyrecast.com"] ")\""]]
           [:div
            [header "Disclaimers & Limitations"]
            [:label {:style {:margin-top ".2rem"}} "FORECASTING DISCLAIMER: PyreCast forecasts and models are provided for informational purposes only. Wildfire behavior involves inherent uncertainties and rapidly changing conditions. Past forecast performance does not guarantee future accuracy. Users assume full responsibility for any decisions based on PyreCast data."]
            [:label {:style {:margin-top ".2rem"}} "NO WARRANTIES: The platform and all data are provided \"AS IS\" without warranties of any kind, express or implied, including but not limited to accuracy, completeness, timeliness, or fitness for a particular purpose."]
            [:label {:style {:margin-top ".2rem"}} "LIMITATION OF LIABILITY: To the maximum extent permitted by law, PyreCast operators shall not be liable for any direct, indirect, incidental, consequential, or punitive damages arising from use of the platform or reliance on forecasts."]]
           [:div
            [header "Commercial Authorization"]
            [:label "To inquire about commercial licensing, integration partnerships, or enterprise use authorization, contact: " [:a {:href "mailto:info@pyrecast.com"} "info@pyrecast.com"] "."]]
           [:div
            [header "Terms Modification"]
            [:label  "These terms may be updated periodically. Continued use of any PyreCast platform constitutes acceptance of revised terms. Current terms are effective as of " usage-terms-and-conditions-date "."]
            [:label {:style {:margin-top ".2rem"}} "Unauthorized commercial use may result in legal action and monetary damages. For questions about permitted use, contact the licensing team above."]
            [:label {:style {:margin "1rem .25rem 0 0"}}
             "Please see our "
             [link "Terms of Use" "/terms-of-use"]
             "and"
             [:a {:style {:margin-left ".25rem"}
                  :href "/privacy-policy"
                  :target "_blank"} "Privacy Policy"]
             "."]]]
          [:div {:style ($/combine $/flex-row {:justify-content "center"})}
           [:span
            [:label {:class (<class $/p-form-button)
                     :style {:padding-left  "1.75rem"
                             :padding-right "1.75rem"}
                     :on-click #(u-browser/jump-to-url! "https://pyrecast.com/")}
             "Decline"]
            [:label {:class (<class $/p-form-button)
                     :style {:margin        ".5rem"
                             :padding-left  "1.75rem"
                             :padding-right "1.75rem"}
                     :on-click set-accepted!}
             "Accept"]]]]]))))

(defn- status-modal [message]
  [:div.status-modal {:style ($/modal)}
   [:div {:style ($message-modal true)}
    [:h3 {:style {:margin "0" :padding "2rem" :text-align "center"}}
     message]]])

(defn root-component
  "Component definition for the \"Near Term\" and \"Long Term\" Forecast Pages."
  [a-directory {:keys [logged-in? user-role user-email] :as params}]
  (r/create-class
   {:component-did-mount
    (fn [_]
      (let [update-fn (fn [& _]
                        (-> js/window (.scrollTo 0 0))
                        (reset! !/mobile? (> 800.0 (.-innerWidth js/window)))
                        (js/setTimeout mb/resize-map! 50))]
        (-> js/window (.addEventListener "touchend" update-fn))
        (-> js/window (.addEventListener "resize"   update-fn))
        (initialize! a-directory params)
        (update-fn)))
    :reagent-render
    (fn [_ _]
      [:div#near-term-forecast
       {:style ($/combine $/root {:height "100%" :padding 0 :position "relative" :overflow :hidden})}
       [message-box-modal]
       (when @!/loading? [status-modal "Loading..."])
       [message-modal]
       [nav-bar {:capabilities       @!/capabilities
                 :current-forecast   @!/*forecast
                 :is-admin?          (roles-who-can-see-admin-btn user-role)
                 :logged-in?         logged-in?
                 :mobile?            @!/mobile?
                 :on-forecast-select (partial select-forecast! a-directory)
                 :user-role          user-role
                 ;; No psps-backed-ids: on this page the PSPS tab carries its own
                 ;; allow-list, assoc'd into capabilities by process-capabilities!.
                 :a-viewer           (viewer/->viewer (session/->session user-role)
                                                      @!/user-orgs-list
                                                      nil)}]
       [:div {:style {:height "100%" :position "relative" :width "100%"}}
        (when (and @mb/the-map
                   (not-empty @!/capabilities)
                   (not-empty @!/*params))
          [control-layer logged-in? user-email])
        [map-layer]
        [pop-up]]])}))
