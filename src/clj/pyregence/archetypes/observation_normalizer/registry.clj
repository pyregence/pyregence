(ns pyregence.archetypes.observation-normalizer.registry
  "Normalizes by the strategy registered for the shape an observation was
   published in. A new shape is one more strategy and one more
   `register-strategy!` below; `normalize` does not change."
  (:require [clojure.data.json                          :as json]
            [clojure.data.xml                           :as xml]
            [clojure.string                             :as str]
            [clojure.walk                               :as walk]
            [pyregence.api.observation-normalizer       :as observation-normalizer]
            [pyregence.api.unit-normalizer              :as unit-normalizer]
            [pyregence.datatypes.observation            :as observation]
            [pyregence.datatypes.quantity               :as quantity]))

(defprotocol IShapeStrategy
  (recognizes? [strategy published]
    "Whether PUBLISHED is in the shape STRATEGY normalizes.")
  (normalize-shape [strategy published unit-normalizer]
    "The observation PUBLISHED holds, PUBLISHED being in the shape STRATEGY
     normalizes, its units read by UNIT-NORMALIZER."))

(defprotocol IPublication
  (observed-at [publication]
    "When the station made the observation PUBLICATION publishes.")
  (quantity-under [publication published-name unit-normalizer]
    "The quantity PUBLICATION publishes under PUBLISHED-NAME, its unit read by
     UNIT-NORMALIZER, or nil when it publishes no number there.")
  (readings [publication unit-normalizer]
    "Each reading PUBLICATION publishes, as a quantity keyed by reading, its
     units read by UNIT-NORMALIZER."))

;;; Common to every shape

(defn- published-quantity
  "VALUE, published in a unit spelled SPELLED-UNIT, as a quantity in the unit
   UNIT-NORMALIZER reads that spelling as."
  [unit-normalizer value spelled-unit]
  (quantity/->quantity value (unit-normalizer/canonical-unit unit-normalizer spelled-unit)))

(defn- observation-in
  "The observation PUBLICATION publishes, its units read by UNIT-NORMALIZER."
  [publication unit-normalizer]
  (observation/->observation (observed-at publication) (readings publication unit-normalizer)))

(defn- parsed-json
  "TEXT parsed as JSON, its keys keywords."
  [text]
  (json/read-str text :key-fn keyword))

(defn- a-number
  "X when it is a number, otherwise nil."
  [x]
  (when (number? x) x))

;;; Environment Canada's SWOB, whichever way it is published

;; Adapted from pyregence.weather-stations.observations.CA/display-name->perferred-properties-order,
;; keyed by reading rather than by display label.
(def ^:private reading->swob-elements
  "For each reading PyreCast shows, the SWOB elements that can measure it, in the
   order the business prefers them."
  {:fuel-temperature                      [:fuel_temp]
   :wind-direction-at-precipitation-gauge [:avg_wnd_dir_pcpn_gag_pst10mts :avg_wnd_dir_pcpn_gag_pst1hr]
   :global-solar-radiation                [:globl_solr_radn
                                           :avg_globl_solr_radn_pst1mt
                                           :avg_globl_solr_radn_pst1hr
                                           :tot_globl_solr_radn_pst1mt]
   :fwi-initial-spread-index              [:initl_sprd_indx]
   :fwi-drought-code                      [:drght_code]
   :cloud-base-height                     [:cld_bas_hgt_1 :cld_bas_hgt_2 :cld_bas_hgt_3 :cld_bas_hgt_4]
   :station-pressure                      [:stn_pres :avg_stn_pres_pst1hr]
   :wet-bulb-temperature                  [:wetblb_temp]
   :precipitation-amount                  [:pcpn_amt_pst1hr :rnfl_amt_pst1hr :pcpn_amt_pst10mts :pcpn_amt_pst5mts]
   :precipitation-since-last-gauge-reset  [:rnfl_snc_last_reset :pcpn_snc_last_reset]
   :present-weather                       [:prsnt_wx_1 :prsnt_wx_2 :prsnt_wx_3]
   :air-temperature                       [:air_temp :avg_air_temp_pst2mts :avg_air_temp_pst1hr :max_air_temp_pst1hr]
   :visibility                            [:vis :avg_vis_pst10mts :max_vis_pst10mts :min_vis_pst10mts]
   :wave-height                           [:wv_hgt]
   :reflected-shortwave-radiation         [:refltd_shrtwv_radn]
   :fwi-fine-fuel-moisture-code           [:fine_fuel_moist_code]
   :fwi-buildup-index                     [:bldup_indx]
   :surface-temperature                   [:sfc_temp]
   :snow-water-equivalent                 [:snw_dpth_wtr_equiv]
   :fuel-moisture                         [:fuel_moist]
   :fwi-fire-weather-index                [:fire_wx_indx]
   :fwi-duff-moisture-code                [:dff_moist_code]
   :mean-sea-level-pressure               [:mslp :avg_mslp_pst1hr]
   :wind-gust-speed                       [:max_wnd_gst_spd_10m_pst10mts
                                           :max_wnd_spd_10m_pst10mts
                                           :max_pk_wnd_spd_10m_pst1hr
                                           :max_wnd_spd_10m_pst1hr]
   :wind-direction                        [:avg_wnd_dir_10m_pst10mts
                                           :avg_wnd_dir_10m_pst2mts
                                           :avg_wnd_dir_pst10mts
                                           :avg_wnd_dir_10m_pst1mt]
   :peak-wind-speed                       [:max_pk_wnd_spd_10m_pst1hr]
   :relative-humidity                     [:rel_hum :avg_rel_hum_pst2mts :avg_rel_hum_pst5mts :avg_rel_hum_pst1hr]
   :fwi-daily-severity-rating             [:dly_svrty_ratng]
   :vapour-pressure                       [:avg_vpr_pres_pst1hr]
   :snow-depth                            [:snw_dpth :avg_snw_dpth_pst5mts :medn_snw_dpth_pst1mt :snw_dpth_1]
   :wind-direction-at-peak-speed          [:wnd_dir_max_spd_2m_pst1hr
                                           :avg_wnd_dir_max_spd_10m_pst10mts
                                           :max_wnd_dir_max_spd_10m_pst1hr
                                           :avg_wnd_dir_max_spd_10m_pst10mts_sensor1]
   :dew-point-temperature                 [:dwpt_temp :avg_dwpt_temp_pst1hr]
   :precipitation-rate                    [:pcpn_rt :pcpn_rt_pst1hr]
   :wind-speed                            [:avg_wnd_spd_10m_pst10mts
                                           :wnd_spd
                                           :avg_wnd_spd_10m_pst2mts
                                           :avg_wnd_spd_pst10mts]
   :snowfall-amount                       [:snwfl_amt_pst1hr]
   :surface-freezing-point                [:sfc_frzng_pt_1 :sfc_frzng_pt_2]})

(defn- preferred-quantity
  "The quantity PUBLICATION publishes under the first of ELEMENT-NAMES that
   holds a number, its unit read by UNIT-NORMALIZER, or nil when none does."
  [publication element-names unit-normalizer]
  (some (fn [element-name] (quantity-under publication element-name unit-normalizer)) element-names))

(defn- swob-readings
  "Each reading PyreCast shows that PUBLICATION measures, by the first of its
   SWOB elements, in the order the business prefers them, that holds a number."
  [publication unit-normalizer]
  (into {}
        (for [[reading element-names] reading->swob-elements
              :let  [measured (preferred-quantity publication element-names unit-normalizer)]
              :when measured]
          [reading measured])))

;;; Environment Canada's SWOB-ML: reading it

(defn- swob-ml?
  "Whether TEXT is SWOB-ML."
  [text]
  (str/includes? text "http://dms.ec.gc.ca/schema/point-observation/"))

;; Copied from pyregence.utils/xml-str->safe-parse-str.
(defn- parsed-xml
  "TEXT parsed as XML, or nil when it is not XML."
  [text]
  (try
    (walk/postwalk identity (xml/parse-str text))
    (catch Exception _
      nil)))

(defn- swob-ml-elements
  "The attributes of every <element> in SWOB-ML TEXT, keyed by its name."
  [text]
  (into {}
        (for [node  (-> text parsed-xml xml-seq)
              :when (= :element (:tag node))]
          [(keyword (-> node :attrs :name)) (:attrs node)])))

(defn- swob-ml-text
  "The text ELEMENTS hold for ELEMENT-NAME, or nil."
  [elements element-name]
  (get-in elements [element-name :value]))

(defn- swob-ml-unit
  "The unit ELEMENTS spell for ELEMENT-NAME."
  [elements element-name]
  (get-in elements [element-name :uom]))

(defn- swob-ml-number
  "The number ELEMENTS spell for ELEMENT-NAME, or nil when they spell none."
  [elements element-name]
  (when-let [text (swob-ml-text elements element-name)]
    (or (parse-long text) (parse-double text))))

(defn- swob-ml-observed-at
  "The time ELEMENTS give for the observation."
  [elements]
  (swob-ml-text elements :date_tm))

;;; Environment Canada's SWOB-ML: the publication

(defrecord SwobMlPublication [elements]
  IPublication
  (observed-at [_]
    (swob-ml-observed-at elements))
  (quantity-under [_ element-name unit-normalizer]
    (when-let [value (swob-ml-number elements element-name)]
      (published-quantity unit-normalizer value (swob-ml-unit elements element-name))))
  (readings [publication unit-normalizer]
    (swob-readings publication unit-normalizer)))

(defn- swob-ml-publication
  "SWOB-ML TEXT, as a publication."
  [text]
  (->SwobMlPublication (swob-ml-elements text)))

(defrecord SwobMlStrategy []
  IShapeStrategy
  (recognizes? [_ published]
    (swob-ml? published))
  (normalize-shape [_ published unit-normalizer]
    (observation-in (swob-ml-publication published) unit-normalizer)))

;;; Environment Canada's API, api.weather.gc.ca's swob-realtime: reading it

(defn- swob-realtime?
  "Whether TEXT is a swob-realtime FeatureCollection."
  [text]
  (str/includes? text "\"msc_id-value\""))

(defn- swob-realtime-properties
  "The properties of the station in swob-realtime TEXT."
  [text]
  (-> text parsed-json :features first :properties))

(defn- swob-realtime-number
  "The number PROPERTIES hold for ELEMENT-NAME, or nil."
  [properties element-name]
  (a-number (get properties element-name)))

;; Each element's unit is its sibling `<element>-uom`, as
;; pyregence.weather-stations.observations.CA/properties->display-name->value-with-uom reads it.
(defn- swob-realtime-unit
  "The unit PROPERTIES spell for ELEMENT-NAME."
  [properties element-name]
  (get properties (keyword (str (name element-name) "-uom"))))

(defn- swob-realtime-observed-at
  "The time PROPERTIES give for the observation."
  [properties]
  (:date_tm-value properties))

;;; Environment Canada's API: the publication

(defrecord SwobRealtimePublication [properties]
  IPublication
  (observed-at [_]
    (swob-realtime-observed-at properties))
  (quantity-under [_ element-name unit-normalizer]
    (when-let [value (swob-realtime-number properties element-name)]
      (published-quantity unit-normalizer value (swob-realtime-unit properties element-name))))
  (readings [publication unit-normalizer]
    (swob-readings publication unit-normalizer)))

(defn- swob-realtime-publication
  "swob-realtime TEXT, as a publication."
  [text]
  (->SwobRealtimePublication (swob-realtime-properties text)))

(defrecord SwobRealtimeStrategy []
  IShapeStrategy
  (recognizes? [_ published]
    (swob-realtime? published))
  (normalize-shape [_ published unit-normalizer]
    (observation-in (swob-realtime-publication published) unit-normalizer)))

;;; The US National Weather Service's API, api.weather.gov: reading it

(defn- nws?
  "Whether TEXT is an api.weather.gov observation."
  [text]
  (str/includes? text "\"stationId\""))

(defn- nws-properties
  "The properties of the observation in api.weather.gov TEXT."
  [text]
  (:properties (parsed-json text)))

(defn- nws-property-names
  "The name of every property in PROPERTIES."
  [properties]
  (keys properties))

(defn- nws-number
  "The number PROPERTIES hold for PROPERTY, or nil."
  [properties property]
  (a-number (get-in properties [property :value])))

(defn- nws-unit
  "The unit PROPERTIES spell for PROPERTY."
  [properties property]
  (get-in properties [property :unitCode]))

(defn- nws-observed-at
  "The time PROPERTIES give for the observation."
  [properties]
  (:timestamp properties))

;; Adapted from the CamelCase->title in
;; pyregence.weather-stations.observations.US/properties->display-name->value-with-uom,
;; naming the reading rather than its display label.
(def ^:private nws-property->reading
  "NWS properties that measure what one of ECCC's readings measures, so a
   station shows one name for one measurement whichever agency runs it."
  {:temperature :air-temperature
   :dewpoint    :dew-point-temperature})

(defn- nws-reading-by-name
  "The reading named by the NWS property PROPERTY: `relativeHumidity` is
   `:relative-humidity`, `maxTemperatureLast24Hours` is
   `:max-temperature-last-24-hours`."
  [property]
  (-> (name property)
      (str/replace #"(?<=[a-z0-9])(?=[A-Z])|(?<=[a-z])(?=\d)" "-")
      str/lower-case
      keyword))

(defn- nws-reading
  "The reading the NWS property PROPERTY measures: ECCC's reading when it
   measures the same thing, otherwise the one its name says."
  [property]
  (or (nws-property->reading property)
      (nws-reading-by-name property)))

;;; The US National Weather Service's API: the publication

(defn- nws-readings
  "Each reading PUBLICATION publishes a number for among PROPERTY-NAMES, its
   unit read by UNIT-NORMALIZER."
  [publication property-names unit-normalizer]
  (into {}
        (for [property property-names
              :let  [measured (quantity-under publication property unit-normalizer)]
              :when measured]
          [(nws-reading property) measured])))

(defrecord NwsPublication [properties]
  IPublication
  (observed-at [_]
    (nws-observed-at properties))
  (quantity-under [_ property unit-normalizer]
    (when-let [value (nws-number properties property)]
      (published-quantity unit-normalizer value (nws-unit properties property))))
  (readings [publication unit-normalizer]
    (nws-readings publication (nws-property-names properties) unit-normalizer)))

(defn- nws-publication
  "api.weather.gov TEXT, as a publication."
  [text]
  (->NwsPublication (nws-properties text)))

(defrecord NwsStrategy []
  IShapeStrategy
  (recognizes? [_ published]
    (nws? published))
  (normalize-shape [_ published unit-normalizer]
    (observation-in (nws-publication published) unit-normalizer)))

;;; A shape no strategy recognizes

(defrecord UnrecognizedShapeStrategy []
  IShapeStrategy
  (recognizes? [_ _]
    true)
  (normalize-shape [_ _ _]
    observation/unreadable))

;;; The registry

(def ^:private strategies
  "Every registered strategy, in the order registered."
  (atom []))

(defn- register-strategy!
  "From now on, normalize whatever STRATEGY recognizes with STRATEGY."
  [strategy]
  (swap! strategies conj strategy))

(defn- strategy-for
  "The strategy for the shape PUBLISHED is in, or the one for an unrecognized
   shape."
  [published]
  (or (some (fn [strategy] (when (recognizes? strategy published) strategy)) @strategies)
      (->UnrecognizedShapeStrategy)))

(register-strategy! (->SwobMlStrategy))
(register-strategy! (->SwobRealtimeStrategy))
(register-strategy! (->NwsStrategy))

;;; The realization

(defrecord RegistryObservationNormalizer [unit-normalizer]
  observation-normalizer/IObservationNormalizer
  (normalize [_ published]
    (normalize-shape (strategy-for published) published unit-normalizer)))

(defn ObservationNormalizer
  "Named for the concept, as every realization's one exported constructor is."
  [unit-normalizer]
  (->RegistryObservationNormalizer unit-normalizer))