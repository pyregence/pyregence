(ns pyregence.config
  (:require [clojure.set                  :as set]
            [clojure.string               :as str]
            [pyregence.state              :as !]
            [pyregence.utils.misc-utils   :as u-misc]
            [pyregence.utils.number-utils :as u-num]
            [pyregence.utils.string-utils :as u-str]))

;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;
;; NFDRS Weather Params
;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;

(def nfdrs-weather-params
  "The NFDRS-only Weather Parameters, shown in place of the standard ones when an
   NFDRS model is selected. Ordered alphabetically by label; an array-map because a
   map literal this size becomes a hash-map, which would scramble that order."
  (array-map
   :m1       {:opt-label "1-hour fuel moisture"
              :filter    "m1"
              :units     "%"}
   :m10      {:opt-label "10-hour fuel moisture"
              :filter    "m10"
              :units     "%"}
   :m100     {:opt-label "100-hour fuel moisture"
              :filter    "m100"
              :units     "%"}
   :m1000    {:opt-label "1000-hour fuel moisture"
              :filter    "m1000"
              :units     "%"}
   :bi       {:opt-label "BI"
              :filter    "bi"
              :units     "ft * 10"}
   :biperc   {:opt-label "BI percentile"
              :filter    "biperc"}
   :erc      {:opt-label "ERC"
              :filter    "erc"
              :units     "Btu/sq ft"}
   :ercperc  {:opt-label "ERC percentile"
              :filter    "ercperc"}
   :ic       {:opt-label "IC"
              :filter    "ic"
              :units     "%"}
   :kbdi     {:opt-label "Keetch Byram Drought Index"
              :filter    "kbdi"
              :units     "in * 100"}
   :lh       {:opt-label "Live herbaceous fuel moisture"
              :filter    "lh"
              :units     "%"}
   :lw       {:opt-label "Live woody fuel moisture"
              :filter    "lw"
              :units     "%"}
   :sc       {:opt-label "SC"
              :filter    "sc"
              :units     "ft/min"}
   :scperc   {:opt-label "SC percentile"
              :filter    "scperc"}
   :sfdicat  {:opt-label "SFDI category"
              :filter    "sfdicat"}
   :sfdiperc {:opt-label "SFDI percentile"
              :filter    "sfdiperc"
              :units     "%"}))

(def ^:private nfdrs-weather-models
  "The two NFDRS models."
  #{:nfdrs-constant :nfdrs-variable})

(defn nfdrs?
  []
  (contains? nfdrs-weather-models (-> @!/*params :fire-weather :model)))

;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;
;; CFFDRS Weather Params
;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;

(def cffdrs-weather-params
  {:bui  {:opt-label "Buildup Index"
          :filter    "bui"
          :units     ""}
   :dc   {:opt-label "Drought Code"
          :filter    "dc"
          :units     ""}
   :dmc  {:opt-label "Duff Moisture Code"
          :filter    "dmc"
          :units     ""}
   :ffmc {:opt-label "Fine Fuel Moisture Code"
          :filter    "ffmc"
          :units     ""}
   :fwi  {:opt-label "Fire Weather Index"
          :filter    "fwi"
          :units     ""}
   :isi  {:opt-label "Initial Spread Index"
          :filter    "isi"
          :units     ""}})

(defn cffdrs?
  []
  (= :cffdrs (-> @!/*params :fire-weather :model)))

;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;
;; Feature Flags
;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;

(defn feature-enabled?
  "Checks whether or not a specific feature is enabled."
  [feature-name]
  (get @!/feature-flags feature-name))

;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;
;; Option Availability
;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;

(defn option-unavailable?
  "Whether a param option is off-limits given the currently selected params.
   `:disabled-for` blacklists, `:enabled-for` whitelists. The whitelist exists for options
   that belong to one model alone, such as the placeholders standing in for the fuel source
   and percentile that CAWFE does not have."
  [{:keys [disabled-for enabled-for]} selected-set]
  (boolean (or (and (set? disabled-for) (seq (set/intersection disabled-for selected-set)))
               (and (set? enabled-for)  (empty? (set/intersection enabled-for selected-set))))))

;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;
;; Geographic Constants
;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;

(def california-extent [-124.83131903974008 32.36304641169675 -113.24176261416054 42.24506977982483])

;; The view the map opens at, and the furthest out a user is allowed to zoom. Starting
;; closer in and capping zoom-out keeps the fuel layers from being requested over a huge
;; area at once, which is what made them glitch while loading: zoomed far out, GeoServer
;; is asked for more tiles than it can serve and the layers come in partial or blank.
;;
;; The default view is an extent rather than a zoom level because a zoom level is not
;; device independent: mapbox spreads the world over 512 * 2^zoom CSS pixels, so the same
;; zoom frames a different area on every container size. An extent lets fitBounds pick the
;; zoom per device, which keeps the framing consistent.
;; Derived from zoom 3.5 in a 640x541 container, centered on `california-extent`.
(def default-view-extent [-138.924 23.005 -99.149 49.589])

;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;
;; Match Drop Fuel Versions
;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;

(def default-fuel-version "2.5.0")

(defn match-drop-fuel-versions
  ([] (match-drop-fuel-versions ["2.5.0" "2.4.0" "2.3.0" "2.2.0" "2.1.0" "1.4.0" "1.3.0" "1.0.5"]))
  ([versions]
   (into (array-map)
         (map (fn [v] [v {:opt-label (str "LANDFIRE " v)}]))
         versions)))

;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;
;; WG3 Forecast
;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;

(def common-underlays
  (array-map
   :conus-buildings  {:enabled?      #(feature-enabled? :structures)
                      :opt-label     "U.S. Structures"
                      :z-index       105
                      :filter-set    #{"fire-detections" "conus-buildings"}
                      :geoserver-key :shasta}
   :canada-buildings {:enabled?      #(feature-enabled? :structures)
                      :opt-label     "Canada Structures"
                      :z-index       104
                      :filter-set    #{"fire-detections" "canada-buildings"}
                      :geoserver-key :shasta}))

;; TODO add in an API route to dynamically grab this from the org_unique_id column in the organizations table
(def all-utility-companies #{:anza :atco :beartooth :bighorn :butte :canadian-valley
                             :capital :clp :columbia-basin :consumers :cotton :cowlitz
                             :deseret-power :dso :flathead :garkane :grand-valley :highline
                             :holy-cross :la-plata :lea-county :liberty :lincoln
                             :midwest :missoula :mountain-view :nodak :north-fork
                             :northern-lights :northwestern :nve :okanogan-county :otec :pacificorp
                             :pnm :poudre-valley :pyregence-consortium :ravalli :rushmore :san-isabel
                             :southeast-colorado :springer :srp :tep :trico :wasco})

(def all-utility-companies-planning (into #{} (map #(keyword (str (name %) "-planning")) all-utility-companies)))

(def near-term-forecast-underlays
  (array-map
   :state-boundaries        {:opt-label     "U.S. States"
                             :z-index       108
                             :filter-set    #{"fire-detections" "state-boundaries"}
                             :geoserver-key :shasta}
   :county-boundaries       {:opt-label     "U.S. Counties"
                             :z-index       108
                             :filter-set    #{"fire-detections" "county-boundaries"}
                             :geoserver-key :shasta}
   :us-trans-lines          {:opt-label     "Transmission lines"
                             :z-index       107
                             :filter-set    #{"fire-detections" "us-transmission-lines"}
                             :geoserver-key :shasta}
   :current-year-perimeters {:opt-label     "2026 fire perimeters"
                             :z-index       103
                             :filter-set    #{"fire-detections" "current-year-perimeters"}
                             :geoserver-key :shasta}
   :viirs-hotspots          {:opt-label     "VIIRS hotspots"
                             :z-index       102
                             :filter-set    #{"fire-detections" "viirs-timestamped"}
                             :geoserver-key :shasta}
   :modis-hotspots          {:opt-label     "MODIS hotspots"
                             :z-index       101
                             :filter-set    #{"fire-detections" "modis-timestamped"}
                             :geoserver-key :shasta}
   :goes-imagery            {:opt-label     "Live satellite (GOES-19)"
                             :z-index       100
                             :filter-set    #{"fire-detections" "goes19-rgb"}
                             :geoserver-key :shasta}))

(def ^:private non-nfdrs-weather-models
  "All non-NFDRS weather models. The NFDRS-only Weather Parameters are
   disabled-for these so they can only be selected with an NFDRS model.
   `:ecmwf` and `:nve` are injected at runtime from the organization_layers DB
   table, so they're easy to forget here - leaving them out strands the NFDRS
   parameter selected when you switch to those models."
  #{:nbm :hrrr :rrfs :hrdps :rdps :gdps :hybrid :hybrid-canada :gfs0p125 :gfs0p25 :cansac-wrf :rtma-ru
    :ecmwf :nve :cffdrs})

(def ^:private psps-weather-models
  "All PSPS zonal weather models. ELMFIRE's fire quantities are disabled-for these."
  #{:r :rr :g1 :g2 :b :n :e :adswrf :c :y :hd :rd :gd :yc})

(def ^:private non-cffdrs-weather-models
  "All non-CFFDRS weather models. The CFFDRS-only Weather Parameters are
   disabled-for these so they can only be selected with the CFFDRS model."
  #{:nbm :hrrr :rrfs :hrdps :rdps :gdps :hybrid :hybrid-canada :gfs0p125 :gfs0p25 :cansac-wrf :rtma-ru
    :nfdrs-constant :nfdrs-variable :ecmwf :nve})

(def ^:private metric-weather-models
  "Weather models whose GeoTIFFs are published in metric units (mm, °C, m/s)
   rather than the imperial units the rest of the Weather tab assumes.

   The band styles and :units labels are calibrated for imperial data, so metric
   values are displayed and coloured against the wrong scale unless handled. Which
   way depends on how the source names the band:

   - Same band name, metric values (ws, wg, apcp01): the band carries :units-metric
     and :style-metric, applied when a metric model is selected.
   - Its own band name (tmp for Celsius, against tmpf for Fahrenheit): the two are
     separate parameters, each disabled-for the other's models, so no override is
     needed -- the band's own :units and default style are already metric."
  #{:hrdps :rdps :gdps :hybrid-canada})

(def ^:private non-metric-weather-models
  "All weather models that do not publish the Celsius `tmp` band, which is
   disabled-for these so it is only offered where it exists.

   Derived rather than listed by hand, so a model added to
   `non-nfdrs-weather-models` or `metric-weather-models` doesn't also need a
   manual update here. Membership is about the band, not the country: the
   imperial models publish temperature as `tmpf` in Fahrenheit instead, and
   CFFDRS -- Canadian, but not metric in any sense that matters here --
   publishes no temperature at all, only its six dimensionless fire-danger
   indices."
  (set/difference (into non-nfdrs-weather-models nfdrs-weather-models)
                   metric-weather-models))

(defn metric-weather-model?
  "Is a metric weather model currently selected? Takes the model keyword, or reads
   the selected one from the Weather tab's params."
  ([] (metric-weather-model? (-> @!/*params :fire-weather :model)))
  ([model] (contains? metric-weather-models model)))

(def near-term-forecast-options
  {:fuels        {:opt-label     "Fuels"
                  :filter        "fuels"
                  :geoserver-key :shasta
                  :underlays     (merge common-underlays near-term-forecast-underlays)
                  :time-slider?  false
                  :hover-text    "See the vegetation and terrain that feed wildfires, including types of vegetation, tree cover, elevation, and slope. These are the landscape factors that shape how a fire behaves."
                  :params        {:layer      {:opt-label  "Layer"
                                               :hover-text [:p {:style {:margin-bottom "0"}}
                                                            "Geospatial surface and canopy fuel inputs, forecasted ember ignition probability and head fire spread rate & flame length."
                                                            [:br]
                                                            [:br]
                                                            "Use the "
                                                            [:strong "Point Information"]
                                                            " tool for more detailed information about a selected point."]
                                               :options    (array-map
                                                            :fbfm40 {:opt-label       "Fire Behavior Fuel Model 40"
                                                                     :filter          "fbfm40"
                                                                     :units           ""
                                                                     :reverse-legend? false
                                                                     :disabled-for    #{:cffdrs-2024}}
                                                            :fbp    {:opt-label       "Fire Behaviour Prediction System"
                                                                     :filter          "fbp"
                                                                     :units           ""
                                                                     :reverse-legend? false
                                                                     :disabled-for    #{:cecs :cfo :ca-fuelscapes-2022 :ca-fuelscapes-2021
                                                                                         :fire-factor-2022 :fire-factor-2023 :fire-factor-2024
                                                                                         :landfire-1.0.5 :landfire-1.3.0 :landfire-1.4.0
                                                                                         :landfire-2.0.0 :landfire-2.1.0 :landfire-2.2.0
                                                                                         :landfire-2.3.0 :landfire-2.4.0 :landfire-2.5.0
                                                                                        :landfire-2.5.0-2.4.0 :landfire-2.4.0-hi
                                                                                        :landfire-2.5.0-ak :landfire-2.6.0 :sig-alphaearth-2025}}
                                                            :asp    {:opt-label       "Aspect"
                                                                     :filter          "asp"
                                                                     :units           ""
                                                                     :convert         #(str (u-misc/direction %) " (" % "°)")
                                                                     :reverse-legend? false
                                                                     :disabled-for    #{:cecs :cfo :fire-factor-2022 :fire-factor-2023 :fire-factor-2024 :landfire-1.0.5 :landfire-1.3.0 :landfire-1.4.0 :landfire-2.0.0 :landfire-2.1.0 :landfire-2.3.0 :landfire-2.4.0 :landfire-2.5.0-2.4.0 :landfire-2.5.0 :landfire-2.6.0 :sig-alphaearth-2025}}
                                                            :slp    {:opt-label       "Slope"
                                                                     :filter          "slp"
                                                                     :units           "\u00B0"
                                                                     :reverse-legend? true
                                                                     :disabled-for    #{:cecs :cfo :fire-factor-2022 :fire-factor-2023 :fire-factor-2024 :landfire-1.0.5 :landfire-1.3.0 :landfire-1.4.0 :landfire-2.0.0 :landfire-2.1.0 :landfire-2.3.0 :landfire-2.4.0 :landfire-2.5.0-2.4.0 :landfire-2.5.0 :landfire-2.4.0-hi :landfire-2.5.0-ak :landfire-2.6.0 :sig-alphaearth-2025}}
                                                            :dem    {:opt-label       "Elevation"
                                                                     :filter          "dem"
                                                                     :units           "ft"
                                                                     :convert         #(u-num/to-precision 1 (* % 3.28084))
                                                                     :reverse-legend? true
                                                                     :disabled-for    #{:cecs :cfo :fire-factor-2022 :fire-factor-2023 :fire-factor-2024 :landfire-1.0.5 :landfire-1.3.0 :landfire-1.4.0 :landfire-2.0.0 :landfire-2.1.0 :landfire-2.3.0 :landfire-2.4.0 :landfire-2.5.0-2.4.0 :landfire-2.5.0 :landfire-2.6.0 :sig-alphaearth-2025}}
                                                            :cc     {:opt-label       "Canopy Cover"
                                                                     :filter          "cc"
                                                                     :units           "%"
                                                                     :reverse-legend? true
                                                                     :disabled-for    #{:cecs :cffdrs-2024 :sig-alphaearth-2025}}
                                                            :ch     {:opt-label       "Canopy Height"
                                                                     :filter          "ch"
                                                                     :units           "m"
                                                                     :no-convert      #{:cfo}
                                                                     :convert         #(u-num/to-precision 1 (/ % 10))
                                                                     :reverse-legend? true
                                                                     :disabled-for    #{:cecs :cffdrs-2024 :sig-alphaearth-2025}}
                                                            :cbh    {:opt-label       "Canopy Base Height"
                                                                     :filter          "cbh"
                                                                     :units           "m"
                                                                     :no-convert      #{:cfo}
                                                                     :convert         #(u-num/to-precision 1 (/ % 10))
                                                                     :reverse-legend? true
                                                                     :disabled-for    #{:cecs :cffdrs-2024 :sig-alphaearth-2025}}
                                                            :cbd    {:opt-label       "Crown Bulk Density"
                                                                     :filter          "cbd"
                                                                     :units           "kg/m\u00b3"
                                                                     :convert         #(u-num/to-precision 2 (/ % 100))
                                                                     :no-convert      #{:cfo}
                                                                     :reverse-legend? true
                                                                     :disabled-for    #{:cecs :cffdrs-2024 :sig-alphaearth-2025}})}
                                  :model      {:opt-label      "Source"
                                               ;; cffdrs-2024 is first in :options (so it renders at the top),
                                               ;; but it is incompatible with the default :fbfm40 layer. Pin the
                                               ;; default source to LANDFIRE 2.6.0 so the Fuels tab opens compatible.
                                               :default-option :landfire-2.6.0
                                               :hover-text [:p {:style {:margin-bottom "0"}}
                                                            [:strong "LANDFIRE"]
                                                            " –  Stock data provided by "
                                                            [:a {:href   "https://landfire.gov"
                                                                 :target "_blank"}
                                                             "LANDFIRE"]
                                                            " at 30 m resolution. For more detailed version descriptions, please visit "
                                                            [:a {:href   "https://landfire.gov/version_download.php"
                                                                 :target "_blank"}
                                                             "this link"]
                                                            " and click the \"LF Version Descriptions\" button."
                                                            [:br]
                                                            [:br]
                                                            [:strong "SIG AlphaEarth 2025"]
                                                            " - Developed using AlphaEarth satellite embeddings and a classifier trained "
                                                            "on LANDFIRE’s 40 fire behavior fuel model classes. Spatial Informatics Group "
                                                            "(SIG), 2026."
                                                            [:br]
                                                            [:br]
                                                            [:strong "California Forest Observatory"]
                                                            " – Summer 2020 at 10 m resolution. Courtesy of the California Forest Observatory ("
                                                            [:a {:href   "https://forestobservatory.com"
                                                                 :target "_blank"}
                                                             "https://forestobservatory.com"]
                                                            "), © Salo Sciences, Inc. 2020."
                                                            [:br]
                                                            [:br]
                                                            [:strong "2022 California fuelscape"]
                                                            " prepared by Pyrologix, LLC ("
                                                            [:a {:href   "https://pyrologix.com"
                                                                 :target "_blank"}
                                                             "https://pyrologix.com"]
                                                            "), 2022."
                                                            [:br]
                                                            [:br]
                                                            [:strong "Fire Factor\u2122"]
                                                            " -  Data provided by "
                                                            [:a {:href   "https://riskfactor.com/methodology/fire"
                                                                 :target "_blank"}
                                                             "Fire Factor"]
                                                            ", which uses the "
                                                            [:a {:href   "https://www.mdpi.com/2571-6255/5/4/117"
                                                                 :target "_blank"}
                                                             "First Street Foundation Wildfire Model"]
                                                            "."
                                                            [:br]
                                                            [:br]
                                                            [:strong "California Ecosystem Climate Solutions"]
                                                            " - Data provided by the "
                                                            [:a {:href   "https://california-ecosystem-climate.solutions/"
                                                                 :target "_blank"}
                                                             "California Ecosystem Climate Solutions"]
                                                            ", Wang et al. (2021)."
                                                            [:br]
                                                            [:br]
                                                            [:strong "CFFDRS 2024"]
                                                            " - Canadian Forest Fire Danger Rating System. Details coming soon."]
                                               :options    (array-map
                                                            :cffdrs-2024          {:opt-label "CFFDRS 2024"
                                                                                   :filter    "cffdrs-2024"}
                                                            :landfire-2.6.0       {:opt-label    "LANDFIRE 2.6.0 (2026 capable)"
                                                                                   :filter       "landfire-2.6.0"
                                                                                   :disabled-for #{:asp :slp :dem}}
                                                            :landfire-2.5.0       {:opt-label    "LANDFIRE 2.5.0 (2025 capable)"
                                                                                   :filter       "landfire-2.5.0"
                                                                                   :disabled-for #{:asp :slp :dem}}
                                                            :landfire-2.5.0-2.4.0 {:opt-label    "LANDFIRE 2.5.0/2.4.0 (2025/2024 capable)"
                                                                                   :filter       "landfire-2.5.0-2.4.0"
                                                                                   :disabled-for #{:asp :slp :dem}}
                                                            :landfire-2.5.0-ak    {:opt-label    "LANDFIRE 2.5.0 - Alaska"
                                                                                   :filter       "landfire-2.5.0-ak"
                                                                                   :disabled-for #{:fbp :slp}}
                                                            :landfire-2.4.0       {:opt-label    "LANDFIRE 2.4.0 (2024 capable)"
                                                                                   :filter       "landfire-2.4.0"
                                                                                   :disabled-for #{:asp :slp :dem}}
                                                            :landfire-2.4.0-hi    {:opt-label    "LANDFIRE 2.4.0 - Hawaii"
                                                                                   :filter       "landfire-2.4.0-hi"
                                                                                   :disabled-for #{:fbp :slp}}
                                                            :landfire-2.3.0       {:opt-label    "LANDFIRE 2.3.0 (2023 capable)"
                                                                                   :filter       "landfire-2.3.0"
                                                                                   :disabled-for #{:asp :slp :dem}}
                                                            :landfire-2.2.0       {:opt-label "LANDFIRE 2.2.0 (2021 capable)"
                                                                                   :filter    "landfire-2.2.0"}
                                                            :landfire-2.1.0       {:opt-label    "LANDFIRE 2.1.0 (2020 capable)"
                                                                                   :filter       "landfire-2.1.0"
                                                                                   :disabled-for #{:asp :slp :dem}}
                                                            :landfire-2.0.0       {:opt-label    "LANDFIRE 2.0.0 (2019 capable)"
                                                                                   :filter       "landfire-2.0.0"
                                                                                   :disabled-for #{:asp :slp :dem}}
                                                            :landfire-1.4.0       {:opt-label    "LANDFIRE 1.4.0 (2016 capable)"
                                                                                   :filter       "landfire-1.4.0"
                                                                                   :disabled-for #{:asp :slp :dem}}
                                                            :landfire-1.3.0       {:opt-label    "LANDFIRE 1.3.0 (2014 capable)"
                                                                                   :filter       "landfire-1.3.0"
                                                                                   :disabled-for #{:asp :slp :dem}}
                                                            :landfire-1.0.5       {:opt-label    "LANDFIRE 1.0.5 (~2008 capable)"
                                                                                   :filter       "landfire-1.0.5"
                                                                                   :disabled-for #{:asp :slp :dem}}
                                                            :sig-alphaearth-2025  {:opt-label    "SIG AlphaEarth 2025"
                                                                                   :filter       "sig-alphaearth-2025"
                                                                                   :disabled-for #{:fbp :asp :slp :dem :cc :ch :cbh :cbd}}
                                                            :cfo                  {:opt-label    "California Forest Obs."
                                                                                   :filter       "cfo-2020"
                                                                                   :disabled-for #{:asp :slp :dem}}
                                                            :ca-fuelscapes-2022   {:opt-label "2022 CA fuelscape"
                                                                                   :filter    "ca-2022-fuelscape"}
                                                            :ca-fuelscapes-2021   {:opt-label "2021 CA fuelscape"
                                                                                   :filter    "ca-2021-fuelscape"}
                                                            :fire-factor-2024     {:opt-label    "Fire Factor 2024"
                                                                                   :filter       "fire-factor-2024"
                                                                                   :disabled-for #{:asp :slp :dem}}
                                                            :fire-factor-2023     {:opt-label    "Fire Factor 2023"
                                                                                   :filter       "fire-factor-2023"
                                                                                   :disabled-for #{:asp :slp :dem}}
                                                            :fire-factor-2022     {:opt-label    "Fire Factor 2022"
                                                                                   :filter       "fire-factor-2022"
                                                                                   :disabled-for #{:asp :slp :dem}}
                                                            :cecs                 {:opt-label    "CA Ecosystem Climate Solutions"
                                                                                   :filter       "cecs"
                                                                                   :disabled-for #{:asp :slp :dem :cc :ch :cbh :cbd}})}
                                  :model-init {:opt-label  "Model Creation Time"
                                               :hover-text "Time the data was created."
                                               :options    {:loading {:opt-label "Loading..."}}}}}
   :fire-weather {:opt-label       "Weather"
                  :filter          "fire-weather-forecast"
                  :geoserver-key   :shasta
                  :underlays       (merge common-underlays near-term-forecast-underlays)
                  :reverse-legend? true
                  :time-slider?    true
                  :always-utc?     true
                  :hover-text      "See the weather conditions that affect wildfires, including temperature, humidity, wind, rain, and how dry the vegetation is. Compare forecast models to see how conditions may change over the coming days."
                  :params          {:band       {:opt-label      "Weather Parameter"
                                                 :default-option :rh
                                                 :hover-text [:p {:style {:margin-bottom "0"}}
                                                              "Gridded weather forecasts from several operational weather models having different spatial resolutions and forecast durations. Available quantities include common weather parameters and fire weather indices:"
                                                              [:br]
                                                              [:br]
                                                              [:strong "Fosberg Fire Weather Index (FFWI)"]
                                                              " - A fuel-independent measure of potential spread rate based on wind speed, relative humidity, and temperature."
                                                              [:br]
                                                              [:br]
                                                              ;; To add Vapor pressure deficit (vpd) and Hot-Dry-Windy index (hdw)
                                                              ;; see PR #1188, related to PYR1-1161, and roll those changes back.
                                                              [:strong "Firebrand Ignition Probability"]
                                                              " - An estimate of the probability that a burning ember could ignite a receptive fuel bed based on its temperature and moisture content."]
                                                 :options    (array-map
                                                              ;; SFDI category is the default/top output when an NFDRS model is selected
                                                              :sfdicat  {:opt-label "SFDI category (1=low, 2=moderate, 3=high, 4=very high, 5=severe)"
                                                                         :filter "sfdicat"
                                                                         :disabled-for non-nfdrs-weather-models}
                                                              :erc    {:opt-label "ERC"
                                                                       :filter "erc"
                                                                       :units "Btu/sq ft"
                                                                       :disabled-for non-nfdrs-weather-models}
                                                              :ercperc {:opt-label "ERC percentile"
                                                                        :filter "ercperc"
                                                                        :disabled-for non-nfdrs-weather-models}
                                                              :bi {:opt-label "BI"
                                                                   :filter "bi"
                                                                   :units "ft * 10"
                                                                   :disabled-for non-nfdrs-weather-models}
                                                              :biperc {:opt-label  "BI percentile"
                                                                       :filter "biperc"
                                                                       :disabled-for non-nfdrs-weather-models}
                                                              :sc      {:opt-label "SC"
                                                                        :filter "sc"
                                                                        :units "ft/min"
                                                                        :disabled-for non-nfdrs-weather-models}
                                                              :scperc  {:opt-label  "SC percentile"
                                                                        :filter     "scperc"
                                                                        :disabled-for non-nfdrs-weather-models}
                                                              :ic    {:opt-label "IC"
                                                                      :filter "ic"
                                                                      :units "%"
                                                                      :disabled-for non-nfdrs-weather-models}
                                                              :sfdiperc {:opt-label "SFDI percentile"
                                                                         :filter "sfdiperc"
                                                                         :units "%"
                                                                         :disabled-for non-nfdrs-weather-models}
                                                              :lh {:opt-label "Live herbaceous fuel moisture"
                                                                   :filter "lh"
                                                                   :units "%"
                                                                   :disabled-for non-nfdrs-weather-models}
                                                              :lw {:opt-label "Live woody fuel moisture"
                                                                   :filter "lw"
                                                                   :units "%"
                                                                   :disabled-for non-nfdrs-weather-models}
                                                              :m1  {:opt-label "1-hour fuel moisture"
                                                                    :filter "m1"
                                                                    :units "%"
                                                                    :disabled-for non-nfdrs-weather-models}
                                                              :m10 {:opt-label "10-hour fuel moisture"
                                                                    :filter "m10"
                                                                    :units "%"
                                                                    :disabled-for non-nfdrs-weather-models}
                                                              :m100 {:opt-label "100-hour fuel moisture"
                                                                     :filter "m100"
                                                                     :units "%"
                                                                     :disabled-for non-nfdrs-weather-models}
                                                              :m1000 {:opt-label "1000-hour fuel moisture"
                                                                      :filter "m1000"
                                                                      :units "%"
                                                                      :disabled-for non-nfdrs-weather-models}
                                                              :kbdi  {:opt-label "Keetch Byram Drought Index"
                                                                      :filter "kbdi"
                                                                      :units "in * 100"
                                                                      :disabled-for non-nfdrs-weather-models}
                                                              :rh      {:opt-label "Relative humidity"
                                                                        :filter    "rh"
                                                                        :units     "%"
                                                                        :disabled-for #{:nfdrs-constant :nfdrs-variable :cffdrs}}
                                                              :tmpf    {:opt-label "Temperature (\u00B0F)"
                                                                        :filter    "tmpf"
                                                                        :units     "\u00B0F"
                                                                        :disabled-for #{:hrdps :rdps :gdps :hybrid-canada :nfdrs-constant :nfdrs-variable :cffdrs}}
                                                              ;; The band name carries the unit: models publishing Fahrenheit ship
                                                              ;; `tmpf`, metric ones ship `tmp` in Celsius. They are the same quantity
                                                              ;; from different sources, so each is disabled-for the other's models
                                                              ;; and only one ever appears for a given model.
                                                              :tmp     {:opt-label    "Temperature (\u00B0C)"
                                                                        :filter       "tmp"
                                                                        :units        "\u00B0C"
                                                                        :disabled-for non-metric-weather-models}
                                                              :ffwi    {:opt-label "Fosberg Fire Weather Index"
                                                                        :filter    "ffwi"
                                                                        :units     ""
                                                                        :disabled-for #{:hrdps :rdps :gdps :hybrid-canada :nfdrs-constant :nfdrs-variable :cffdrs}}
                                                              :meq     {:opt-label "Fine dead fuel moisture"
                                                                        :filter    "meq"
                                                                        :units     "%"
                                                                        :disabled-for #{:hrdps :rdps :gdps :hybrid-canada :nfdrs-constant :nfdrs-variable :cffdrs}}
                                                              :pign    {:opt-label "Firebrand ignition probability"
                                                                        :filter    "pign"
                                                                        :units     "%"
                                                                        :disabled-for #{:hrdps :rdps :gdps :hybrid-canada :nfdrs-constant :nfdrs-variable :cffdrs}}
                                                              :wd      {:opt-label       "Wind direction"
                                                                        :filter          "wd"
                                                                        :units           "\u00B0"
                                                                        :reverse-legend? false
                                                                        :disabled-for    #{:nfdrs-constant :nfdrs-variable :cffdrs}}
                                                              :ws      {:opt-label "Sustained wind speed"
                                                                        :filter    "ws"
                                                                        :units     "mph"
                                                                        ;; VERIFIED against an HRDPS ws GeoTIFF: values top out at 16,
                                                                        ;; which is a believable domain maximum in m/s (~36 mph) but not
                                                                        ;; in mph or km/h.
                                                                        :units-metric "m/s"
                                                                        :style-metric "ws-metric-css"
                                                                        :disabled-for #{:nfdrs-constant :nfdrs-variable :cffdrs}}
                                                              :wg      {:opt-label "Wind gust"
                                                                        :filter    "wg"
                                                                        :units     "mph"
                                                                        ;; m/s, matching :ws; confirmed by the data team rather than
                                                                        ;; read off a file, as :ws was.
                                                                        :units-metric "m/s"
                                                                        :style-metric "wg-metric-css"
                                                                        :disabled-for #{:nfdrs-constant :nfdrs-variable :cffdrs}}
                                                              :apcptot {:opt-label       "Accumulated precipitation"
                                                                        :filter          "apcptot"
                                                                        :units           "inches"
                                                                        :disabled-for    #{:hrdps :rdps :gdps :gfs0p125 :hybrid :hybrid-canada :rtma-ru :ecmwf :nve :nfdrs-constant :nfdrs-variable :cffdrs}
                                                                        :reverse-legend? false}
                                                              :apcp01  {:opt-label       "1-hour precipitation"
                                                                        :filter          "apcp01"
                                                                        :units           "inches"
                                                                        ;; VERIFIED against an HRDPS apcp01 GeoTIFF: values peak near
                                                                        ;; 57, which is only physical as mm/hr (57 in/hr is not).
                                                                        :units-metric    "mm"
                                                                        :style-metric    "apcp01-metric-css"
                                                                        :disabled-for    #{:nbm :cansac-wrf :rtma-ru :ecmwf :nve :nfdrs-constant :nfdrs-variable :cffdrs}
                                                                        :reverse-legend? false}
                                                              :smoke   {:opt-label    "Smoke density"
                                                                        :filter       "smoke"
                                                                        :units        "\u00b5g/m\u00b3"
                                                                        :disabled-for #{:hrdps :rdps :gdps :gfs0p125 :gfs0p25 :hybrid :hybrid-canada :nbm :cansac-wrf :rtma-ru :ecmwf :nve :nfdrs-constant :nfdrs-variable :cffdrs}}
                                                              :tcdc    {:opt-label    "Total cloud cover"
                                                                        :filter       "tcdc"
                                                                        :units        "%"
                                                                        :disabled-for #{:hrdps :rdps :gdps :gfs0p125 :gfs0p25 :hybrid :hybrid-canada :nbm :cansac-wrf :ecmwf :nve :nfdrs-constant :nfdrs-variable :cffdrs}}
                                                              :bui     {:opt-label "Buildup Index"
                                                                        :filter    "bui"
                                                                        :units     ""
                                                                        :disabled-for non-cffdrs-weather-models}
                                                              :dc      {:opt-label "Drought Code"
                                                                        :filter    "dc"
                                                                        :units     ""
                                                                        :disabled-for non-cffdrs-weather-models}
                                                              :dmc     {:opt-label "Duff Moisture Code"
                                                                        :filter    "dmc"
                                                                        :units     ""
                                                                        :disabled-for non-cffdrs-weather-models}
                                                              :ffmc    {:opt-label "Fine Fuel Moisture Code"
                                                                        :filter    "ffmc"
                                                                        :units     ""
                                                                        :disabled-for non-cffdrs-weather-models}
                                                              :fwi     {:opt-label "Fire Weather Index"
                                                                        :filter    "fwi"
                                                                        :units     ""
                                                                        :disabled-for non-cffdrs-weather-models}
                                                              :isi     {:opt-label "Initial Spread Index"
                                                                        :filter    "isi"
                                                                        :units     ""
                                                                        :disabled-for non-cffdrs-weather-models})}
                                    :model      {:opt-label  "Model"
                                                 :hover-text [:p {:style {:margin-bottom "0"}}
                                                              [:strong "NBM"]
                                                              " - National Blend of Models at 2.5 km to 11 days."
                                                              [:br]
                                                              [:br]
                                                              [:strong "HRRR"]
                                                              " - High Resolution Rapid Refresh at 3 km resolution to 48 hours."
                                                              [:br]
                                                              [:br]
                                                              [:strong "RRFS"]
                                                              " - Rapid Refresh Forecast System at 3 km to 84 hours."
                                                              [:br]
                                                              [:br]
                                                              [:strong "HRDPS"]
                                                              " - Canadian High Resolution Deterministic Prediction System at 2.5 km to 48 hours."
                                                              [:br]
                                                              [:br]
                                                              [:strong "RDPS"]
                                                              " - Canada Regional Deterministic Prediction System at 10 km to 84 hours."
                                                              [:br]
                                                              [:br]
                                                              [:strong "GDPS"]
                                                              " - Canadian Global Deterministic Predictive System at 15 km to 10 days."
                                                              [:br]
                                                              [:br]
                                                              [:strong "Hybrid"]
                                                              " - Blend of HRRR, RRFS, and GFS 0.125\u00B0 to 8 days."
                                                              [:br]
                                                              [:br]
                                                              [:strong "Hybrid Canada"]
                                                              " - Blend of HRDPS, RDPS, and GDPS to 8 days."
                                                              [:br]
                                                              [:br]
                                                              [:strong "GFS 0.125\u00B0"]
                                                              " - Global Forecast System at 0.125\u00B0 (approx 13 km) resolution to 16 days."
                                                              [:br]
                                                              [:br]
                                                              [:strong "GFS 0.250\u00B0"]
                                                              " - Global Forecast System at 0.250\u00B0 (approx 26 km) resolution to 16 days."
                                                              [:br]
                                                              [:br]
                                                              [:strong "CANSAC WRF"]
                                                              " - California and Nevada Smoke and Air Committee (CANSAC) Weather Research and Forecasting (WRF) forecast model from Desert Research Institute."
                                                              " Two cycles per day (00z and 12z) at very high (1.33 km) resolution. See "
                                                              [:a {:href   "https://cansac.dri.edu/"
                                                                   :target "_blank"}
                                                               "https://cansac.dri.edu/"]
                                                              " for details."
                                                              [:br]
                                                              [:br]
                                                              [:strong "RTMA"]
                                                              " - Real Time Mesoscale Analysis at 2.5 km resolution updated every 15 minutes."
                                                              [:br]
                                                              [:br]
                                                              [:strong "CFFDRS"]
                                                              " - Canadian Forest Fire Danger Rating System."]
                                                 :options    (array-map
                                                              :nbm           {:opt-label    "NBM"
                                                                              :filter       "nbm"
                                                                              :disabled-for #{:tmp :apcp01 :smoke :tcdc}}
                                                              :hrrr          {:opt-label "HRRR"
                                                                              :filter    "hrrr"
                                                                              :disabled-for #{:tmp}}
                                                              :rrfs          {:opt-label    "RRFS"
                                                                              :filter       "rrfs"
                                                                              :disabled-for #{:tmp}}
                                                              :hrdps         {:opt-label    "HRDPS"
                                                                              :filter       "hrdps"
                                                                              :disabled-for #{:tmpf :apcptot :ffwi :meq :pign :smoke :tcdc}}
                                                              :rdps          {:opt-label    "RDPS"
                                                                              :filter       "rdps"
                                                                              :disabled-for #{:tmpf :apcptot :ffwi :meq :pign :smoke :tcdc}}
                                                              :gdps          {:opt-label    "GDPS"
                                                                              :filter       "gdps"
                                                                              :disabled-for #{:tmpf :apcptot :ffwi :meq :pign :smoke :tcdc}}
                                                              :hybrid        {:opt-label    "Hybrid"
                                                                              :filter       "hybrid"
                                                                              :disabled-for #{:tmp :apcptot :smoke :tcdc}}
                                                              :hybrid-canada {:opt-label    "Hybrid Canada"
                                                                              :filter       "hybrid-canada"
                                                                              :disabled-for #{:tmpf :apcptot :ffwi :meq :pign :smoke :tcdc}}
                                                              :gfs0p125      {:opt-label    "GFS 0.125\u00B0"
                                                                              :filter       "gfs0p125"
                                                                              :disabled-for #{:tmp :apcptot :smoke :tcdc}}
                                                              :gfs0p25       {:opt-label    "GFS 0.250\u00B0"
                                                                              :filter       "gfs0p25"
                                                                              :disabled-for #{:tmp :smoke :tcdc}}
                                                              :cansac-wrf    {:opt-label    "CANSAC WRF"
                                                                              :filter       "cansac-wrf"
                                                                              :disabled-for #{:tmp :apcp01 :smoke :tcdc}}
                                                              :rtma-ru       {:opt-label    "RTMA"
                                                                              :filter       "rtma-ru"
                                                                              :disabled-for #{:tmp :apcptot :apcp01 :smoke}})}
                                    :model-init {:opt-label  "Forecast Start Time"
                                                 :hover-text "Start time for the forecast cycle, new data comes every 6 hours."
                                                 :options    {:loading {:opt-label "Loading..."}}}}}
   :fire-risk    {:opt-label       "Risk"
                  :geoserver-key   :shasta
                  :underlays       (merge common-underlays near-term-forecast-underlays)
                  :reverse-legend? true
                  :time-slider?    true
                  :always-utc?     true
                  :hover-text      "See where a wildfire could start in the next 5 days and what it could affect. Explore how likely a fire is to burn an area, how large and intense it could get, and how many homes could be exposed.\n"
                  :params          {:output     {:opt-label  "Fire Consequence Outputs"
                                                 :hover-text [:p {:style {:margin-bottom "0"}}
                                                              "Key fire spread model outputs based on modeling 6-hours of fire spread without fire suppression activities within 6 hours of time shown in time slider. Options include:"
                                                              [:br]
                                                              [:br]
                                                              [:strong "Relative Burn Probability"]
                                                              " - Shows which areas are more or less likely to be burned by a new fire in the next six hours. Green areas are least likely to burn, and red to dark red areas are most likely."
                                                              [:br]
                                                              [:br]
                                                              [:strong "Impacted Structures"]
                                                              " - The approximate number of homes inside the fire's boundary if a fire started at this spot and time."
                                                              [:br]
                                                              [:br]
                                                              [:strong "Fire Area"]
                                                              " - How many acres a fire could grow to in six hours if it started at this location and time."
                                                              [:br]
                                                              [:br]
                                                              [:strong "Fire Volume"]
                                                              " - A combined measure of fire size and intensity, calculated as acres burned multiplied by flame length. Higher values mean larger, more intense fires."
                                                              [:br]
                                                              [:br]
                                                              [:strong "Crown Fire Area"]
                                                              " - The number of acres where flames could climb into the treetops. Crown fires spread faster, burn hotter, and are much harder to stop."
                                                              [:br]
                                                              [:br]
                                                              [:strong "Power Line Ignition Rate"]
                                                              " - The estimated number of fires that could be sparked per mile of power line each hour, based on current weather and conditions."]
                                                 :options    (array-map
                                                              :times-burned    {:opt-label    "Relative burn probability"
                                                                                :filter-set   #{"fire-risk-forecast" "times-burned"}
                                                                                :units        "Times"
                                                                                :disabled-for all-utility-companies-planning}
                                                              :impacted        {:opt-label    "Impacted structures"
                                                                                :filter-set   #{"fire-risk-forecast" "impacted-structures"}
                                                                                :units        "Structures"
                                                                                :disabled-for all-utility-companies-planning}
                                                              :fire-area       {:opt-label    "Fire area"
                                                                                :filter-set   #{"fire-risk-forecast" "fire-area"}
                                                                                :units        "Acres"
                                                                                :disabled-for all-utility-companies-planning}
                                                              :fire-volume     {:opt-label    "Fire volume"
                                                                                :filter-set   #{"fire-risk-forecast" "fire-volume"}
                                                                                :disabled-for all-utility-companies-planning
                                                                                :units        "Acre-ft"}
                                                              :crown-fire-area {:opt-label    "Crown fire area"
                                                                                :filter-set   #{"fire-risk-forecast" "crown-fire-area"}
                                                                                :units        "Acres"
                                                                                :disabled-for (set/union all-utility-companies all-utility-companies-planning #{:tlines})}
                                                              :plignrate       {:opt-label    "Power line ignition rate"
                                                                                :filter-set   #{"fire-risk-forecast" "plignrate"}
                                                                                :units        "Ignitions/line-mi/hr"
                                                                                :disabled-for (set/union all-utility-companies all-utility-companies-planning #{:all :tlines})}
                                                              :area-p          {:opt-label    "Fire area percentile"
                                                                                :filter-set   #{"fire-risk-planning" "area-p"}
                                                                                :units        "%"
                                                                                :time-slider? false
                                                                                :disabled-for (conj all-utility-companies :all :tlines)}
                                                              :struct-p        {:opt-label    "Structure consequence percentile"
                                                                                :filter-set   #{"fire-risk-planning" "struct-p"}
                                                                                :units        "%"
                                                                                :time-slider? false
                                                                                :disabled-for (conj all-utility-companies :all :tlines)}
                                                              :timber-p        {:opt-label    "Timber consequence percentile"
                                                                                :filter-set   #{"fire-risk-planning" "timber-p"}
                                                                                :units        "%"
                                                                                :time-slider? false
                                                                                :disabled-for (conj all-utility-companies :all :tlines)}
                                                              :comp-p          {:opt-label    "Composite consequence percentile"
                                                                                :filter-set   #{"fire-risk-planning" "comp-p"}
                                                                                :units        "%"
                                                                                :time-slider? false
                                                                                :disabled-for (conj all-utility-companies :all :tlines)})}
                                    :pattern    {:opt-label  "Ignition Pattern"
                                                 :hover-text [:p {:style {:margin-bottom "0"}}
                                                              "Choose where the simulated fires start. Each pattern tests a different kind of fire so you can see how risk changes."
                                                              [:br]
                                                              [:br]
                                                              [:strong "Human Caused"]
                                                              " - Simulates fires started by people, such as equipment, vehicles, or campfires. Lightning is not included."
                                                              [:br]
                                                              [:br]
                                                              [:strong "Transmission Lines/Overhead Lines"]
                                                              " - Simulates fires starting near overhead power lines to show the potential risk and consequences for electric utilities."]
                                                 :options    {:all    {:opt-label    "All-cause fires"
                                                                       :auto-zoom?   true
                                                                       :filter       "all"
                                                                       :disabled-for #{:plignrate :area-p :struct-p :timber-p :comp-p}}
                                                              :tlines {:opt-label    "Transmission lines"
                                                                       :auto-zoom?   true
                                                                       :filter       "tlines"
                                                                       :clear-point? true
                                                                       :disabled-for #{:crown-fire-area :plignrate :area-p :struct-p :timber-p :comp-p}}}}
                                    :fuel       {:opt-label  "Fuel"
                                                 :hover-text [:p {:style {:margin-bottom "0"}}
                                                              "Source of surface and canopy fuel inputs:"
                                                              [:br]
                                                              [:br]
                                                              [:a {:href   "https://landfire.gov"
                                                                   :target "_blank"}
                                                               "LANDFIRE"]
                                                              " at 30 m resolution. For more detailed version descriptions, please visit "
                                                              [:a {:href   "https://landfire.gov/version_download.php"
                                                                   :target "_blank"}
                                                               "this link"]
                                                              " and click the \"LF Version Descriptions\" button."]
                                                 :options    {:landfire {:opt-label "LANDFIRE 2.6.0"
                                                                         :filter    "landfire"}}}
                                    :model      {:opt-label  "Model"
                                                 :hover-text [:p {:style {:margin-bottom "0"}}
                                                              "Computer fire spread model used to generate active fire and risk forecasts."
                                                              [:br]
                                                              [:br]
                                                              [:strong "ELMFIRE"]
                                                              " (Eulerian Level Set Model of FIRE spread) is a cloud-based deterministic fire model developed by Chris Lautenberger at Reax Engineering. Details on its mathematical implementation have been published in Fire Safety Journal ("
                                                              [:a {:href   "https://doi.org/10.1016/j.firesaf.2013.08.014"
                                                                   :target "_blank"}
                                                               "https://doi.org/10.1016/j.firesaf.2013.08.014"]
                                                              ")."]
                                                 :options    {:elmfire {:opt-label "ELMFIRE"
                                                                        :filter    "elmfire"}}}
                                    :model-init {:opt-label  "Forecast Start Time"
                                                 :hover-text "Hundreds of millions of fires are ignited across California at various times in the future and their spread is modeled under forecasted weather conditions. Data are refreshed each day at approximately 5 AM PDT."
                                                 :options    {:loading {:opt-label "Loading..."}}}}}
   :active-fire  {:opt-label       "Active Fires"
                  :underlays       (merge common-underlays
                                          near-term-forecast-underlays
                                          {:isochrones {:opt-label        "Modeled fire extent"
                                                        :z-index          125
                                                        :filter-set       #{"isochrones"}
                                                        :dependent-inputs [:fire-name :burn-pct :fuel :model :model-init]
                                                        :disabled-for     #{:active-fires :combined}
                                                        :geoserver-key    :trinity}})
                  :block-info?     true
                  :reverse-legend? true
                  :time-slider?    true
                  :hover-text      "See where current wildfires could spread over the next 7 days. Compare several possible scenarios to see how fast a fire might move, how tall its flames could be, and whether it could reach the treetops."
                  ;; NOTE: array-map is used to preserve insertion order. With 9+ entries a
                  ;; map literal becomes an unordered hash-map, which would scramble the
                  ;; collapsible-panel render order of these params.
                  :params          (array-map
                                    :fire-name       {:opt-label      "Fire Name"
                                                      :sort?          true
                                                      :hover-text     "Provides a list of active fires for which forecasts are available. To zoom to a specific fire, select it from the dropdown menu."
                                                      :default-option :active-fires
                                                      :resets         {:match-drop-name :none}
                                                      :options        {:none         {:opt-label "\u2014"
                                                                                      :hidden?   true}
                                                                       :active-fires {:opt-label            "*All Active Fires"
                                                                                      :style-fn             :default
                                                                                      :exclusive-filter-set #{"fire-detections" "active-fires"}
                                                                                      :auto-zoom?           true
                                                                                      :time-slider?         false
                                                                                      :geoserver-key        :shasta}}}
                                    :match-drop-name {:opt-label      "Match Drop"
                                                      :sort?          true
                                                      :hidden?        true
                                                      :hover-text     "Select a match drop fire to view."
                                                      :default-option :none
                                                      :resets         {:fire-name :none}
                                                      :options        {:none {:opt-label "None"}}}
                                    :output     {:opt-label  "Output"
                                                 :hover-text "Available outputs are fire location, crown fire type (surface fire, passive, or active), flame length (ft), and surface fire spread rate (ft/min). Time can be advanced with the slider centered below."
                                                 :options    {:burned          {:opt-label       "Forecasted fire location"
                                                                                :filter          "hours-since-burned"
                                                                                :units           ""
                                                                                :disabled-for    #{:combined}
                                                                                :reverse-legend? false}
                                                              ;; Second, so it is what choosing Combined switches Forecasted fire
                                                              ;; location to. Shown only to admins, like Combined itself.
                                                              :burn-probability {:opt-label   "Burn Probability"
                                                                                :filter      "burn-probability"
                                                                                :units       "%"
                                                                                :hidden?     true
                                                                                :enabled-for #{:combined}}
                                                              :crown-fire      {:opt-label       "Crown Fire"
                                                                                :filter          "crown-fire"
                                                                                :units           ""
                                                                                :reverse-legend? false}
                                                              :flame-length    {:opt-label    "Flame Length"
                                                                                :filter       "flame-length"
                                                                                :units        "ft"
                                                                                :disabled-for #{:cawfe}}
                                                              :spread-rate     {:opt-label "Spread Rate"
                                                                                :filter    "spread-rate"
                                                                                :units     "ft/min"}}}
                                    ;; CAWFE is one deterministic run, so it has no ensemble to take a
                                    ;; percentile of. The dropdown is hidden for it and the selection falls
                                    ;; to :not-applicable, which contributes no filter to the layer lookup.
                                    :burn-pct   {:opt-label      "Predicted Fire Size"
                                                 :default-option :50
                                                 :hidden?        #(= :cawfe (:model %))
                                                 :hover-text     "Each fire forecast is an ensemble of 1,000 separate simulations to account for uncertainty in model inputs. This leads to a range of predicted fire sizes, five of which can be selected from the dropdown menu."
                                                 :options        {:90             {:opt-label    "Largest (90th percentile)"
                                                                                   :filter       "90"
                                                                                   :disabled-for #{:cawfe}}
                                                                  :70             {:opt-label    "Larger (70th percentile)"
                                                                                   :filter       "70"
                                                                                   :disabled-for #{:cawfe}}
                                                                  :50             {:opt-label    "Median (50th percentile)"
                                                                                   :filter       "50"
                                                                                   :disabled-for #{:cawfe}}
                                                                  :30             {:opt-label    "Smaller (30th percentile)"
                                                                                   :filter       "30"
                                                                                   :disabled-for #{:cawfe}}
                                                                  :10             {:opt-label    "Smallest (10th percentile)"
                                                                                   :filter       "10"
                                                                                   :disabled-for #{:cawfe}}
                                                                  :not-applicable {:opt-label   "Not applicable"
                                                                                   :enabled-for #{:cawfe}}}}
                                    ;; Hidden for CAWFE, which carries its fuels inside the model run and
                                    ;; publishes no fuel-source segment for the layer lookup to match on.
                                    :fuel       {:opt-label  "Fuels"
                                                 :hidden?    #(= :cawfe (:model %))
                                                 :hover-text [:p {:style {:margin-bottom "0"}}
                                                              "Source of surface and canopy fuel inputs:"
                                                              [:br]
                                                              [:br]
                                                              [:strong "LANDFIRE"]
                                                            " –  Stock data provided by "
                                                            [:a {:href   "https://landfire.gov"
                                                                 :target "_blank"}
                                                             "LANDFIRE"]
                                                            " at 30 m resolution. For more detailed version descriptions, please visit "
                                                            [:a {:href   "https://landfire.gov/version_download.php"
                                                                 :target "_blank"}
                                                             "this link"]
                                                            " and click the \"LF Version Descriptions\" button."
                                                              ]
                                                 :options    {:landfire       {:opt-label    "LANDFIRE 2.6.0"
                                                                                :filter       "landfire"
                                                                                :disabled-for #{:cawfe}}
                                                              :not-applicable {:opt-label   "Not applicable"
                                                                               :enabled-for #{:cawfe}}}}
                                    :weather    {:opt-label  "Weather Model"
                                                 :hover-text [:p {:style {:margin-bottom "0"}}
                                                              [:strong "Hybrid"]
                                                              " - Blend of HRRR, RRFS, and GFS 0.125\u00B0 to 8 days."
                                                              [:br]
                                                              [:br]
                                                              [:strong "RRFS"]
                                                              " - the Rapid Refresh Forecast System at 13 km, which CAWFE downscales and then couples to the fire."]
                                                 ;; Neither option filters anything; this dropdown only reports which
                                                 ;; forecast drove the run, so each model shows its own.
                                                 :options    {:hybrid {:opt-label    "Hybrid"
                                                                       :disabled-for #{:cawfe}}
                                                              :rrfs   {:opt-label   "RRFS"
                                                                       :enabled-for #{:cawfe}}}}
                                    ;; Inert rather than hidden for CAWFE: the match drop picks the model,
                                    ;; but the panel should still say which one is running so a CAWFE drop
                                    ;; reads differently from a LANDFIRE one at a glance.
                                    :model      {:opt-label  "Model"
                                                 :disabled   #(= :cawfe (:model %))
                                                 :hover-text [:p {:style {:margin-bottom "0"}}
                                                              [:strong "ELMFIRE"]
                                                              " (Eulerian Level Set Model of FIRE spread) is a cloud-based deterministic fire model developed by Chris Lautenberger at Reax Engineering. Details on its mathematical implementation have been published in Fire Safety Journal ("
                                                              [:a {:href   "https://doi.org/10.1016/j.firesaf.2013.08.014"
                                                                   :target "_blank"}
                                                               "https://doi.org/10.1016/j.firesaf.2013.08.014"]
                                                              ")."
                                                              [:br]
                                                              [:br]
                                                              [:a {:href   "https://pypi.org/project/pyretechnics/"
                                                                   :target "_blank"}
                                                               [:strong "Pyretechnics"]]
                                                              " is an "
                                                              [:a {:href   "https://github.com/pyregence/pyretechnics/ "
                                                                   :target "_blank"}
                                                               "open source library"]
                                                              ", created by the PyreCast team, that provides modules for surface, crown, and spot fire behavior along with areal burning and fire perimeter tracking. In PyreCast, it is configured to run using a novel implementation of the Eulerian Level Set Model of Fire Spread, similar to the ELMFIRE model. Pyretechnics documentation can be found on its official documentation "
                                                              [:a {:href  "https://pyregence.github.io/pyretechnics/"
                                                                   :target "_blank"}
                                                               "site"]
                                                              "."
                                                              [:br]
                                                              [:br]
                                                              [:strong "CAWFE"]
                                                              " (Coupled Atmosphere-Wildland Fire Environment) downscales the RRFS forecast and simulates how the fire feeds back on the local weather, so the fire's own heat shapes the winds that drive it. It runs a single deterministic simulation rather than an ensemble, so there is no predicted fire size to choose, and it takes considerably longer to finish."]
                                                 :options    {:elmfire      {:opt-label "ELMFIRE"
                                                                             :filter    "elmfire"}
                                                              :pyretechnics {:enabled?  #(feature-enabled? :pyretechnics)
                                                                             :opt-label "Pyretechnics (Beta)"
                                                                             :filter    "pyretec"}
                                                              ;; Shown so the dropdown can display it while a CAWFE drop is
                                                              ;; selected, but never pickable: a match drop is run by one
                                                              ;; model and its option selects this through :resets, so the
                                                              ;; entry greys out whenever anything else is selected.
                                                              :cawfe        {:enabled?     #(feature-enabled? :cawfe)
                                                                             :disabled-for #{:elmfire :pyretechnics}
                                                                             :opt-label    "CAWFE"
                                                                             :filter       "cawfe"}}}
                                    :model-init {:opt-label  "Forecast Start Time"
                                                 :hover-text "This shows the date and time (24 hour time) from which the prediction starts. To view a different start time, select one from the dropdown menu. This data is automatically updated when active fires are sensed by satellites."
                                                 :disabled   (fn [selected-set]
                                                               (some (->> selected-set
                                                                          (vals)
                                                                          (filter keyword?)
                                                                          (set))
                                                                     #{:active-fires}))
                                                 :options    {:loading {:opt-label "Loading..."}}})}
   :psps-zonal   {:opt-label       "PSPS"
                  :filter          "psps-zonal"
                  :geoserver-key   :parrot06
                  :underlays       (merge common-underlays near-term-forecast-underlays)
                  :reverse-legend? true
                  :time-slider?    true
                  :hover-text      "Public Safety Power Shutoffs (PSPS) zonal statistics."
                  :params          {:quantity   {:opt-label  "Zonal Quantity"
                                                 :hover-text [:<>
                                                              [:p {:style {:margin-bottom "0"}}
                                                               "Public Safety Power Shutoffs (PSPS) Zonal Quantity. Options include:"
                                                               [:br]
                                                               [:br]
                                                               [:strong "Impacted Structures"]
                                                               " - Approximate number of residential structures within fire perimeter for fires starting at specific location and time in the future."
                                                               [:br]
                                                               [:br]
                                                               [:strong "Fire Area"]
                                                               " - Modeled fire size in acres by ignition location and time of ignition."
                                                               [:br]
                                                               [:br]
                                                               [:strong "Fire Volume"]
                                                               " - Modeled fire volume (fire area in acres multiplied by flame length in feet) by ignition location and time of ignition."
                                                               [:br]
                                                               [:br]
                                                               [:strong "Power Line Ignition Rate"]
                                                               " - Estimated power line ignition rate in ignitions per line-mile per hour."
                                                               [:br]
                                                               [:br]
                                                               [:strong "Fosberg Fire Weather Index (FFWI)"]
                                                               " - A fuel-independent measure of potential spread rate based on wind speed, relative humidity, and temperature."
                                                               [:br]
                                                               [:br]
                                                               [:strong "Firebrand Ignition Probability"]
                                                               " - An estimate of the probability that a burning ember could ignite a receptive fuel bed based on its temperature and moisture content."
                                                               [:br]
                                                               [:br]
                                                               [:strong "Hot-Dry-Windy Index"]
                                                               " - A measure of how hot, dry, and windy the lower atmosphere is, which are the conditions that make wildfires hard to manage."
                                                               [:br]
                                                               [:br]
                                                               [:strong "Vapor Pressure Deficit"]
                                                               " - The difference between how much moisture the air can hold and how much it holds. Higher values dry fuels faster."]
                                                              [:div {:style {:margin-top 10}}
                                                               [:hr]
                                                               [:strong "Note"]
                                                               ": The impacted structrures, fire area, fire volume, and power line ignition rate quantities are only available with the ELMFIRE model."]]
                                                 :options    (array-map
                                                              :str   {:opt-label    "Impacted structures"
                                                                      :units        "Structures"
                                                                      :disabled-for psps-weather-models}
                                                              :area  {:opt-label    "Fire area"
                                                                      :units        "Acres"
                                                                      :disabled-for psps-weather-models}
                                                              :vol   {:opt-label    "Fire volume"
                                                                      :units        "Acre-ft"
                                                                      :disabled-for psps-weather-models}
                                                              :pligr {:opt-label    "Power line ignition rate"
                                                                      :units        "Ignitions/line-mi/hr"
                                                                      :disabled-for psps-weather-models}
                                                              :ws    {:opt-label    "Sustained wind speed"
                                                                      :units        "mph"
                                                                      :disabled-for #{:m}}
                                                              :wg    {:opt-label    "Wind gust"
                                                                      :units        "mph"
                                                                      :disabled-for #{:m}}
                                                              :wd    {:opt-label    "Wind direction"
                                                                      :units        "\u00B0"
                                                                      :disabled-for #{:m}}
                                                              :ffwi  {:opt-label    "Fosberg Fire Weather Index"
                                                                      :units        ""
                                                                      :disabled-for #{:m}}
                                                              :rh    {:opt-label    "Relative humidity"
                                                                      :units        "%"
                                                                      :disabled-for #{:m}}
                                                              :tmpf  {:opt-label    "Temperature (\u00B0F)"
                                                                      :units        "\u00B0F"
                                                                      :disabled-for #{:m}}
                                                              :pign  {:opt-label    "Firebrand ignition probability"
                                                                      :units        "%"
                                                                      :disabled-for #{:m}}
                                                              :hdw   {:opt-label    "Hot-Dry-Windy Index"
                                                                      :units        ""
                                                                      :disabled-for #{:m}}
                                                              :vpd   {:opt-label    "Vapor pressure deficit"
                                                                      :units        "hPa"
                                                                      :disabled-for #{:m}})}
                                    :statistic  {:opt-label      "Statistic"
                                                 :hover-text     "Options are minimum, mean, or maximum."
                                                 :default-option :a
                                                 :options        {:l {:opt-label "Minimum"
                                                                      :filter    "deenergization-zones"}
                                                                  :a {:opt-label "Mean"
                                                                      :filter    "deenergization-zones"}
                                                                  :h {:opt-label "Maximum"
                                                                      :filter    "deenergization-zones"}}}
                                    :model      {:opt-label  "Model"
                                                 :hover-text [:p {:style {:margin-bottom "0"}}
                                                              [:strong "ELMFIRE"]
                                                              " (Eulerian Level Set Model of FIRE spread) is a cloud-based deterministic fire model developed by Chris Lautenberger at Reax Engineering. Details on its mathematical implementation have been published in Fire Safety Journal ("
                                                              [:a {:href   "https://doi.org/10.1016/j.firesaf.2013.08.014"
                                                                   :target "_blank"}
                                                               "https://doi.org/10.1016/j.firesaf.2013.08.014"]
                                                              ")."
                                                              [:br]
                                                              [:br]
                                                              [:strong "HRRR"]
                                                              " - High Resolution Rapid Refresh at 3 km resolution to 48 hours."
                                                              [:br]
                                                              [:br]
                                                              [:strong "GFS 0.125\u00B0"]
                                                              " - Global Forecast System at 0.125\u00B0 (approx 13 km) resolution to 16 days."
                                                              [:br]
                                                              [:br]
                                                              [:strong "GFS 0.250\u00B0"]
                                                              " - Global Forecast System at 0.250\u00B0 (approx 26 km) resolution to 16 days."
                                                              [:br]
                                                              [:br]
                                                              [:strong "NBM"]
                                                              " - National Blend of Models at 2.5 km to 11 days."
                                                              [:br]
                                                              [:br]
                                                              [:strong "ECMWF"]
                                                              " - European Centre for Medium-Range Weather Forecasts model."
                                                              [:br]
                                                              [:br]
                                                              [:strong "ADSWRF"]
                                                              " - Forecast derived from the ECMWF model."
                                                              [:br]
                                                              [:br]
                                                              [:strong "CANSAC WRF"]
                                                              " - California and Nevada Smoke and Air Committee (CANSAC) Weather Research and Forecasting (WRF) forecast model from Desert Research Institute."
                                                              [:br]
                                                              [:br]
                                                              [:strong "Hybrid"]
                                                              " - Blend of HRRR, RRFS, and GFS 0.125\u00B0 to 8 days."
                                                              [:br]
                                                              [:br]
                                                              [:strong "RRFS"]
                                                              " - Rapid Refresh Forecast System at 3 km to 84 hours."
                                                              [:br]
                                                              [:br]
                                                              [:strong "NDFD"]
                                                              " - National Digital Forecast Database from the National Weather Service."
                                                              [:br]
                                                              [:br]
                                                              [:strong "HRDPS"]
                                                              " - Canadian High Resolution Deterministic Prediction System at 2.5 km to 48 hours."
                                                              [:br]
                                                              [:br]
                                                              [:strong "RDPS"]
                                                              " - Canada Regional Deterministic Prediction System at 10 km to 84 hours."
                                                              [:br]
                                                              [:br]
                                                              [:strong "GDPS"]
                                                              " - Canadian Global Deterministic Predictive System at 15 km to 10 days."
                                                              [:br]
                                                              [:br]
                                                              [:strong "Hybrid Canada"]
                                                              " - Blend of HRDPS, RDPS, and GDPS to 8 days."]
                                                 :options    (array-map
                                                              :m      {:opt-label "ELMFIRE"}
                                                              :r      {:opt-label "HRRR"}
                                                              :rr     {:opt-label "RRFS"}
                                                              :g1     {:opt-label "GFS 0.125\u00B0"}
                                                              :g2     {:opt-label "GFS 0.250\u00B0"}
                                                              :b      {:opt-label "NBM"}
                                                              :n      {:opt-label "NDFD"}
                                                              :e      {:opt-label "ECMWF"}
                                                              :adswrf {:opt-label "ADSWRF"}
                                                              :c      {:opt-label "CANSAC WRF"}
                                                              :y      {:opt-label "Hybrid"}
                                                              :hd     {:opt-label "HRDPS"}
                                                              :rd     {:opt-label "RDPS"}
                                                              :gd     {:opt-label "GDPS"}
                                                              :yc     {:opt-label "Hybrid Canada"})}
                                    :utility    {:opt-label  "Utility Company"
                                                 :hover-text "The utility company associated with the displayed zonal statistics."
                                                 :options    {:loading {:opt-label "Loading..."}}}
                                    :model-init {:opt-label  "Forecast Start Time"
                                                 :hover-text "Start time for forecast cycle, new data comes every 6 hours."
                                                 :options    {:loading {:opt-label "Loading..."}}}}}})

(def near-term-forecast-layers
  "All layers added in addition to the default Mapbox layers and their
   associated metadata for the near term forecast.

   forecast-layer? - Layers corresponding to a forecast. Excludes layers such as fire-cameras and underlays."
  {:fire-spread-forecast  {:forecast-layer? true}
   :match-drop-forecast   {:forecast-layer? true}
   :fire-active           {:forecast-layer? true}
   :fire-active-labels    {:forecast-layer? true}
   :fire-detections       {:forecast-layer? false}
   :fire-risk-forecast    {:forecast-layer? true}
   :fire-risk-planning    {:forecast-layer? true}
   :fire-weather-forecast {:forecast-layer? true}
   :fuels-and-topography  {:forecast-layer? true}
   :fire-history          {:forecast-layer? false}
   :fire-history-labels   {:forecast-layer? false}
   :isochrones            {:forecast-layer? false}
   :psps-static           {:forecast-layer? false}
   :psps-zonal            {:forecast-layer? true}
   :red-flag              {:forecast-layer? false}
   :fire-cameras          {:forecast-layer? false}})

;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;
;; WG4 Forecast
;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;

(def long-term-forecast-options
  {:fire-scenarios {:opt-label        "Fire Scenarios"
                    :filter           "climate_FireSim"
                    :geoserver-key    :pyreclimate
                    :underlays        common-underlays
                    :hover-text       "Wildfire scenario projections for area burned with varied emissions and population scenarios."
                    :reverse-legend?  true
                    :block-info?      false
                    :time-slider?     true
                    :disable-camera?  true
                    :disable-flag?    true
                    :disable-history? true
                    :params           {:model      {:opt-label  "Global Climate Model"
                                                    :hover-text "Four climate models selected by the California's Climate Action Team as priority models for research contributing to California's Fourth Climate Change Assessment.\n
                                                                 Projected future climate from these four models can be described as producing:
                                                                 HadGEM2-ES - A warmer/dry simulation
                                                                 CNRM-CM5 - A cooler/wetter simulation
                                                                 CanESM2 - An average simulation
                                                                 MIROC5 - A model that is most unlike the first three to offer the best coverage of different possibilities."
                                                    :auto-zoom? true
                                                    :options    {:can-esm2   {:opt-label "CanESM2"
                                                                              :filter    "CanESM2"
                                                                              :units     "ha"}
                                                                 :hadgem2-es {:opt-label "HadGEM2-ES"
                                                                              :filter    "HadGEM2-ES"
                                                                              :units     "ha"}
                                                                 :cnrm-cm5   {:opt-label "CNRM-CM5"
                                                                              :filter    "CNRM-CM5"
                                                                              :units     "ha"}
                                                                 :miroc5     {:opt-label "MIROC5"
                                                                              :filter    "MIROC5"
                                                                              :units     "ha"}}}
                                       :prob       {:opt-label  "RCP Scenario"
                                                    :hover-text "Representative Concentration Pathway (RCP) is the greenhouse gas concentration trajectory adopted by the IPCC.\n
                                                                 Options include:
                                                                 4.5 - emissions start declining starting in 2045 to reach half the levels of CO2 of 2050 by 2100.
                                                                 8.5 - emissions keep rising throughout the 2100."
                                                    :options    {:p45 {:opt-label "4.5"
                                                                       :filter    "45"
                                                                       :units     ""}
                                                                 :p85 {:opt-label "8.5"
                                                                       :filter    "85"
                                                                       :units     ""}}}
                                       :measure    {:opt-label  "Population Growth Scenario"
                                                    :hover-text "Vary population growth."
                                                    :options    {:bau  {:opt-label "Central"
                                                                        :filter    "bau"
                                                                        :units     ""}
                                                                 :high {:opt-label "High"
                                                                        :filter    "H"
                                                                        :units     ""}
                                                                 :low  {:opt-label "Low"
                                                                        :filter    "L"
                                                                        :units     ""}}}
                                       :model-init {:opt-label  "Scenario Year"
                                                    :hover-text "Year"
                                                    :options    {:loading {:opt-label "Loading..."}}}}}})

(def long-term-forecast-layers
  "All layers added in addition to the default Mapbox layers and their
   associated metadata for the loading term forecast.

   forecast-layer? - Layers corresponding to a forecast. Excludes layers such as fire-cameras."
  {:climate      {:forecast-layer? true}
   :fire-cameras {:forecast-layer? false}
   :red-flag     {:forecast-layer? false}})

;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;
;; Forecast Configuration
;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;

(def ^:private forecasts {:near-term {:options-config near-term-forecast-options
                                      :layers         near-term-forecast-layers}
                          :long-term {:options-config long-term-forecast-options
                                      :layers         long-term-forecast-layers}})

(defn get-forecast
  "Retrieves the forecast options and default tab."
  [forecast-type]
  {:pre [(contains? #{:long-term :near-term} forecast-type)]}
  (forecast-type forecasts))

;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;
;; Fire Behavior Fuel Model lookup table
;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;

(def fbfm40-lookup {91    {:label       "NB1"
                           :fuel-type   "Non-burnable"
                           :description "Urban or suburban development; insufficient wildland fuel to carry wildland fire."}
                    92    {:label       "NB2"
                           :fuel-type   "Non-burnable"
                           :description "Snow/ice."}
                    93    {:label       "NB3"
                           :fuel-type   "Non-burnable"
                           :description "Agricultural field, maintained in nonburnable condition."}
                    98    {:label       "NB8"
                           :fuel-type   "Non-burnable"
                           :description "Open water."}
                    99    {:label       "NB9"
                           :fuel-type   "Non-burnable"
                           :description "Bare ground."}
                    101   {:label       "GR1"
                           :fuel-type   "Grass"
                           :description "Grass is short, patchy, and possibly heavily grazed. Spread rate moderate; flame length low."}
                    102   {:label       "GR2"
                           :fuel-type   "Grass"
                           :description "Moderately coarse continuous grass, average depth about 1 foot. Spread rate high; flame length moderate."}
                    103   {:label       "GR3"
                           :fuel-type   "Grass"
                           :description "Very coarse grass, average depth about 2 feet. Spread rate high; flame length moderate."}
                    104   {:label       "GR4"
                           :fuel-type   "Grass"
                           :description "Moderately coarse continuous grass, average depth about 2 feet. Spread rate very high; flame length high."}
                    105   {:label       "GR5"
                           :fuel-type   "Grass"
                           :description "Dense, coarse grass, average depth about 1 to 2 feet. Spread rate very high; flame length high."}
                    106   {:label       "GR6"
                           :fuel-type   "Grass"
                           :description "Dryland grass about 1 to 2 feet tall. Spread rate very high; flame length very high."}
                    107   {:label       "GR7"
                           :fuel-type   "Grass"
                           :description "Moderately coarse continuous grass, average depth about 3 feet. Spread rate very high; flame length very high."}
                    108   {:label       "GR8"
                           :fuel-type   "Grass"
                           :description "Heavy, coarse, continuous grass 3 to 5 feet tall. Spread rate very high; flame length very high."}
                    109   {:label       "GR9"
                           :fuel-type   "Grass"
                           :description "Very heavy, coarse, continuous grass 5 to 8 feet tall. Spread rate extreme; flame length extreme."}
                    121   {:label       "GS1"
                           :fuel-type   "Grass-Shrub"
                           :description "Shrubs are about 1 foot high, low grass load. Spread rate moderate; flame length low."}
                    122   {:label       "GS2"
                           :fuel-type   "Grass-Shrub"
                           :description "Shrubs are 1 to 3 feet high, moderate grass load. Spread rate high; flame length moderate."}
                    123   {:label       "GS3"
                           :fuel-type   "Grass-Shrub"
                           :description "Moderate grass/shrub load, average grass/shrub depth less than 2 feet. Spread rate high; flame length moderate."}
                    124   {:label       "GS4"
                           :fuel-type   "Grass-Shrub"
                           :description "Heavy grass/shrub load, depth greater than 2 feet. Spread rate high; flame length very high."}
                    141   {:label       "SH1"
                           :fuel-type   "Shrub"
                           :description "Low shrub fuel load, fuelbed depth about 1 foot; some grass may be present. Spread rate very low; flame length very low."}
                    142   {:label       "SH2"
                           :fuel-type   "Shrub"
                           :description "Moderate fuel load (higher than SH1), depth about 1 foot, no grass fuel present. Spread rate low; flame length low."}
                    143   {:label       "SH3"
                           :fuel-type   "Shrub"
                           :description "Moderate shrub load, possibly with pine overstory or herbaceous fuel, fuel bed depth 2 to 3 feet. Spread rate low; flame length low."}
                    144   {:label       "SH4"
                           :fuel-type   "Shrub"
                           :description "Low to moderate shrub and litter load, possibly with pine overstory, fuel bed depth about 3 feet. Spread rate high; flame length moderate."}
                    145   {:label       "SH5"
                           :fuel-type   "Shrub"
                           :description "Heavy shrub load, depth 4 to 6 feet. Spread rate very high; flame length very high."}
                    146   {:label       "SH6"
                           :fuel-type   "Shrub"
                           :description "Dense shrubs, little or no herb fuel, depth about 2 feet. Spread rate high; flame length high."}
                    147   {:label       "SH7"
                           :fuel-type   "Shrub"
                           :description "Very heavy shrub load, depth 4 to 6 feet. Spread rate lower than SH5, but flame length similar. Spread rate high; flame length very high."}
                    148   {:label       "SH8"
                           :fuel-type   "Shrub"
                           :description "Dense shrubs, little or no herb fuel, depth about 3 feet. Spread rates high; flame length high."}
                    149   {:label       "SH9"
                           :fuel-type   "Shrub"
                           :description "Dense, finely branched shrubs with significant fine dead fuel, about 4 to 6 feet tall; some herbaceous fuel may be present. Spread rate high, flame length very high."}
                    161   {:label       "TU1"
                           :fuel-type   "Timber-Understory"
                           :description "Fuelbed is low load of grass and/or shrub with litter. Spread rate low; flame length low."}
                    162   {:label       "TU2"
                           :fuel-type   "Timber-Understory"
                           :description "Fuelbed is moderate litter load with shrub component. Spread rate moderate; flame length low."}
                    163   {:label       "TU3"
                           :fuel-type   "Timber-Understory"
                           :description "Fuelbed is moderate litter load with grass and shrub components. Spread rate high; flame length moderate."}
                    164   {:label       "TU4"
                           :fuel-type   "Timber-Understory"
                           :description "Fuelbed is short conifer trees with grass or moss understory. Spread rate moderate; flame length moderate."}
                    165   {:label       "TU5"
                           :fuel-type   "Timber-Understory"
                           :description "Fuelbed is high load conifer litter with shrub understory. Spread rate moderate; flame length moderate."}
                    181   {:label       "TL1"
                           :fuel-type   "Timber-Litter"
                           :description "Light to moderate load, fuels 1 to 2 inches deep. Spread rate very low; flame length very low."}
                    182   {:label       "TL2"
                           :fuel-type   "Timber-Litter"
                           :description "Low load, compact. Spread rate very low; flame length very low."}
                    183   {:label       "TL3"
                           :fuel-type   "Timber-Litter"
                           :description "Moderate load conifer litter. Spread rate very low; flame length low."}
                    184   {:label       "TL4"
                           :fuel-type   "Timber-Litter"
                           :description "Moderate load, includes small diameter downed logs. Spread rate low; flame length low."}
                    185   {:label       "TL5"
                           :fuel-type   "Timber-Litter"
                           :description "High load conifer litter; light slash or mortality fuel. Spread rate low; flame length low."}
                    186   {:label       "TL6"
                           :fuel-type   "Timber-Litter"
                           :description "Moderate load, less compact. Spread rate moderate; flame length low."}
                    187   {:label       "TL7"
                           :fuel-type   "Timber-Litter"
                           :description "Heavy load, includes larger diameter downed logs. Spread rate low; flame length low."}
                    188   {:label       "TL8"
                           :fuel-type   "Timber-Litter"
                           :description "Moderate load and compactness may include small amount of herbaceous load. Spread rate moderate; flame length low."}
                    189   {:label       "TL9"
                           :fuel-type   "Timber-Litter"
                           :description "Very high load broadleaf litter; heavy needle-drape in otherwise sparse shrub layer. Spread rate moderate; flame length moderate."}
                    201   {:label       "SB1"
                           :fuel-type   "Slash-Blowdown"
                           :description "Fine fuel load is 10 to 20 tons/acre, weighted toward fuels 1 to 3 inches diameter class, depth is less than 1 foot. Spread rate moderate; flame length low."}
                    202   {:label       "SB2"
                           :fuel-type   "Slash-Blowdown"
                           :description "Fine fuel load is 7 to 12 tons/acre, evenly distributed across 0 to 0.25, 0.25 to 1, and 1 to 3 inch diameter classes, depth is about 1 foot. Spread rate moderate; flame length moderate. Blowdown is scattered, with many trees still standing. Spread rate moderate; flame length moderate."}
                    203   {:label       "SB3"
                           :fuel-type   "Slash-Blowdown"
                           :description "Fine fuel load is 7 to 12 tons/acre, weighted toward 0 to 0.25 inch diameter class, depth is more than 1 foot. Spread rate high; flame length high. Blowdown is moderate, trees compacted to near the ground. Spread rate high; flame length high."}
                    204   {:label       "SB4"
                           :fuel-type   "Slash-Blowdown"
                           :description "Blowdown is total, fuelbed not compacted, foliage still attached. Spread rate very high; flame length very high."}})

;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;
;; Fire Behaviour Prediction (FBP) System fuel type lookup table
;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;

(comment
  "fbp-lookup is keyed by the integer raster values in fbp.tif, per the
   LF2025_CFFDRS.csv attribute table crosswalk. Two gaps remain, flagged inline
   with TODO descriptions: value 12 (D-2, standalone) and value 13 (D-1/D-2
   combined) have no official short description in the source FBP fuels table --
   fill these in from the CFFDRS FBP System Guide if a more precise Point Info
   Tool blurb is wanted.")

(def fbp-lookup {-9999 {:label       "Fill-NoData"
                        :fuel-type   "Fill-NoData"
                        :description "No data; outside CFFDRS 2024 coverage area."}
                 1     {:label       "Spruce-Lichen Woodland"
                        :fuel-type   "C-1"
                        :description "Open conifer stand of varying heights. Branches reach to the ground. Lichens thickly cover open floor. Open conifer stand of varying heights. Branches reach to the ground."}
                 2     {:label       "Boreal Spruce"
                        :fuel-type   "C-2"
                        :description "Pure, moderately dense conifer stand. Branches reach to the ground. Lichens cover dead branches. Thick ground layer of organics."}
                 3     {:label       "Mature Jack or Lodgepole Pine"
                        :fuel-type   "C-3"
                        :description "Dense stand of mature conifers. Smaller trees grow beneath thick canopy. Forest floor scattered with debris and carpet of feather moss."}
                 4     {:label       "Immature Jack or Lodgepole Pine"
                        :fuel-type   "C-4"
                        :description "Dense stand of conifers. Lots of standing dead trees and fallen debris. Needle litter covers the ground."}
                 5     {:label       "Red and White Pine"
                        :fuel-type   "C-5"
                        :description "Mature stand of conifers. Some smaller shrubs and trees. Debris is minimal. Ground is a mixture of herbaceous plants and pine litter."}
                 6     {:label       "Conifer Plantation"
                        :fuel-type   "C-6"
                        :description "Mature plantation of conifers. Canopy is dense and closed. Absence of understory vegetation. Thick layer of needle litter."}
                 7     {:label       "Ponderosa Pine-Douglas-Fir"
                        :fuel-type   "C-7"
                        :description "Mixed, nonuniform conifer stand. Space between trees. Forest floor covered thinly in grasses, herbs, a few shrubs and needles."}
                 11    {:label       "Leafless Aspen"
                        :fuel-type   "D-1"
                        :description "Pure, semi-mature deciduous stand pre bud or post leaf fall. No conifers. Medium to tall shrubs. Layer of dry plant material on ground."}
                 12    {:label       "Green Aspen (with BUI Thresholding)"
                        :fuel-type   "D-2"
                        :description "TODO -- no source description available."}
                 13    {:label       "Aspen"
                        :fuel-type   "D-1/D-2"
                        :description "TODO -- combined class (D-1/D-2); no source description available for one or more constituents."}
                 21    {:label       "Jack or Lodgepole Pine Slash"
                        :fuel-type   "S-1"
                        :description "Cleared area with debris from the logging of mature conifers. Leftover tops and branches still have half their foliage."}
                 22    {:label       "White Spruce-Balsam Slash"
                        :fuel-type   "S-2"
                        :description "Debris from the logging of mature conifers visible. Leftover tops and branches have half their foliage. Moss, needles, rotting wood remain."}
                 23    {:label       "Coastal Cedar-Hemlock-Douglas-Fir Slash"
                        :fuel-type   "S-3"
                        :description "Debris from the logging of old mixed forests visible. A lot of branches, bits of trees and leaves and needles remain."}
                 31    {:label       "Matted Grass"
                        :fuel-type   "O-1a"
                        :description "Large, grass covered area. Shrubs and trees in the background. Dried or dead material in grassland."}
                 32    {:label       "Standing Grass"
                        :fuel-type   "O-1b"
                        :description "Large, grass covered area. Shrubs and trees in the background. Dried or dead material in grassland."}
                 33    {:label       "Grass"
                        :fuel-type   "O-1a/O-1b"
                        :description "O-1a: Large, grass covered area. Shrubs and trees in the background. Dried or dead material in grassland. / O-1b: Large, grass covered area. Shrubs and trees in the background. Dried or dead material in grassland."}
                 40    {:label       "Boreal Mixedwood-Leafless"
                        :fuel-type   "M-1"
                        :description "Mixed stand of conifers and leafless deciduous trees. Wide range to structural variability and development stages."}
                 50    {:label       "Boreal Mixedwood-Green"
                        :fuel-type   "M-2"
                        :description "Mixed stand of conifers and deciduous trees of varying heights and sizes. Trees are leafed out. Forest floor is impossible to differentiate."}
                 60    {:label       "Boreal Mixedwood"
                        :fuel-type   "M-1/M-2"
                        :description "M-1: Mixed stand of conifers and leafless deciduous trees. Wide range to structural variability and development stages. / M-2: Mixed stand of conifers and deciduous trees of varying heights and sizes. Trees are leafed out. Forest floor is impossible to differentiate."}
                 70    {:label       "Dead Balsam Fir Mixedwood-Leafless"
                        :fuel-type   "M-3"
                        :description "Defoliated, mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor."}
                 80    {:label       "Dead Balsam Fir Mixedwood-Green"
                        :fuel-type   "M-4"
                        :description "Mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor."}
                 90    {:label       "Dead Balsam Fir Mixedwood"
                        :fuel-type   "M-3/M-4"
                        :description "M-3: Defoliated, mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor. / M-4: Mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor."}
                 100   {:label       "Not Available"
                        :fuel-type   "Non-fuel"
                        :description "No data available for this pixel."}
                 101   {:label       "Non-fuel"
                        :fuel-type   "Non-fuel"
                        :description "Not enough fuel to propagate wildland fire."}
                 102   {:label       "Water"
                        :fuel-type   "Non-fuel"
                        :description "Open water."}
                 103   {:label       "Unknown"
                        :fuel-type   "Non-fuel"
                        :description "Unknown or unclassified pixel."}
                 104   {:label       "Unclassified"
                        :fuel-type   "Non-fuel"
                        :description "Unknown or unclassified pixel."}
                 105   {:label       "Vegetated Non-Fuel"
                        :fuel-type   "Non-fuel"
                        :description "Vegetated cover with insufficient fuel to propagate wildland fire."}
                 405   {:label       "Boreal Mixedwood-Leafless (05% Conifer)"
                        :fuel-type   "M-1 (05 PC)"
                        :description "Mixed stand of conifers and leafless deciduous trees. Wide range to structural variability and development stages."}
                 410   {:label       "Boreal Mixedwood-Leafless (10% Conifer)"
                        :fuel-type   "M-1 (10 PC)"
                        :description "Mixed stand of conifers and leafless deciduous trees. Wide range to structural variability and development stages."}
                 415   {:label       "Boreal Mixedwood-Leafless (15% Conifer)"
                        :fuel-type   "M-1 (15 PC)"
                        :description "Mixed stand of conifers and leafless deciduous trees. Wide range to structural variability and development stages."}
                 420   {:label       "Boreal Mixedwood-Leafless (20% Conifer)"
                        :fuel-type   "M-1 (20 PC)"
                        :description "Mixed stand of conifers and leafless deciduous trees. Wide range to structural variability and development stages."}
                 425   {:label       "Boreal Mixedwood-Leafless (25% Conifer)"
                        :fuel-type   "M-1 (25 PC)"
                        :description "Mixed stand of conifers and leafless deciduous trees. Wide range to structural variability and development stages."}
                 430   {:label       "Boreal Mixedwood-Leafless (30% Conifer)"
                        :fuel-type   "M-1 (30 PC)"
                        :description "Mixed stand of conifers and leafless deciduous trees. Wide range to structural variability and development stages."}
                 435   {:label       "Boreal Mixedwood-Leafless (35% Conifer)"
                        :fuel-type   "M-1 (35 PC)"
                        :description "Mixed stand of conifers and leafless deciduous trees. Wide range to structural variability and development stages."}
                 440   {:label       "Boreal Mixedwood-Leafless (40% Conifer)"
                        :fuel-type   "M-1 (40 PC)"
                        :description "Mixed stand of conifers and leafless deciduous trees. Wide range to structural variability and development stages."}
                 445   {:label       "Boreal Mixedwood-Leafless (45% Conifer)"
                        :fuel-type   "M-1 (45 PC)"
                        :description "Mixed stand of conifers and leafless deciduous trees. Wide range to structural variability and development stages."}
                 450   {:label       "Boreal Mixedwood-Leafless (50% Conifer)"
                        :fuel-type   "M-1 (50 PC)"
                        :description "Mixed stand of conifers and leafless deciduous trees. Wide range to structural variability and development stages."}
                 455   {:label       "Boreal Mixedwood-Leafless (55% Conifer)"
                        :fuel-type   "M-1 (55 PC)"
                        :description "Mixed stand of conifers and leafless deciduous trees. Wide range to structural variability and development stages."}
                 460   {:label       "Boreal Mixedwood-Leafless (60% Conifer)"
                        :fuel-type   "M-1 (60 PC)"
                        :description "Mixed stand of conifers and leafless deciduous trees. Wide range to structural variability and development stages."}
                 465   {:label       "Boreal Mixedwood-Leafless (65% Conifer)"
                        :fuel-type   "M-1 (65 PC)"
                        :description "Mixed stand of conifers and leafless deciduous trees. Wide range to structural variability and development stages."}
                 470   {:label       "Boreal Mixedwood-Leafless (70% Conifer)"
                        :fuel-type   "M-1 (70 PC)"
                        :description "Mixed stand of conifers and leafless deciduous trees. Wide range to structural variability and development stages."}
                 475   {:label       "Boreal Mixedwood-Leafless (75% Conifer)"
                        :fuel-type   "M-1 (75 PC)"
                        :description "Mixed stand of conifers and leafless deciduous trees. Wide range to structural variability and development stages."}
                 480   {:label       "Boreal Mixedwood-Leafless (80% Conifer)"
                        :fuel-type   "M-1 (80 PC)"
                        :description "Mixed stand of conifers and leafless deciduous trees. Wide range to structural variability and development stages."}
                 485   {:label       "Boreal Mixedwood-Leafless (85% Conifer)"
                        :fuel-type   "M-1 (85 PC)"
                        :description "Mixed stand of conifers and leafless deciduous trees. Wide range to structural variability and development stages."}
                 490   {:label       "Boreal Mixedwood-Leafless (90% Conifer)"
                        :fuel-type   "M-1 (90 PC)"
                        :description "Mixed stand of conifers and leafless deciduous trees. Wide range to structural variability and development stages."}
                 495   {:label       "Boreal Mixedwood-Leafless (95% Conifer)"
                        :fuel-type   "M-1 (95 PC)"
                        :description "Mixed stand of conifers and leafless deciduous trees. Wide range to structural variability and development stages."}
                 505   {:label       "Boreal Mixedwood-Green (05% Conifer)"
                        :fuel-type   "M-2 (05 PC)"
                        :description "Mixed stand of conifers and deciduous trees of varying heights and sizes. Trees are leafed out. Forest floor is impossible to differentiate."}
                 510   {:label       "Boreal Mixedwood-Green (10% Conifer)"
                        :fuel-type   "M-2 (10 PC)"
                        :description "Mixed stand of conifers and deciduous trees of varying heights and sizes. Trees are leafed out. Forest floor is impossible to differentiate."}
                 515   {:label       "Boreal Mixedwood-Green (15% Conifer)"
                        :fuel-type   "M-2 (15 PC)"
                        :description "Mixed stand of conifers and deciduous trees of varying heights and sizes. Trees are leafed out. Forest floor is impossible to differentiate."}
                 520   {:label       "Boreal Mixedwood-Green (20% Conifer)"
                        :fuel-type   "M-2 (20 PC)"
                        :description "Mixed stand of conifers and deciduous trees of varying heights and sizes. Trees are leafed out. Forest floor is impossible to differentiate."}
                 525   {:label       "Boreal Mixedwood-Green (25% Conifer)"
                        :fuel-type   "M-2 (25 PC)"
                        :description "Mixed stand of conifers and deciduous trees of varying heights and sizes. Trees are leafed out. Forest floor is impossible to differentiate."}
                 530   {:label       "Boreal Mixedwood-Green (30% Conifer)"
                        :fuel-type   "M-2 (30 PC)"
                        :description "Mixed stand of conifers and deciduous trees of varying heights and sizes. Trees are leafed out. Forest floor is impossible to differentiate."}
                 535   {:label       "Boreal Mixedwood-Green (35% Conifer)"
                        :fuel-type   "M-2 (35 PC)"
                        :description "Mixed stand of conifers and deciduous trees of varying heights and sizes. Trees are leafed out. Forest floor is impossible to differentiate."}
                 540   {:label       "Boreal Mixedwood-Green (40% Conifer)"
                        :fuel-type   "M-2 (40 PC)"
                        :description "Mixed stand of conifers and deciduous trees of varying heights and sizes. Trees are leafed out. Forest floor is impossible to differentiate."}
                 545   {:label       "Boreal Mixedwood-Green (45% Conifer)"
                        :fuel-type   "M-2 (45 PC)"
                        :description "Mixed stand of conifers and deciduous trees of varying heights and sizes. Trees are leafed out. Forest floor is impossible to differentiate."}
                 550   {:label       "Boreal Mixedwood-Green (50% Conifer)"
                        :fuel-type   "M-2 (50 PC)"
                        :description "Mixed stand of conifers and deciduous trees of varying heights and sizes. Trees are leafed out. Forest floor is impossible to differentiate."}
                 555   {:label       "Boreal Mixedwood-Green (55% Conifer)"
                        :fuel-type   "M-2 (55 PC)"
                        :description "Mixed stand of conifers and deciduous trees of varying heights and sizes. Trees are leafed out. Forest floor is impossible to differentiate."}
                 560   {:label       "Boreal Mixedwood-Green (60% Conifer)"
                        :fuel-type   "M-2 (60 PC)"
                        :description "Mixed stand of conifers and deciduous trees of varying heights and sizes. Trees are leafed out. Forest floor is impossible to differentiate."}
                 565   {:label       "Boreal Mixedwood-Green (65% Conifer)"
                        :fuel-type   "M-2 (65 PC)"
                        :description "Mixed stand of conifers and deciduous trees of varying heights and sizes. Trees are leafed out. Forest floor is impossible to differentiate."}
                 570   {:label       "Boreal Mixedwood-Green (70% Conifer)"
                        :fuel-type   "M-2 (70 PC)"
                        :description "Mixed stand of conifers and deciduous trees of varying heights and sizes. Trees are leafed out. Forest floor is impossible to differentiate."}
                 575   {:label       "Boreal Mixedwood-Green (75% Conifer)"
                        :fuel-type   "M-2 (75 PC)"
                        :description "Mixed stand of conifers and deciduous trees of varying heights and sizes. Trees are leafed out. Forest floor is impossible to differentiate."}
                 580   {:label       "Boreal Mixedwood-Green (80% Conifer)"
                        :fuel-type   "M-2 (80 PC)"
                        :description "Mixed stand of conifers and deciduous trees of varying heights and sizes. Trees are leafed out. Forest floor is impossible to differentiate."}
                 585   {:label       "Boreal Mixedwood-Green (85% Conifer)"
                        :fuel-type   "M-2 (85 PC)"
                        :description "Mixed stand of conifers and deciduous trees of varying heights and sizes. Trees are leafed out. Forest floor is impossible to differentiate."}
                 590   {:label       "Boreal Mixedwood-Green (90% Conifer)"
                        :fuel-type   "M-2 (90 PC)"
                        :description "Mixed stand of conifers and deciduous trees of varying heights and sizes. Trees are leafed out. Forest floor is impossible to differentiate."}
                 595   {:label       "Boreal Mixedwood-Green (95% Conifer)"
                        :fuel-type   "M-2 (95 PC)"
                        :description "Mixed stand of conifers and deciduous trees of varying heights and sizes. Trees are leafed out. Forest floor is impossible to differentiate."}
                 605   {:label       "Boreal Mixedwood (05% Conifer)"
                        :fuel-type   "M-1/M-2 (05 PC)"
                        :description "M-1: Mixed stand of conifers and leafless deciduous trees. Wide range to structural variability and development stages. / M-2 (05 PC): Mixed stand of conifers and deciduous trees of varying heights and sizes. Trees are leafed out. Forest floor is impossible to differentiate."}
                 610   {:label       "Boreal Mixedwood (10% Conifer)"
                        :fuel-type   "M-1/M-2 (10 PC)"
                        :description "M-1: Mixed stand of conifers and leafless deciduous trees. Wide range to structural variability and development stages. / M-2 (10 PC): Mixed stand of conifers and deciduous trees of varying heights and sizes. Trees are leafed out. Forest floor is impossible to differentiate."}
                 615   {:label       "Boreal Mixedwood (15% Conifer)"
                        :fuel-type   "M-1/M-2 (15 PC)"
                        :description "M-1: Mixed stand of conifers and leafless deciduous trees. Wide range to structural variability and development stages. / M-2 (15 PC): Mixed stand of conifers and deciduous trees of varying heights and sizes. Trees are leafed out. Forest floor is impossible to differentiate."}
                 620   {:label       "Boreal Mixedwood (20% Conifer)"
                        :fuel-type   "M-1/M-2 (20 PC)"
                        :description "M-1: Mixed stand of conifers and leafless deciduous trees. Wide range to structural variability and development stages. / M-2 (20 PC): Mixed stand of conifers and deciduous trees of varying heights and sizes. Trees are leafed out. Forest floor is impossible to differentiate."}
                 625   {:label       "Boreal Mixedwood (25% Conifer)"
                        :fuel-type   "M-1/M-2 (25 PC)"
                        :description "M-1: Mixed stand of conifers and leafless deciduous trees. Wide range to structural variability and development stages. / M-2 (25 PC): Mixed stand of conifers and deciduous trees of varying heights and sizes. Trees are leafed out. Forest floor is impossible to differentiate."}
                 630   {:label       "Boreal Mixedwood (30% Conifer)"
                        :fuel-type   "M-1/M-2 (30 PC)"
                        :description "M-1: Mixed stand of conifers and leafless deciduous trees. Wide range to structural variability and development stages. / M-2 (30 PC): Mixed stand of conifers and deciduous trees of varying heights and sizes. Trees are leafed out. Forest floor is impossible to differentiate."}
                 635   {:label       "Boreal Mixedwood (35% Conifer)"
                        :fuel-type   "M-1/M-2 (35 PC)"
                        :description "M-1: Mixed stand of conifers and leafless deciduous trees. Wide range to structural variability and development stages. / M-2 (35 PC): Mixed stand of conifers and deciduous trees of varying heights and sizes. Trees are leafed out. Forest floor is impossible to differentiate."}
                 640   {:label       "Boreal Mixedwood (40% Conifer)"
                        :fuel-type   "M-1/M-2 (40 PC)"
                        :description "M-1: Mixed stand of conifers and leafless deciduous trees. Wide range to structural variability and development stages. / M-2 (40 PC): Mixed stand of conifers and deciduous trees of varying heights and sizes. Trees are leafed out. Forest floor is impossible to differentiate."}
                 645   {:label       "Boreal Mixedwood (45% Conifer)"
                        :fuel-type   "M-1/M-2 (45 PC)"
                        :description "M-1: Mixed stand of conifers and leafless deciduous trees. Wide range to structural variability and development stages. / M-2 (45 PC): Mixed stand of conifers and deciduous trees of varying heights and sizes. Trees are leafed out. Forest floor is impossible to differentiate."}
                 650   {:label       "Boreal Mixedwood (50% Conifer)"
                        :fuel-type   "M-1/M-2 (50 PC)"
                        :description "M-1: Mixed stand of conifers and leafless deciduous trees. Wide range to structural variability and development stages. / M-2 (50 PC): Mixed stand of conifers and deciduous trees of varying heights and sizes. Trees are leafed out. Forest floor is impossible to differentiate."}
                 655   {:label       "Boreal Mixedwood (55% Conifer)"
                        :fuel-type   "M-1/M-2 (55 PC)"
                        :description "M-1: Mixed stand of conifers and leafless deciduous trees. Wide range to structural variability and development stages. / M-2 (55 PC): Mixed stand of conifers and deciduous trees of varying heights and sizes. Trees are leafed out. Forest floor is impossible to differentiate."}
                 660   {:label       "Boreal Mixedwood (60% Conifer)"
                        :fuel-type   "M-1/M-2 (60 PC)"
                        :description "M-1: Mixed stand of conifers and leafless deciduous trees. Wide range to structural variability and development stages. / M-2 (60 PC): Mixed stand of conifers and deciduous trees of varying heights and sizes. Trees are leafed out. Forest floor is impossible to differentiate."}
                 665   {:label       "Boreal Mixedwood (65% Conifer)"
                        :fuel-type   "M-1/M-2 (65 PC)"
                        :description "M-1: Mixed stand of conifers and leafless deciduous trees. Wide range to structural variability and development stages. / M-2 (65 PC): Mixed stand of conifers and deciduous trees of varying heights and sizes. Trees are leafed out. Forest floor is impossible to differentiate."}
                 670   {:label       "Boreal Mixedwood (70% Conifer)"
                        :fuel-type   "M-1/M-2 (70 PC)"
                        :description "M-1: Mixed stand of conifers and leafless deciduous trees. Wide range to structural variability and development stages. / M-2 (70 PC): Mixed stand of conifers and deciduous trees of varying heights and sizes. Trees are leafed out. Forest floor is impossible to differentiate."}
                 675   {:label       "Boreal Mixedwood (75% Conifer)"
                        :fuel-type   "M-1/M-2 (75 PC)"
                        :description "M-1: Mixed stand of conifers and leafless deciduous trees. Wide range to structural variability and development stages. / M-2 (75 PC): Mixed stand of conifers and deciduous trees of varying heights and sizes. Trees are leafed out. Forest floor is impossible to differentiate."}
                 680   {:label       "Boreal Mixedwood (80% Conifer)"
                        :fuel-type   "M-1/M-2 (80 PC)"
                        :description "M-1: Mixed stand of conifers and leafless deciduous trees. Wide range to structural variability and development stages. / M-2 (80 PC): Mixed stand of conifers and deciduous trees of varying heights and sizes. Trees are leafed out. Forest floor is impossible to differentiate."}
                 685   {:label       "Boreal Mixedwood (85% Conifer)"
                        :fuel-type   "M-1/M-2 (85 PC)"
                        :description "M-1: Mixed stand of conifers and leafless deciduous trees. Wide range to structural variability and development stages. / M-2 (85 PC): Mixed stand of conifers and deciduous trees of varying heights and sizes. Trees are leafed out. Forest floor is impossible to differentiate."}
                 690   {:label       "Boreal Mixedwood (90% Conifer)"
                        :fuel-type   "M-1/M-2 (90 PC)"
                        :description "M-1: Mixed stand of conifers and leafless deciduous trees. Wide range to structural variability and development stages. / M-2 (90 PC): Mixed stand of conifers and deciduous trees of varying heights and sizes. Trees are leafed out. Forest floor is impossible to differentiate."}
                 695   {:label       "Boreal Mixedwood (95% Conifer)"
                        :fuel-type   "M-1/M-2 (95 PC)"
                        :description "M-1: Mixed stand of conifers and leafless deciduous trees. Wide range to structural variability and development stages. / M-2 (95 PC): Mixed stand of conifers and deciduous trees of varying heights and sizes. Trees are leafed out. Forest floor is impossible to differentiate."}
                 705   {:label       "Dead Balsam Fir Mixedwood-Leafless (05% Dead Fir)"
                        :fuel-type   "M-3 (05 PDF)"
                        :description "Defoliated, mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor."}
                 710   {:label       "Dead Balsam Fir Mixedwood-Leafless (10% Dead Fir)"
                        :fuel-type   "M-3 (10 PDF)"
                        :description "Defoliated, mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor."}
                 715   {:label       "Dead Balsam Fir Mixedwood-Leafless (15% Dead Fir)"
                        :fuel-type   "M-3 (15 PDF)"
                        :description "Defoliated, mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor."}
                 720   {:label       "Dead Balsam Fir Mixedwood-Leafless (20% Dead Fir)"
                        :fuel-type   "M-3 (20 PDF)"
                        :description "Defoliated, mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor."}
                 725   {:label       "Dead Balsam Fir Mixedwood-Leafless (25% Dead Fir)"
                        :fuel-type   "M-3 (25 PDF)"
                        :description "Defoliated, mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor."}
                 730   {:label       "Dead Balsam Fir Mixedwood-Leafless (30% Dead Fir)"
                        :fuel-type   "M-3 (30 PDF)"
                        :description "Defoliated, mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor."}
                 735   {:label       "Dead Balsam Fir Mixedwood-Leafless (35% Dead Fir)"
                        :fuel-type   "M-3 (35 PDF)"
                        :description "Defoliated, mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor."}
                 740   {:label       "Dead Balsam Fir Mixedwood-Leafless (40% Dead Fir)"
                        :fuel-type   "M-3 (40 PDF)"
                        :description "Defoliated, mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor."}
                 745   {:label       "Dead Balsam Fir Mixedwood-Leafless (45% Dead Fir)"
                        :fuel-type   "M-3 (45 PDF)"
                        :description "Defoliated, mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor."}
                 750   {:label       "Dead Balsam Fir Mixedwood-Leafless (50% Dead Fir)"
                        :fuel-type   "M-3 (50 PDF)"
                        :description "Defoliated, mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor."}
                 755   {:label       "Dead Balsam Fir Mixedwood-Leafless (55% Dead Fir)"
                        :fuel-type   "M-3 (55 PDF)"
                        :description "Defoliated, mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor."}
                 760   {:label       "Dead Balsam Fir Mixedwood-Leafless (60% Dead Fir)"
                        :fuel-type   "M-3 (60 PDF)"
                        :description "Defoliated, mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor."}
                 765   {:label       "Dead Balsam Fir Mixedwood-Leafless (65% Dead Fir)"
                        :fuel-type   "M-3 (65 PDF)"
                        :description "Defoliated, mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor."}
                 770   {:label       "Dead Balsam Fir Mixedwood-Leafless (70% Dead Fir)"
                        :fuel-type   "M-3 (70 PDF)"
                        :description "Defoliated, mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor."}
                 775   {:label       "Dead Balsam Fir Mixedwood-Leafless (75% Dead Fir)"
                        :fuel-type   "M-3 (75 PDF)"
                        :description "Defoliated, mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor."}
                 780   {:label       "Dead Balsam Fir Mixedwood-Leafless (80% Dead Fir)"
                        :fuel-type   "M-3 (80 PDF)"
                        :description "Defoliated, mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor."}
                 785   {:label       "Dead Balsam Fir Mixedwood-Leafless (85% Dead Fir)"
                        :fuel-type   "M-3 (85 PDF)"
                        :description "Defoliated, mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor."}
                 790   {:label       "Dead Balsam Fir Mixedwood-Leafless (90% Dead Fir)"
                        :fuel-type   "M-3 (90 PDF)"
                        :description "Defoliated, mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor."}
                 795   {:label       "Dead Balsam Fir Mixedwood-Leafless (95% Dead Fir)"
                        :fuel-type   "M-3 (95 PDF)"
                        :description "Defoliated, mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor."}
                 805   {:label       "Dead Balsam Fir Mixedwood-Green (05% Dead Fir)"
                        :fuel-type   "M-4 (05 PDF)"
                        :description "Mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor."}
                 810   {:label       "Dead Balsam Fir Mixedwood-Green (10% Dead Fir)"
                        :fuel-type   "M-4 (10 PDF)"
                        :description "Mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor."}
                 815   {:label       "Dead Balsam Fir Mixedwood-Green (15% Dead Fir)"
                        :fuel-type   "M-4 (15 PDF)"
                        :description "Mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor."}
                 820   {:label       "Dead Balsam Fir Mixedwood-Green (20% Dead Fir)"
                        :fuel-type   "M-4 (20 PDF)"
                        :description "Mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor."}
                 825   {:label       "Dead Balsam Fir Mixedwood-Green (25% Dead Fir)"
                        :fuel-type   "M-4 (25 PDF)"
                        :description "Mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor."}
                 830   {:label       "Dead Balsam Fir Mixedwood-Green (30% Dead Fir)"
                        :fuel-type   "M-4 (30 PDF)"
                        :description "Mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor."}
                 835   {:label       "Dead Balsam Fir Mixedwood-Green (35% Dead Fir)"
                        :fuel-type   "M-4 (35 PDF)"
                        :description "Mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor."}
                 840   {:label       "Dead Balsam Fir Mixedwood-Green (40% Dead Fir)"
                        :fuel-type   "M-4 (40 PDF)"
                        :description "Mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor."}
                 845   {:label       "Dead Balsam Fir Mixedwood-Green (45% Dead Fir)"
                        :fuel-type   "M-4 (45 PDF)"
                        :description "Mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor."}
                 850   {:label       "Dead Balsam Fir Mixedwood-Green (50% Dead Fir)"
                        :fuel-type   "M-4 (50 PDF)"
                        :description "Mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor."}
                 855   {:label       "Dead Balsam Fir Mixedwood-Green (55% Dead Fir)"
                        :fuel-type   "M-4 (55 PDF)"
                        :description "Mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor."}
                 860   {:label       "Dead Balsam Fir Mixedwood-Green (60% Dead Fir)"
                        :fuel-type   "M-4 (60 PDF)"
                        :description "Mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor."}
                 865   {:label       "Dead Balsam Fir Mixedwood-Green (65% Dead Fir)"
                        :fuel-type   "M-4 (65 PDF)"
                        :description "Mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor."}
                 870   {:label       "Dead Balsam Fir Mixedwood-Green (70% Dead Fir)"
                        :fuel-type   "M-4 (70 PDF)"
                        :description "Mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor."}
                 875   {:label       "Dead Balsam Fir Mixedwood-Green (75% Dead Fir)"
                        :fuel-type   "M-4 (75 PDF)"
                        :description "Mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor."}
                 880   {:label       "Dead Balsam Fir Mixedwood-Green (80% Dead Fir)"
                        :fuel-type   "M-4 (80 PDF)"
                        :description "Mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor."}
                 885   {:label       "Dead Balsam Fir Mixedwood-Green (85% Dead Fir)"
                        :fuel-type   "M-4 (85 PDF)"
                        :description "Mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor."}
                 890   {:label       "Dead Balsam Fir Mixedwood-Green (90% Dead Fir)"
                        :fuel-type   "M-4 (90 PDF)"
                        :description "Mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor."}
                 895   {:label       "Dead Balsam Fir Mixedwood-Green (95% Dead Fir)"
                        :fuel-type   "M-4 (95 PDF)"
                        :description "Mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor."}
                 905   {:label       "Dead Balsam Fir Mixedwood (05% Dead Fir)"
                        :fuel-type   "M-3/M-4 (05 PDF)"
                        :description "M-3: Defoliated, mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor. / M-4 (05 PDF): Mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor."}
                 910   {:label       "Dead Balsam Fir Mixedwood (10% Dead Fir)"
                        :fuel-type   "M-3/M-4 (10 PDF)"
                        :description "M-3: Defoliated, mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor. / M-4 (10 PDF): Mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor."}
                 915   {:label       "Dead Balsam Fir Mixedwood (15% Dead Fir)"
                        :fuel-type   "M-3/M-4 (15 PDF)"
                        :description "M-3: Defoliated, mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor. / M-4 (15 PDF): Mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor."}
                 920   {:label       "Dead Balsam Fir Mixedwood (20% Dead Fir)"
                        :fuel-type   "M-3/M-4 (20 PDF)"
                        :description "M-3: Defoliated, mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor. / M-4 (20 PDF): Mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor."}
                 925   {:label       "Dead Balsam Fir Mixedwood (25% Dead Fir)"
                        :fuel-type   "M-3/M-4 (25 PDF)"
                        :description "M-3: Defoliated, mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor. / M-4 (25 PDF): Mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor."}
                 930   {:label       "Dead Balsam Fir Mixedwood (30% Dead Fir)"
                        :fuel-type   "M-3/M-4 (30 PDF)"
                        :description "M-3: Defoliated, mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor. / M-4 (30 PDF): Mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor."}
                 935   {:label       "Dead Balsam Fir Mixedwood (35% Dead Fir)"
                        :fuel-type   "M-3/M-4 (35 PDF)"
                        :description "M-3: Defoliated, mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor. / M-4 (35 PDF): Mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor."}
                 940   {:label       "Dead Balsam Fir Mixedwood (40% Dead Fir)"
                        :fuel-type   "M-3/M-4 (40 PDF)"
                        :description "M-3: Defoliated, mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor. / M-4 (40 PDF): Mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor."}
                 945   {:label       "Dead Balsam Fir Mixedwood (45% Dead Fir)"
                        :fuel-type   "M-3/M-4 (45 PDF)"
                        :description "M-3: Defoliated, mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor. / M-4 (45 PDF): Mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor."}
                 950   {:label       "Dead Balsam Fir Mixedwood (50% Dead Fir)"
                        :fuel-type   "M-3/M-4 (50 PDF)"
                        :description "M-3: Defoliated, mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor. / M-4 (50 PDF): Mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor."}
                 955   {:label       "Dead Balsam Fir Mixedwood (55% Dead Fir)"
                        :fuel-type   "M-3/M-4 (55 PDF)"
                        :description "M-3: Defoliated, mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor. / M-4 (55 PDF): Mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor."}
                 960   {:label       "Dead Balsam Fir Mixedwood (60% Dead Fir)"
                        :fuel-type   "M-3/M-4 (60 PDF)"
                        :description "M-3: Defoliated, mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor. / M-4 (60 PDF): Mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor."}
                 965   {:label       "Dead Balsam Fir Mixedwood (65% Dead Fir)"
                        :fuel-type   "M-3/M-4 (65 PDF)"
                        :description "M-3: Defoliated, mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor. / M-4 (65 PDF): Mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor."}
                 970   {:label       "Dead Balsam Fir Mixedwood (70% Dead Fir)"
                        :fuel-type   "M-3/M-4 (70 PDF)"
                        :description "M-3: Defoliated, mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor. / M-4 (70 PDF): Mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor."}
                 975   {:label       "Dead Balsam Fir Mixedwood (75% Dead Fir)"
                        :fuel-type   "M-3/M-4 (75 PDF)"
                        :description "M-3: Defoliated, mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor. / M-4 (75 PDF): Mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor."}
                 980   {:label       "Dead Balsam Fir Mixedwood (80% Dead Fir)"
                        :fuel-type   "M-3/M-4 (80 PDF)"
                        :description "M-3: Defoliated, mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor. / M-4 (80 PDF): Mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor."}
                 985   {:label       "Dead Balsam Fir Mixedwood (85% Dead Fir)"
                        :fuel-type   "M-3/M-4 (85 PDF)"
                        :description "M-3: Defoliated, mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor. / M-4 (85 PDF): Mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor."}
                 990   {:label       "Dead Balsam Fir Mixedwood (90% Dead Fir)"
                        :fuel-type   "M-3/M-4 (90 PDF)"
                        :description "M-3: Defoliated, mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor. / M-4 (90 PDF): Mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor."}
                 995   {:label       "Dead Balsam Fir Mixedwood (95% Dead Fir)"
                        :fuel-type   "M-3/M-4 (95 PDF)"
                        :description "M-3: Defoliated, mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor. / M-4 (95 PDF): Mixedwood stand. Significant top breakage, windthrow, draped lichen and other woody material. Mosses, needles and leaves on forest floor."}})

;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;
;; WFS/WMS Configuration
;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;

(def utility-geoserver-keys
  "The three GeoServers on geoserver-utility. They are the only ones behind
   per-company basic auth, so every request to them needs credentials attached."
  #{:parrot04 :parrot05 :parrot06})

(defn utility-geoserver-url?
  "True when `url` points at one of the utility GeoServers."
  [url]
  (boolean (some #(str/starts-with? url %)
                 (vals (select-keys @!/geoserver-urls utility-geoserver-keys)))))

(defn- wms-url [geoserver-key]
  (str (u-str/end-with (geoserver-key @!/geoserver-urls) "/") "wms"))

(defn- wfs-url [geoserver-key]
  (str (u-str/end-with (geoserver-key @!/geoserver-urls) "/") "wfs"))

(defn- mvt-url [geoserver-key]
  (str (u-str/end-with ((keyword geoserver-key) @!/geoserver-urls) "/") "gwc/service/wmts"))

(defn legend-url
  "Generates a URL for the legend given a layer."
  [layer geoserver-key style]
  (str (wms-url geoserver-key)
       "?SERVICE=WMS"
       "&EXCEPTIONS=application/json"
       "&VERSION=1.3.0"
       "&REQUEST=GetLegendGraphic"
       "&FORMAT=application/json"
       "&LAYER=" layer
       "&STYLE=" (or style "")))

(defn point-info-url
  "Generates a URL for the point information. `property` limits the answer to one
   column; GeoServer refuses the whole request when the layer lacks it."
  [layer-group bbox feature-count geoserver-key & [property]]
  (str (wms-url geoserver-key)
       "?SERVICE=WMS"
       "&EXCEPTIONS=application/json"
       "&VERSION=1.3.0"
       "&REQUEST=GetFeatureInfo"
       "&INFO_FORMAT=application/json"
       "&LAYERS=" layer-group
       "&QUERY_LAYERS=" layer-group
       "&FEATURE_COUNT=" feature-count
       "&TILED=true"
       "&I=0"
       "&J=0"
       "&WIDTH=1"
       "&HEIGHT=1"
       "&CRS=EPSG:3857"
       "&STYLES="
       "&BBOX=" bbox
       (when property
         (str "&propertyName=" property))))

(defn point-time-series-url
  "Generates an ncWMS GetTimeSeries URL, which returns every timestep of an
   ImageMosaic in one request instead of one request per timestep.

   This is the ncWMS community module, not core WMS, so the request shape
   differs from `point-info-url`: WMS 1.1.1 with X/Y/SRS rather than 1.3.0 with
   I/J/CRS, and CSV rather than JSON."
  [layer bbox geoserver-key start-time end-time]
  (str (wms-url geoserver-key)
       "?SERVICE=WMS"
       "&VERSION=1.1.1"
       "&REQUEST=GetTimeSeries"
       "&INFO_FORMAT=text/csv"
       "&LAYERS=" layer
       "&QUERY_LAYERS=" layer
       "&STYLES="
       "&X=50"
       "&Y=50"
       "&WIDTH=101"
       "&HEIGHT=101"
       "&SRS=EPSG:3857"
       "&BBOX=" bbox
       "&TIME=" start-time "/" end-time))

(defn wms-layer-url
  "Generates a Web Mapping Service (WMS) url to download a PNG tile.

   Mapbox GL requires tiles to be projected to EPSG:3857 (Web Mercator)."
  ([layer geoserver-key style]
   (str (mvt-url geoserver-key)
        "?REQUEST=GetTile"
        "&SERVICE=WMTS"
        "&VERSION=1.0.0"
        "&LAYER=" layer
        "&STYLE=" (or style "")
        "&FORMAT=image/png"
        "&TILEMATRIX=EPSG:900913:{z}"
        "&TILEMATRIXSET=EPSG:900913"
        "&TILECOL={x}&TILEROW={y}"))

  ([layer geoserver-key style layer-time]
   (if (feature-enabled? :image-mosaic-gwc)
     (str (mvt-url geoserver-key)
          "?REQUEST=GetTile"
          "&SERVICE=WMTS"
          "&VERSION=1.0.0"
          "&LAYER=" layer
          "&STYLE=" (or style "")
          "&FORMAT=image/png"
          "&TILEMATRIX=EPSG:900913:{z}"
          "&TILEMATRIXSET=EPSG:900913"
          "&TILECOL={x}&TILEROW={y}"
          "&TIME=" layer-time)
     (str (wms-url geoserver-key)
          "?SERVICE=WMS"
          "&VERSION=1.3.0"
          "&REQUEST=GetMap"
          "&FORMAT=image/png"
          "&TRANSPARENT=true"
          "&WIDTH=256"
          "&HEIGHT=256"
          "&CRS=EPSG%3A3857"
          "&STYLES=" (or style "")
          "&FORMAT_OPTIONS=dpi%3A113"
          "&BBOX={bbox-epsg-3857}"
          "&LAYERS=" layer
          "&TIME=" layer-time))))

(defn wfs-layer-url
  "Generates a Web Feature Service (WFS) url to download an entire vector data
   set as GeoJSON.

   Mapbox GL does support GeoJSON in EPSG:4326. However, it does not support WFS."
  [layer geoserver-key]
  (str (wfs-url geoserver-key)
       "?SERVICE=WFS"
       "&VERSION=1.3.0"
       "&REQUEST=GetFeature"
       "&OUTPUTFORMAT=application/json"
       "&SRSNAME=EPSG:4326"
       "&TYPENAME=" layer))

(defn mvt-layer-url
  "Generates a Mapbox Vector Tile (MVT) URL to be used with with Mapbox GL.

   When adding MVT data, the projection must be EPSG:3857 (Web Mercator) or
   EPSG:900913 (Google Web Mercator). EPSG:900913 is used since GeoServer's
   embedded [GeoWebCache](https://www.geowebcache.org/) Web Map Tile Service (WMTS)
   supports EPSG:900913 by default, but does not support EPSG:3857 by default."
  [layer geoserver-key]
  (str (mvt-url geoserver-key)
       "?REQUEST=GetTile"
       "&SERVICE=WMTS"
       "&VERSION=1.0.0"
       "&LAYER=" layer
       "&STYLE="
       "&FORMAT=application/vnd.mapbox-vector-tile"
       "&TILEMATRIX=EPSG:900913:{z}"
       "&TILEMATRIXSET=EPSG:900913"
       "&TILECOL={x}&TILEROW={y}"))

;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;
;; Scroll speeds for time slider
;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;

(def speeds [{:opt-label ".25x" :delay 4000}
             {:opt-label ".5x"  :delay 2000}
             {:opt-label "1x"   :delay 1000}
             {:opt-label "2x"   :delay 500}
             {:opt-label "5x"   :delay 200}])

;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;
;; Mapbox Configuration
;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;

(def mapbox-public-user-name
  "This is global for all the standard mapbox basemap styles.
   See documentation at https://docs.mapbox.com/api/maps/styles/#classic-mapbox-styles"
  "mapbox")

(defn- style-url [id]
  (str "https://api.mapbox.com/styles/v1/" mapbox-public-user-name "/" id "?access_token=" @!/mapbox-access-token))

(defn base-map-options
  "Provides the configuration for the different Mapbox map view options."
  []
  {:mapbox-streets           {:opt-label "Mapbox Streets"
                              :source    (style-url "streets-v11")}
   :mapbox-satellite-streets {:opt-label "Mapbox Satellite Streets"
                              :source    (style-url "satellite-streets-v11")}
   :mapbox-outdoors          {:opt-label "Mapbox Outdoors"
                              :source    (style-url "outdoors-v11")}
   :mapbox-light             {:opt-label "Mapbox Light"
                              :source    (style-url "light-v11")}
   :mapbox-dark              {:opt-label "Mapbox Dark"
                              :source    (style-url "dark-v11")}})

(def base-map-default :mapbox-streets)

(def mapbox-dem-url "mapbox://mapbox.mapbox-terrain-dem-v1")
