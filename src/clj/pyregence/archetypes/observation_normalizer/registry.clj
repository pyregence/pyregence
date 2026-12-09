(ns pyregence.archetypes.observation-normalizer.registry
  (:require [clojure.data.json                          :as json]
            [clojure.data.xml                           :as xml]
            [clojure.string                             :as str]
            [clojure.walk                               :as walk]
            [pyregence.api.observation-normalizer       :as observation-normalizer]
            [pyregence.api.unit-normalizer              :as unit-normalizer]
            [pyregence.datatypes.observation            :as observation]
            [pyregence.datatypes.quantity               :as quantity]))

(defprotocol IShapeStrategy
  (recognizes? [strategy published])
  (normalize-shape [strategy published unit-normalizer]))

(defprotocol IPublication
  (observed-at [publication])
  (quantity-under [publication published-name unit-normalizer])
  (readings [publication unit-normalizer]))

(defn- published-quantity
  [unit-normalizer ^Number value ^String spelled-unit]
  (quantity/->quantity value (unit-normalizer/canonical-unit unit-normalizer spelled-unit)))

(defn- observation-in
  [publication unit-normalizer]
  (observation/->observation (observed-at publication) (readings publication unit-normalizer)))

(defn- parsed-json
  [^String text]
  (json/read-str text :key-fn keyword))

(defn- a-number
  [x]
  (when (number? x) x))

(def ^:private reading->swob-elements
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
  [publication ^clojure.lang.IPersistentVector element-names unit-normalizer]
  (some (fn [element-name] (quantity-under publication element-name unit-normalizer)) element-names))

(defn- swob-readings
  [publication unit-normalizer]
  (into {}
        (for [[reading element-names] reading->swob-elements
              :let  [measured (preferred-quantity publication element-names unit-normalizer)]
              :when measured]
          [reading measured])))

(defn- swob-ml?
  [^String text]
  (str/includes? text "http://dms.ec.gc.ca/schema/point-observation/"))

(defn- parsed-xml
  [^String text]
  (try
    (walk/postwalk identity (xml/parse-str text))
    (catch Exception _
      nil)))

(defn- swob-ml-elements
  [^String text]
  (into {}
        (for [node  (-> text parsed-xml xml-seq)
              :when (= :element (:tag node))]
          [(keyword (-> node :attrs :name)) (:attrs node)])))

(defn- swob-ml-text
  [^clojure.lang.IPersistentMap elements ^clojure.lang.Keyword element-name]
  (get-in elements [element-name :value]))

(defn- swob-ml-unit
  [^clojure.lang.IPersistentMap elements ^clojure.lang.Keyword element-name]
  (get-in elements [element-name :uom]))

(defn- swob-ml-number
  [^clojure.lang.IPersistentMap elements ^clojure.lang.Keyword element-name]
  (when-let [text (swob-ml-text elements element-name)]
    (or (parse-long text) (parse-double text))))

(defn- swob-ml-observed-at
  [^clojure.lang.IPersistentMap elements]
  (swob-ml-text elements :date_tm))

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
  [^String text]
  (->SwobMlPublication (swob-ml-elements text)))

(defrecord SwobMlStrategy []
  IShapeStrategy
  (recognizes? [_ published]
    (swob-ml? published))
  (normalize-shape [_ published unit-normalizer]
    (observation-in (swob-ml-publication published) unit-normalizer)))

(defn- swob-realtime?
  [^String text]
  (str/includes? text "\"msc_id-value\""))

(defn- swob-realtime-properties
  [^String text]
  (-> text parsed-json :features first :properties))

(defn- swob-realtime-number
  [^clojure.lang.IPersistentMap properties ^clojure.lang.Keyword element-name]
  (a-number (get properties element-name)))

(defn- swob-realtime-unit
  [^clojure.lang.IPersistentMap properties ^clojure.lang.Keyword element-name]
  (get properties (keyword (str (name element-name) "-uom"))))

(defn- swob-realtime-observed-at
  [^clojure.lang.IPersistentMap properties]
  (:date_tm-value properties))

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
  [^String text]
  (->SwobRealtimePublication (swob-realtime-properties text)))

(defrecord SwobRealtimeStrategy []
  IShapeStrategy
  (recognizes? [_ published]
    (swob-realtime? published))
  (normalize-shape [_ published unit-normalizer]
    (observation-in (swob-realtime-publication published) unit-normalizer)))

(defn- nws?
  [^String text]
  (str/includes? text "\"stationId\""))

(defn- nws-properties
  [^String text]
  (:properties (parsed-json text)))

(defn- nws-property-names
  [^clojure.lang.IPersistentMap properties]
  (keys properties))

(defn- nws-number
  [^clojure.lang.IPersistentMap properties ^clojure.lang.Keyword property]
  (a-number (get-in properties [property :value])))

(defn- nws-unit
  [^clojure.lang.IPersistentMap properties ^clojure.lang.Keyword property]
  (get-in properties [property :unitCode]))

(defn- nws-observed-at
  [^clojure.lang.IPersistentMap properties]
  (:timestamp properties))

(def ^:private nws-property->reading
  {:temperature :air-temperature
   :dewpoint    :dew-point-temperature})

(defn- nws-reading-by-name
  [^clojure.lang.Keyword property]
  (-> (name property)
      (str/replace #"(?<=[a-z0-9])(?=[A-Z])|(?<=[a-z])(?=\d)" "-")
      str/lower-case
      keyword))

(defn- nws-reading
  [^clojure.lang.Keyword property]
  (or (nws-property->reading property)
      (nws-reading-by-name property)))

(defn- nws-readings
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
  [^String text]
  (->NwsPublication (nws-properties text)))

(defrecord NwsStrategy []
  IShapeStrategy
  (recognizes? [_ published]
    (nws? published))
  (normalize-shape [_ published unit-normalizer]
    (observation-in (nws-publication published) unit-normalizer)))

(defrecord UnrecognizedShapeStrategy []
  IShapeStrategy
  (recognizes? [_ _]
    true)
  (normalize-shape [_ _ _]
    observation/unreadable))

(def ^:private strategies
  (atom []))

(defn- register-strategy!
  [strategy]
  (swap! strategies conj strategy))

(defn- strategy-for
  [^String published]
  (or (some (fn [strategy] (when (recognizes? strategy published) strategy)) @strategies)
      (->UnrecognizedShapeStrategy)))

(register-strategy! (->SwobMlStrategy))
(register-strategy! (->SwobRealtimeStrategy))
(register-strategy! (->NwsStrategy))

(defrecord RegistryObservationNormalizer [unit-normalizer]
  observation-normalizer/IObservationNormalizer
  (normalize [_ published]
    (normalize-shape (strategy-for published) published unit-normalizer)))

(defn ObservationNormalizer
  [unit-normalizer]
  (->RegistryObservationNormalizer unit-normalizer))