(ns pyregence.components.forecast-tabs
  (:require
   [herb.core                   :refer [<class]]
   [pyregence.components.common :refer [tool-tip-wrapper]]
   [pyregence.datatypes.tab     :as tab]
   [pyregence.styles            :as $]))

;; This is needed so that we can show the tabs on the src/cljs/pyregence/pages/account_settings.cljs page
;; The duplication of code here with `config.cljs` is not ideal
(def default-forecast-tabs
  {:fuels        {:opt-label  "Fuels"
                  :hover-text "See the vegetation and terrain that feed wildfires, including types of vegetation, tree cover, elevation, and slope. These are the landscape factors that shape how a fire behaves."}
   :fire-weather {:opt-label  "Weather"
                  :hover-text "See the weather conditions that affect wildfires, including temperature, humidity, wind, rain, and how dry the vegetation is. Compare forecast models to see how conditions may change over the coming days."}
   :fire-risk    {:opt-label  "Risk"
                  :hover-text "See where a wildfire could start in the next 5 days and what it could affect. Explore how likely a fire is to burn an area, how large and intense it could get, and how many homes could be exposed.\n"}
   :active-fire  {:opt-label  "Active Fires"
                  :hover-text "See where current wildfires could spread over the next 7 days. Compare several possible scenarios to see how fast a fire might move, how tall its flames could be, and whether it could reach the treetops."}
   :psps-zonal {:opt-label  "PSPS"
                :hover-text "Public Safety Power Shutoffs (PSPS) zonal statistics."}})

(defn- $forecast-label [selected? mobile?]
  {:background-color (when selected? ($/color-picker :primary-main-orange))
   :color            ($/color-picker :black)
   :cursor           "pointer"
   :font-family      "Roboto"
   :font-weight      400
   :font-size        (if mobile?
                       "12px"
                       "16px")
   :padding          (if mobile?
                       "16px 12px"
                       "16px 24px")})

(defn- published-tabs
  "What PyreCast published, as tabs. `capabilities` is a forecast's whole
   configuration and arrives keyed by forecast; only the four fields a tab is
   rendered and gated by come across."
  [capabilities]
  (map (fn [[forecast row]] (tab/->tab forecast row))
       (or capabilities default-forecast-tabs)))

(defn forecast-tabs
  "Declares a component that displayes interactive tabs for selecting distinct forecasts.
   Which of them a viewer is offered is `tab/offered-to?`, and is asked there so
   it can be tested without a browser."
  [{:keys [capabilities current-forecast on-forecast-select a-viewer mobile?]}]
  [:div {:style {:display "flex" :padding ".25rem 0"}}
   (doall
    (for [{:keys [forecast label hover-text] :as a-tab} (published-tabs capabilities)
          :when (tab/offered-to? a-tab a-viewer)]
      ^{:key forecast}
      [tool-tip-wrapper
       hover-text
       :top
       [:label {:style    ($forecast-label (= current-forecast forecast) mobile?)
                :class    (<class $/p-add-hover)
                :on-click #(on-forecast-select forecast)}
        label]]))])
