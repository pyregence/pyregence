(ns pyregence.components.map-controls.collapsible-panel
  (:require [clojure.core.async                               :refer [<! go]]
            [clojure.edn                                      :as edn]
            [clojure.set                                      :as set]
            [herb.core                                        :refer [<class]]
            [pyregence.components.common                      :refer [hs-str tool-tip-wrapper]]
            [pyregence.components.map-controls.panel-dropdown :refer [panel-dropdown]]
            [pyregence.components.map-controls.tool-button    :refer [tool-button]]
            [pyregence.components.map-controls.system-assets  :as    sa]
            [pyregence.components.map-controls.utils          :refer [collapsible-panel-section]]
            [pyregence.components.mapbox                      :as mb]
            [pyregence.components.svg-icons                   :as svg]
            [pyregence.config                                 :as c]
            [pyregence.state                                  :as !]
            [pyregence.styles                                 :as $]
            [pyregence.utils.async-utils                      :as u-async]
            [pyregence.utils.data-utils                       :as u-data]
            [pyregence.utils.dom-utils                        :as u-dom]
            [reagent.core                                     :as r]))

;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;
;; Helper Functions
;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;

(defn get-layer-name [geoserver-key filter-set update-layer!]
  (go
    (let [name (edn/read-string (:body (<! (u-async/call-clj-async! "get-layer-name"
                                                                    geoserver-key
                                                                    (pr-str filter-set)))))]
      (update-layer! :name name)
      name)))

(defn- merge-filter-set
  "Combines the values in !/*params associated with the keys in the dependent-inputs
   vector with the filter-set of a layer into a new set."
  [init-filter-set dep-inputs]
  (as-> (@!/*forecast @!/*params) %
    (select-keys % dep-inputs)
    (vals %)
    (map name %)
    (set %)
    (set/union init-filter-set %)))

(defn- toggle-underlay!
  "Toggles an underlay on the map based on the value of `show?`"
  [filter-set dependent-inputs geoserver-key z-index id show?]
  (go
    (let [cleaned-filter-set (if (seq dependent-inputs)
                               (merge-filter-set filter-set dependent-inputs) ; add in dependent-inputs to the filter-set of an underlay that isn't static
                               filter-set)
          layer-id           (<! (get-layer-name geoserver-key cleaned-filter-set identity))]
      (if show?
        (when layer-id
          (swap! !/*optional-layers assoc-in [id :layer-id] layer-id)
          (when (not (mb/layer-exists? layer-id))
            (mb/create-wms-layer! layer-id layer-id geoserver-key false z-index))
          (mb/set-visible-by-title! layer-id show?))
        (do
          (mb/set-visible-by-title! (get-in @!/*optional-layers [id :layer-id]) show?)
          (swap! !/*optional-layers dissoc id))))))

;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;
;; Styles
;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;

(defn- $collapsible-panel [show?]
  {:background-color ($/color-picker :bg-color)
   :box-shadow       (str "1px 0 5px " ($/color-picker :dark-gray 0.3))
   :color            ($/color-picker :font-color)
   :height           "100%"
   :left             (if show?
                       "0"
                       (if @!/mobile?
                         "calc(-100% - 2px)"
                         "calc(-18rem - 2px)"))
   :position         "absolute"
   :transition       "all 200ms ease-in"
   :width            (if @!/mobile? "100%" "18rem")
   :z-index          "110"
   :display          "flex"
   :flex-direction   "column"})

(defn- $collapsible-button []
  {:background-color           ($/color-picker :bg-color)
   :border-bottom-right-radius "5px"
   :border-color               ($/color-picker :transparent)
   :border-style               "solid"
   :border-top-right-radius    "5px"
   :border-width               "0px"
   :box-shadow                 (str "3px 1px 4px 0 rgb(0, 0, 0, 0.25)")
   :cursor                     "pointer"
   :fill                       ($/color-picker :font-color)
   :height                     "40px"
   :padding                    "0"
   :width                      "28px"})

(defn- $collapsible-panel-body []
  (with-meta
    {:display         "flex"
     :flex-direction  "column"
     :justify-content "space-between"}
    {:pseudo {:last-child {:padding-bottom "0.75rem"}}}))

;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;
;; Components
;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;

(defn- collapsible-panel-header []
  [:div#collapsible-panel-header
   {:style {:background-color ($/color-picker :header-color)
            :display          "flex"
            :justify-content  "space-between"
            :padding          "0.5rem 1rem"}}
   [:span {:style {:fill         ($/color-picker :font-color)
                   :height       "2rem"
                   :margin-right "0.5rem"
                   :width        "2rem"}}
    [svg/layers]]
   [:label {:style {:font-size "1.5rem"}}
    "Layer Selection"]
   [:span {:style {:margin-right "-.5rem"
                   :visibility   (if (and @!/show-panel? @!/mobile?) "visible" "hidden")}}
    [tool-button :close #(reset! !/show-panel? false)]]])

(defn- optional-layer [{:keys [id opt-label filter-set z-index geoserver-key dependent-inputs disabled-for]
                        :as optional-layer-map}]
  (r/with-let [show?               (r/atom false)
               watcher-id          (keyword (str "watch-" opt-label))
               add-params-watch    (fn []
                                     (add-watch !/*params watcher-id
                                                (fn [_key _atom old-params new-params]
                                                  (let [old-param-map    (@!/*forecast old-params)
                                                        new-param-map    (@!/*forecast new-params)
                                                        changed-keys     (u-data/get-changed-keys old-param-map new-param-map)
                                                        underlay         (get-in @!/capabilities [@!/*forecast :underlays id])
                                                        update-underlay? (seq (set/intersection changed-keys (set (:dependent-inputs underlay))))]
                                                    (when update-underlay?
                                                      (when (filter-set "isochrones")
                                                        (mb/set-multiple-layers-visibility! #"isochrones" false))
                                                      (toggle-underlay! (:filter-set underlay)
                                                                        (:dependent-inputs underlay)
                                                                        (:geoserver-key underlay)
                                                                        (:z-index underlay)
                                                                        id
                                                                        true))))))
               remove-params-watch (fn [] (remove-watch !/*params watcher-id))]
    [:div {:style {:margin-top ".5rem" :padding "0 .5rem"}}
     [:div#optional-layer-checkbox {:style {:display "flex"}}
      [:input {:id        id
               :style     {:margin ".25rem .5rem 0 0"}
               :disabled  (let [selected-params (->> (@!/*forecast @!/*params)
                                                     (vals)
                                                     (filter keyword?)
                                                     (set))]
                            (seq (set/intersection disabled-for selected-params)))
               :type      "checkbox"
               :checked   @show?
               :on-change #(do
                             (swap! show? not)
                             (if @show?
                               (do
                                 (add-params-watch)
                                 (swap! !/*optional-layers assoc id optional-layer-map)
                                 (reset! !/most-recent-optional-layer optional-layer-map))
                               (do
                                 (remove-params-watch)
                                 (reset! !/most-recent-optional-layer {})))
                             (toggle-underlay! filter-set
                                               dependent-inputs
                                               geoserver-key
                                               z-index
                                               id
                                               @show?))}]
      [:label {:for id} opt-label]]]
    (finally
      (remove-watch !/*params watcher-id))))

(defn- optional-layers [underlays]
  (let [sorted-underlays (->> underlays
                              (map (fn [[id v]] (assoc v :id id)))
                              (sort-by :z-index)
                              (reverse))]
    [:<>
     [:div {:style {:display "flex" :flex-direction "column" :margin-top ".25rem"}}
      [:div {:style {:display "flex" :justify-content "space-between"}}
       [:label "Reference Layers"]
       [tool-tip-wrapper
        [:div {:style {:margin-bottom 0}}
         [:p "Check the boxes below to display additional layers. Options include:"
          [:br]
          [:br]
          [:strong "Modeled fire extent"]
          " - The area a fire could cover by the end of the forecast, based on the weather and fuel conditions in the simulation."
          [:br]
          [:br]
          [:strong "Transmission lines"]
          " - Shows high-voltage electric transmission lines (source: HIFLD). Use it to see how close modeled fires are to power infrastructure."
          [:br]
          [:br]
          [:strong "Structures"]
          " - U.S. structures from Microsoft building footprints and FEMA USA Structures. Canada structures from Public Safety Canada."
          [:br]
          [:br]
          [:strong "2026 fire perimeters"]
          " - Shows the outlines of wildfires that have burned this year."
          [:br]
          [:br]
          [:strong "VIIRS hotspots"]
          " - Shows heat detected by satellite (about 375 m resolution) that may indicate an active fire. Red is newest, orange is about 6 hours old, yellow is about 12 hours old, and older detections fade to blue over 7 days."
          [:br]
          [:br]
          [:strong "MODIS hotspots"]
          " - Shows heat detected by satellite at a coarser resolution (about 1 km). Fewer details are visible than with VIIRS, and detections occur only when a satellite passes overhead. Red is newest, orange is about 6 hours old, yellow is about 12 hours old, and older detections fade to blue over 7 days."
          [:br]
          [:br]
          [:strong "Live satellite (GOES-19)"]
          " - Shows live satellite imagery, updated about every 10 minutes. Use it to see clouds, smoke, and approaching weather."]
         [:div {:style {:margin-top 10}}
          [:hr]
          [:strong "Note"]
          ": The reference layers do not contain any data that can be queried by the "
          [:strong "Point Information "]
          "tool. Clicking on an area overlaid by a reference layer will display point information for the base layer beneath the point clicked and not for any selected reference layer(s)."]]
        :left
        [:div {:style ($/combine ($/fixed-size "1rem")
                                 {:margin "0 .25rem 4px 0"
                                  :fill   ($/color-picker :font-color)})}
         [svg/help]]]]
      (doall
       (map (fn [{:keys [id enabled?] :as optional-layer-map}]
              (when (or (nil? enabled?) (and (fn? enabled?) (enabled?)))
                ^{:key id}
                [optional-layer optional-layer-map]))
            sorted-underlays))]]))

(defn- collapsible-button []
  [:button
   {:style    ($collapsible-button)
    :on-click #(swap! !/show-panel? not)}
   [:div {:style {:align-items     "center"
                  :display         "flex"
                  :flex-direction  "column"
                  :justify-content "center"
                  :padding         "0.1rem"
                  :transform       (if @!/show-panel? "rotate(180deg)" "none")}}
    [svg/right-arrow]]])

(defn- collapsible-panel-toggle []
  [:div#collapsible-panel-toggle
   {:style {:display  (if (and @!/show-panel? @!/mobile?) "none" "block")
            :left     "100%"
            :position "absolute"
            :top      "50%"}}
   (if @!/mobile?
     [collapsible-button]
     [tool-tip-wrapper
      (str (hs-str @!/show-panel?) " layer selection")
      :left
      [collapsible-button]])])

(defn- help-section []
  [:div {:style {:display         "flex"
                 :justify-content "center"}}
   [:a {:href   "https://support.pyrecast.com/support/home"
        :target "_blank"
        :style  {:color       ($/color-picker :font-color)
                 :font-family "Avenir"
                 :font-style  "italic"
                 :margin      "0"
                 :text-align  "center"}}
    "Need help? Open our knowledge base."]])

(defn- opacity-input []
  [:div {:style {:margin-top "0.25rem"}}
   [:label (str "Opacity: " @!/active-opacity)]
   [:input {:style     {:width "100%"}
            :type      "range"
            :min       "0"
            :max       "100"
            :value     @!/active-opacity
            :on-change #(do (reset! !/active-opacity (u-dom/input-int-value %))
                            (mb/set-opacity-by-title! "active" (/ @!/active-opacity 100.0)))}]])

;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;
;; Root component
;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;

(defn collapsible-panel [*params select-param! underlays]
  (let [*base-map        (r/atom c/base-map-default)
        select-base-map! (fn [id]
                           (reset! *base-map id)
                           (mb/set-base-map-source! (get-in (c/base-map-options) [@*base-map :source])))]
    (reset! !/show-panel? (not @!/mobile?))
    (fn [*params select-param! underlays]
      (let [selected-param-set (->> *params (vals) (filter keyword?) (set))]
        [:div#collapsible-panel {:style ($collapsible-panel @!/show-panel?)}
         [collapsible-panel-header]
         [:div {:style {:display "flex"
                        :flex-direction "column"
                        :justify-content "space-between"
                        :overflow-y "auto"
                        :height "100%"}}
          [:<>
           [collapsible-panel-toggle]
           [:div#collapsible-panel-body {:class (<class $collapsible-panel-body)}
            [:div#section-wrapper
             [collapsible-panel-section
              "layer-selection"
              [:<>
               ;; `hidden?` takes a predicate over the selected params as well as a boolean,
               ;; the same way `disabled` below does, so a param can drop out entirely for one
               ;; model. CAWFE uses it for the two dropdowns it has no values for.
               (keep (fn [[key {:keys [opt-label hover-text options sort? disabled hidden?]}]]
                       (when-not (if (ifn? hidden?) (hidden? *params) hidden?)
                         (let [sorted-options (if sort? (sort-by (comp :opt-label second) options) options)]
                           ^{:key (str (random-uuid))}
                           [:<>
                            [panel-dropdown
                             opt-label
                             hover-text
                             (get *params key)
                             sorted-options
                             (cond (ifn? disabled)     (disabled *params)
                                   (boolean? disabled) disabled
                                   :else               (= 1 (count sorted-options)))
                             #(select-param! % key)
                             selected-param-set
                             (str "forecast-" (name key) "-select")]])))
                     (cond-> @!/processed-params
                       ;; On the Weather tab, show only the Weather Parameters compatible with the
                       ;; selected model: the NFDRS params under an NFDRS model, the CFFDRS indices
                       ;; under CFFDRS, the standard params otherwise. (`:band` only exists on the
                       ;; Weather tab, so the tab guard also keeps us from assoc-ing a phantom
                       ;; :band onto other tabs.)
                       (and (= @!/*forecast :fire-weather) (c/nfdrs?))
                       (assoc-in [:band :options] c/nfdrs-weather-params)

                       (and (= @!/*forecast :fire-weather) (c/cffdrs?))
                       (assoc-in [:band :options] c/cffdrs-weather-params)

                       (and (= @!/*forecast :fire-weather) (not (c/nfdrs?)) (not (c/cffdrs?)))
                       (update-in [:band :options]
                                  #(apply dissoc % (concat (keys c/nfdrs-weather-params)
                                                           (keys c/cffdrs-weather-params))))))
               [opacity-input]]]
             [sa/panel-section]
             [collapsible-panel-section
              "optional-layers"
              [optional-layers
               underlays]]
             [collapsible-panel-section
              "base-map"
              [panel-dropdown
               "Base Map"
               "Change the map background. Choose Streets, Satellite Streets, Outdoors, Light, or Dark. Light and Dark make fire data easier to see, while Satellite shows real-world terrain. Provided courtesy of Mapbox."
               @*base-map
               (c/base-map-options)
               false
               select-base-map!]]]]]
          [:div {:style {:padding-bottom "0.75rem"}}
           [collapsible-panel-section
            "help"
            [help-section]]]]]))))
