(ns pyregence.weather-stations.readings
  "Each agency's reply read into an observation: {:observed-at \"2026-11-06T17:00:00.000Z\"
   :readings {:air-temperature {:value 15.1 :unit \"°C\"}}}. A reply without
   an observation in it reads as unreadable."
  (:require [clojure.data.json               :as json]
            [clojure.data.xml                :as xml]
            [clojure.string                  :as str]
            [pyregence.datatypes.observation :as observation]))

(def ^:private unit-symbols
  "How the panel writes each unit, by every spelling an agency uses for it.
   A spelling missing here is shown as the value alone."
  {"°C"                     "°C"
   "%"                      "%"
   "km/h"                   "km/h"
   "°"                      "°"
   "hPa"                    "hPa"
   "mm"                     "mm"
   "cm"                     "cm"
   "kg/m²"                  "kg/m²"
   "wmoUnit:degC"           "°C"
   "wmoUnit:percent"        "%"
   "wmoUnit:km_h-1"         "km/h"
   "wmoUnit:degree_(angle)" "°"
   "wmoUnit:Pa"             "Pa"
   "wmoUnit:m"              "m"})

(defn- reading
  [value spelled-unit]
  {:value value :unit (unit-symbols spelled-unit)})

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

(defn- swob-readings
  "One reading per entry of `reading->swob-elements`, from the first of its
   elements that ELEMENT-READING gives a reading for."
  [element-reading]
  (into {}
        (keep (fn [[reading-name element-names]]
                (when-let [measured (some element-reading element-names)]
                  [reading-name measured])))
        reading->swob-elements))

(defn swob-ml
  "The observation in a SWOB-ML station file, as the Datamart serves it."
  [^String body]
  (let [elements (try
                   (into {}
                         (for [node  (xml-seq (xml/parse-str body))
                               :when (= :element (:tag node))]
                           [(keyword (-> node :attrs :name)) (:attrs node)]))
                   (catch Exception _ {}))]
    (if-let [observed-at (get-in elements [:date_tm :value])]
      (observation/->observation
       observed-at
       (swob-readings (fn [element-name]
                        (let [{:keys [value uom]} (elements element-name)]
                          (when-let [n (and value (or (parse-long value) (parse-double value)))]
                            (reading n uom))))))
      observation/unreadable)))

(defn swob-realtime
  "The observation in ECCC's swob-realtime reply, a GeoJSON FeatureCollection
   whose first feature holds each element's number under its name and its
   unit under `<name>-uom`."
  [^String body]
  (let [properties (-> (json/read-str body :key-fn keyword) :features first :properties)]
    (if-let [observed-at (:date_tm-value properties)]
      (observation/->observation
       observed-at
       (swob-readings (fn [element-name]
                        (let [value (get properties element-name)]
                          (when (number? value)
                            (reading value (get properties (keyword (str (name element-name) "-uom")))))))))
      observation/unreadable)))

(def ^:private nws-property->reading
  "NWS properties that measure what one of ECCC's readings measures, so a
   station shows one name for one measurement whichever agency runs it."
  {:temperature :air-temperature
   :dewpoint    :dew-point-temperature})

(defn- nws-reading-name
  "`:relativeHumidity` is `:relative-humidity`, `:maxTemperatureLast24Hours`
   is `:max-temperature-last-24-hours`."
  [property]
  (or (nws-property->reading property)
      (-> (name property)
          (str/replace #"(?<=[a-z0-9])(?=[A-Z])|(?<=[a-z])(?=\d)" "-")
          str/lower-case
          keyword)))

(defn nws-latest
  "The observation in the NWS's latest-observation reply, a GeoJSON Feature
   whose measured properties are maps of :value and :unitCode."
  [^String body]
  (let [properties (:properties (json/read-str body :key-fn keyword))]
    (if-let [observed-at (and (:stationId properties) (:timestamp properties))]
      (observation/->observation
       observed-at
       (into {}
             (keep (fn [[property {:keys [value unitCode]}]]
                     (when (number? value)
                       [(nws-reading-name property) (reading value unitCode)])))
             (filter (comp map? val) properties)))
      observation/unreadable)))
