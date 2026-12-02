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
    "Whether PUBLISHED, a String, the body of an agency's reply, is in the shape
     STRATEGY normalizes.")
  (normalize-shape [strategy published unit-normalizer]
    "The observation PUBLISHED holds, PUBLISHED being a String, the body of an
     agency's reply, in the shape STRATEGY normalizes, its units read by
     UNIT-NORMALIZER, an IUnitNormalizer."))

(defprotocol IPublication
  (observed-at [publication]
    "When the station made the observation PUBLICATION publishes.")
  (quantity-under [publication published-name unit-normalizer]
    "The quantity PUBLICATION publishes under PUBLISHED-NAME, a Keyword, the
     agency's own name for the measurement: a SWOB element such as :air_temp, or
     an NWS property such as :relativeHumidity. Its unit is read by
     UNIT-NORMALIZER, an IUnitNormalizer, or nil when it publishes no number
     there.")
  (readings [publication unit-normalizer]
    "Each reading PUBLICATION publishes, as a quantity keyed by reading, its
     units read by UNIT-NORMALIZER, an IUnitNormalizer."))

;;; Common to every shape

(defn- published-quantity
  "VALUE, a Number, whole or fractional, in the unit spelled SPELLED-UNIT, a
   String as the agency spelled it, e.g. 15.1 and \"°C\" or 101080 and
   \"wmoUnit:Pa\", as a quantity in the unit UNIT-NORMALIZER, an
   IUnitNormalizer, reads that spelling as."
  [unit-normalizer ^Number value ^String spelled-unit]
  (quantity/->quantity value (unit-normalizer/canonical-unit unit-normalizer spelled-unit)))

(defn- observation-in
  "The observation PUBLICATION, an IPublication, publishes, its units read by
   UNIT-NORMALIZER, an IUnitNormalizer."
  [publication unit-normalizer]
  (observation/->observation (observed-at publication) (readings publication unit-normalizer)))

(defn- parsed-json
  "TEXT, a String of JSON, as an agency replied, parsed, its keys keywords."
  [^String text]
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
  "The quantity PUBLICATION, an IPublication, publishes under the first of
   ELEMENT-NAMES, a vector of SWOB element names as Keywords in the order
   preferred, e.g. [:air_temp :avg_air_temp_pst2mts], that holds a number, its
   unit read by UNIT-NORMALIZER, an IUnitNormalizer, or nil when none does."
  [publication ^clojure.lang.IPersistentVector element-names unit-normalizer]
  (some (fn [element-name] (quantity-under publication element-name unit-normalizer)) element-names))

(defn- swob-readings
  "Each reading PyreCast shows that PUBLICATION, an IPublication, measures, by
   the first of its SWOB elements, in the order the business prefers them,
   that holds a number, its units read by UNIT-NORMALIZER, an IUnitNormalizer."
  [publication unit-normalizer]
  (into {}
        (for [[reading element-names] reading->swob-elements
              :let  [measured (preferred-quantity publication element-names unit-normalizer)]
              :when measured]
          [reading measured])))

;;; Environment Canada's SWOB-ML: reading it

(defn- swob-ml?
  "Whether TEXT, a String, the body of an agency's reply, is SWOB-ML."
  [^String text]
  (str/includes? text "http://dms.ec.gc.ca/schema/point-observation/"))

;; Copied from pyregence.utils/xml-str->safe-parse-str.
(defn- parsed-xml
  "TEXT, a String, the body of an agency's reply, parsed as XML, or nil when it
   is not XML."
  [^String text]
  (try
    (walk/postwalk identity (xml/parse-str text))
    (catch Exception _
      nil)))

(defn- swob-ml-elements
  "The attributes of every <element> in SWOB-ML TEXT, a String such as
   <element name=\"air_temp\" uom=\"°C\" value=\"15.1\"/>, keyed by its name
   as a Keyword."
  [^String text]
  (into {}
        (for [node  (-> text parsed-xml xml-seq)
              :when (= :element (:tag node))]
          [(keyword (-> node :attrs :name)) (:attrs node)])))

(defn- swob-ml-text
  "The text ELEMENTS, a map of each <element>'s name, as a Keyword, to its
   attributes, e.g. {:air_temp {:name \"air_temp\" :uom \"°C\" :value
   \"15.1\"}}, hold for ELEMENT-NAME, a SWOB element name such as :air_temp, or
   nil."
  [^clojure.lang.IPersistentMap elements ^clojure.lang.Keyword element-name]
  (get-in elements [element-name :value]))

(defn- swob-ml-unit
  "The unit ELEMENTS, a map of each <element>'s name, as a Keyword, to its
   attributes, e.g. {:air_temp {:name \"air_temp\" :uom \"°C\" :value
   \"15.1\"}}, spell for ELEMENT-NAME, a SWOB element name such as :air_temp."
  [^clojure.lang.IPersistentMap elements ^clojure.lang.Keyword element-name]
  (get-in elements [element-name :uom]))

(defn- swob-ml-number
  "The number ELEMENTS, a map of each <element>'s name, as a Keyword, to its
   attributes, e.g. {:air_temp {:name \"air_temp\" :uom \"°C\" :value
   \"15.1\"}}, spell for ELEMENT-NAME, a SWOB element name such as :air_temp, or
   nil when they spell none."
  [^clojure.lang.IPersistentMap elements ^clojure.lang.Keyword element-name]
  (when-let [text (swob-ml-text elements element-name)]
    (or (parse-long text) (parse-double text))))

(defn- swob-ml-observed-at
  "The time ELEMENTS, a map of each <element>'s name, as a Keyword, to its
   attributes, e.g. {:air_temp {:name \"air_temp\" :uom \"°C\" :value
   \"15.1\"}}, give for the observation under :date_tm, e.g.
   \"2026-11-06T17:00:00.000Z\"."
  [^clojure.lang.IPersistentMap elements]
  (swob-ml-text elements :date_tm))

;;; Environment Canada's SWOB-ML: the publication

(defrecord SwobMlPublication [^clojure.lang.IPersistentMap elements]
  IPublication
  (observed-at [_]
    (swob-ml-observed-at elements))
  (quantity-under [_ element-name unit-normalizer]
    (when-let [value (swob-ml-number elements element-name)]
      (published-quantity unit-normalizer value (swob-ml-unit elements element-name))))
  (readings [publication unit-normalizer]
    (swob-readings publication unit-normalizer)))

(defn- swob-ml-publication
  "SWOB-ML TEXT, a String, the body of a dd.weather.gc.ca reply, as a
   publication."
  [^String text]
  (->SwobMlPublication (swob-ml-elements text)))

(defrecord SwobMlStrategy []
  IShapeStrategy
  (recognizes? [_ published]
    (swob-ml? published))
  (normalize-shape [_ published unit-normalizer]
    (observation-in (swob-ml-publication published) unit-normalizer)))

;;; Environment Canada's API, api.weather.gc.ca's swob-realtime: reading it

(defn- swob-realtime?
  "Whether TEXT, a String, the body of an agency's reply, is a swob-realtime
   FeatureCollection."
  [^String text]
  (str/includes? text "\"msc_id-value\""))

(defn- swob-realtime-properties
  "The properties of the station in swob-realtime TEXT, a String, the body
   of an api.weather.gc.ca reply: its first feature's."
  [^String text]
  (-> text parsed-json :features first :properties))

(defn- swob-realtime-number
  "The number PROPERTIES, the station's GeoJSON properties with keyword keys,
   each element's number under its name and the unit under its sibling
   `<element>-uom`, e.g. {:air_temp 6.8 :air_temp-uom \"°C\" :date_tm-value
   \"2026-11-30T21:00:00.000Z\"}, hold for ELEMENT-NAME, a SWOB element name
   such as :air_temp, or nil."
  [^clojure.lang.IPersistentMap properties ^clojure.lang.Keyword element-name]
  (a-number (get properties element-name)))

;; Each element's unit is its sibling `<element>-uom`, as
;; pyregence.weather-stations.observations.CA/properties->display-name->value-with-uom reads it.
(defn- swob-realtime-unit
  "The unit PROPERTIES, the station's GeoJSON properties with keyword keys, each
   element's number under its name and the unit under its sibling
   `<element>-uom`, e.g. {:air_temp 6.8 :air_temp-uom \"°C\" :date_tm-value
   \"2026-11-30T21:00:00.000Z\"}, spell for ELEMENT-NAME, a SWOB element name
   such as :air_temp."
  [^clojure.lang.IPersistentMap properties ^clojure.lang.Keyword element-name]
  (get properties (keyword (str (name element-name) "-uom"))))

(defn- swob-realtime-observed-at
  "The time PROPERTIES, the station's GeoJSON properties with keyword keys, each
   element's number under its name and the unit under its sibling
   `<element>-uom`, e.g. {:air_temp 6.8 :air_temp-uom \"°C\" :date_tm-value
   \"2026-11-30T21:00:00.000Z\"}, give for the observation under
   :date_tm-value."
  [^clojure.lang.IPersistentMap properties]
  (:date_tm-value properties))

;;; Environment Canada's API: the publication

(defrecord SwobRealtimePublication [^clojure.lang.IPersistentMap properties]
  IPublication
  (observed-at [_]
    (swob-realtime-observed-at properties))
  (quantity-under [_ element-name unit-normalizer]
    (when-let [value (swob-realtime-number properties element-name)]
      (published-quantity unit-normalizer value (swob-realtime-unit properties element-name))))
  (readings [publication unit-normalizer]
    (swob-readings publication unit-normalizer)))

(defn- swob-realtime-publication
  "swob-realtime TEXT, a String, as a publication."
  [^String text]
  (->SwobRealtimePublication (swob-realtime-properties text)))

(defrecord SwobRealtimeStrategy []
  IShapeStrategy
  (recognizes? [_ published]
    (swob-realtime? published))
  (normalize-shape [_ published unit-normalizer]
    (observation-in (swob-realtime-publication published) unit-normalizer)))

;;; The US National Weather Service's API, api.weather.gov: reading it

(defn- nws?
  "Whether TEXT, a String, the body of an agency's reply, is an api.weather.gov
   observation."
  [^String text]
  (str/includes? text "\"stationId\""))

(defn- nws-properties
  "The properties of the observation in api.weather.gov TEXT, a String, the
   body of its /stations/{id}/observations/latest reply."
  [^String text]
  (:properties (parsed-json text)))

(defn- nws-property-names
  "The name of every property in PROPERTIES, the observation's GeoJSON
   properties with keyword keys, each measured property a map of :value and
   :unitCode, e.g. {:temperature {:value 15.6 :unitCode \"wmoUnit:degC\"}
   :timestamp \"2026-11-30T20:34:00+00:00\"}."
  [^clojure.lang.IPersistentMap properties]
  (keys properties))

(defn- nws-number
  "The number PROPERTIES, the observation's GeoJSON properties with keyword
   keys, each measured property a map of :value and :unitCode, e.g.
   {:temperature {:value 15.6 :unitCode \"wmoUnit:degC\"} :timestamp
   \"2026-11-30T20:34:00+00:00\"}, hold under :value for PROPERTY, an NWS
   property name such as :temperature, or nil."
  [^clojure.lang.IPersistentMap properties ^clojure.lang.Keyword property]
  (a-number (get-in properties [property :value])))

(defn- nws-unit
  "The unit PROPERTIES, the observation's GeoJSON properties with keyword keys,
   each measured property a map of :value and :unitCode, e.g. {:temperature
   {:value 15.6 :unitCode \"wmoUnit:degC\"} :timestamp
   \"2026-11-30T20:34:00+00:00\"}, spell under :unitCode for PROPERTY, an NWS
   property name such as :temperature."
  [^clojure.lang.IPersistentMap properties ^clojure.lang.Keyword property]
  (get-in properties [property :unitCode]))

(defn- nws-observed-at
  "The time PROPERTIES, the observation's GeoJSON properties with keyword keys,
   each measured property a map of :value and :unitCode, e.g. {:temperature
   {:value 15.6 :unitCode \"wmoUnit:degC\"} :timestamp
   \"2026-11-30T20:34:00+00:00\"}, give for the observation under :timestamp."
  [^clojure.lang.IPersistentMap properties]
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
  "The reading named by the NWS property PROPERTY, a camelCase Keyword:
   `relativeHumidity` is `:relative-humidity`, `maxTemperatureLast24Hours` is
   `:max-temperature-last-24-hours`."
  [^clojure.lang.Keyword property]
  (-> (name property)
      (str/replace #"(?<=[a-z0-9])(?=[A-Z])|(?<=[a-z])(?=\d)" "-")
      str/lower-case
      keyword))

(defn- nws-reading
  "The reading the NWS property PROPERTY, a camelCase Keyword such as
   :relativeHumidity, measures: ECCC's reading when it measures the same thing,
   otherwise the one its name says."
  [^clojure.lang.Keyword property]
  (or (nws-property->reading property)
      (nws-reading-by-name property)))

;;; The US National Weather Service's API: the publication

(defn- nws-readings
  "Each reading PUBLICATION, an IPublication, publishes a number for among
   PROPERTY-NAMES, a seq of NWS property names as camelCase Keywords, e.g.
   (:temperature :relativeHumidity :timestamp), its unit read by
   UNIT-NORMALIZER, an IUnitNormalizer."
  [publication ^clojure.lang.Sequential property-names unit-normalizer]
  (into {}
        (for [property property-names
              :let  [measured (quantity-under publication property unit-normalizer)]
              :when measured]
          [(nws-reading property) measured])))

(defrecord NwsPublication [^clojure.lang.IPersistentMap properties]
  IPublication
  (observed-at [_]
    (nws-observed-at properties))
  (quantity-under [_ property unit-normalizer]
    (when-let [value (nws-number properties property)]
      (published-quantity unit-normalizer value (nws-unit properties property))))
  (readings [publication unit-normalizer]
    (nws-readings publication (nws-property-names properties) unit-normalizer)))

(defn- nws-publication
  "api.weather.gov TEXT, a String, as a publication."
  [^String text]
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
  "From now on, normalize whatever STRATEGY, an IShapeStrategy, recognizes
   with STRATEGY."
  [strategy]
  (swap! strategies conj strategy))

(defn- strategy-for
  "The strategy, an IShapeStrategy, for the shape PUBLISHED, a String, the body
   of an agency's reply, is in, or the one for an unrecognized shape."
  [^String published]
  (or (some (fn [strategy] (when (recognizes? strategy published) strategy)) @strategies)
      (->UnrecognizedShapeStrategy)))

(register-strategy! (->SwobMlStrategy))
(register-strategy! (->SwobRealtimeStrategy))
(register-strategy! (->NwsStrategy))

;;; The realization

(defrecord ^{:doc "An observation normalizer reading units by
                   UNIT-NORMALIZER, an IUnitNormalizer."}
  RegistryObservationNormalizer [unit-normalizer]
  observation-normalizer/IObservationNormalizer
  (normalize [_ published]
    (normalize-shape (strategy-for published) published unit-normalizer)))

(defn ObservationNormalizer
  "Named for the concept, as every realization's one exported constructor is.
   It reads units by UNIT-NORMALIZER, an IUnitNormalizer."
  [unit-normalizer]
  (->RegistryObservationNormalizer unit-normalizer))