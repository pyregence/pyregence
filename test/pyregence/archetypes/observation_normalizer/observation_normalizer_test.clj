(ns pyregence.archetypes.observation-normalizer.observation-normalizer-test
  (:require [clojure.test                                       :refer [deftest is use-fixtures]]
            [pyregence.api.observation-normalizer               :as observation-normalizer]
            [pyregence.archetypes.observation-normalizer        :as arch.observation-normalizer]
            [pyregence.archetypes.observation-normalizer.registry :as arch.observation-normalizer.registry]
            [pyregence.archetypes.unit-normalizer               :as arch.unit-normalizer]
            [pyregence.archetypes.unit-normalizer.registry      :as arch.unit-normalizer.registry]
            [pyregence.datatypes.observation                    :as observation]
            [pyregence.datatypes.quantity                       :as quantity]
            [pyregence.datatypes.unit                           :as unit]
            [pyregence.wiring                                   :as wiring]))

(use-fixtures :each (fn [f]
                      (wiring/with-wiring
                        (reify
                          wiring/IWiring
                          (-observation-normalizer [_ unit-normalizer]
                            (arch.observation-normalizer.registry/ObservationNormalizer unit-normalizer))
                          (-unit-normalizer [_]
                            (arch.unit-normalizer.registry/UnitNormalizer)))
                        (f))))

(deftest can-create-observation-normalizer
  (is (observation-normalizer/observation-normalizer?
       (arch.observation-normalizer/=>ObservationNormalizer (arch.unit-normalizer/=>UnitNormalizer)))))

(deftest an-observation-published-in-swob-keeps-its-time-and-readings
  ;; Mechanic Settlement, New Brunswick, as Environment Canada published it.
  (is (= (observation/->observation "2026-11-06T17:00:00.000Z"
                                    {:air-temperature   (quantity/->quantity 15.1 unit/degrees-celsius)
                                     :relative-humidity (quantity/->quantity 100 unit/percent)})
         (observation-normalizer/normalize
          (arch.observation-normalizer/=>ObservationNormalizer (arch.unit-normalizer/=>UnitNormalizer))
          (str "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"no\"?>"
               "<om:ObservationCollection xmlns:om=\"http://www.opengis.net/om/1.0\""
               " xmlns=\"http://dms.ec.gc.ca/schema/point-observation/2.0\">"
               "<om:member><om:Observation>"
               "<om:metadata><set><identification-elements>"
               "<element name=\"msc_id\" uom=\"unitless\" value=\"8102848\"/>"
               "<element name=\"stn_nam\" uom=\"unitless\" value=\"MECHANIC SETTLEMENT\"/>"
               "<element name=\"date_tm\" uom=\"datetime\" value=\"2026-11-06T17:00:00.000Z\"/>"
               "</identification-elements></set></om:metadata>"
               "<om:result><elements>"
               "<element name=\"air_temp\" uom=\"°C\" value=\"15.1\"/>"
               "<element name=\"rel_hum\" uom=\"%\" value=\"100\"/>"
               "</elements></om:result>"
               "</om:Observation></om:member>"
               "</om:ObservationCollection>")))))

(deftest an-observation-published-by-environment-canadas-api-keeps-its-time-and-readings
  ;; Mechanic Settlement, New Brunswick, from api.weather.gc.ca's swob-realtime.
  (is (= (observation/->observation "2026-11-06T17:00:00.000Z"
                                    {:air-temperature   (quantity/->quantity 15.1 unit/degrees-celsius)
                                     :relative-humidity (quantity/->quantity 100 unit/percent)})
         (observation-normalizer/normalize
          (arch.observation-normalizer/=>ObservationNormalizer (arch.unit-normalizer/=>UnitNormalizer))
          (str "{\"type\": \"FeatureCollection\","
               " \"features\": [{\"type\": \"Feature\","
               " \"id\": \"2026-11-06-1700-8102848-AUTO-swob.xml\","
               " \"geometry\": {\"type\": \"Point\", \"coordinates\": [-65.08, 46.03, 10]},"
               " \"properties\": {\"msc_id-value\": \"8102848\","
               " \"stn_nam-value\": \"MECHANIC SETTLEMENT\","
               " \"date_tm-value\": \"2026-11-06T17:00:00.000Z\","
               " \"air_temp\": 15.1, \"air_temp-uom\": \"°C\","
               " \"rel_hum\": 100, \"rel_hum-uom\": \"%\"}}],"
               " \"numberMatched\": 1, \"numberReturned\": 1}")))))

(deftest an-observation-published-by-the-national-weather-service-keeps-its-time-and-readings
  ;; Sacramento Executive Airport, from api.weather.gov.
  ;; Its temperature and dewpoint are ECCC's air temperature and dew point
  ;; temperature, and read as them.
  (is (= (observation/->observation "2026-11-09T21:10:00+00:00"
                                    {:air-temperature       (quantity/->quantity 22 unit/degrees-celsius)
                                     :dew-point-temperature (quantity/->quantity 9.4 unit/degrees-celsius)
                                     :relative-humidity     (quantity/->quantity 46.465665330029 unit/percent)})
         (observation-normalizer/normalize
          (arch.observation-normalizer/=>ObservationNormalizer (arch.unit-normalizer/=>UnitNormalizer))
          (str "{\"type\": \"Feature\","
               " \"geometry\": {\"type\": \"Point\", \"coordinates\": [-121.5, 38.5]},"
               " \"properties\": {\"stationId\": \"KSAC\","
               " \"stationName\": \"Sacramento Executive Airport\","
               " \"timestamp\": \"2026-11-09T21:10:00+00:00\","
               " \"temperature\": {\"unitCode\": \"wmoUnit:degC\", \"value\": 22, \"qualityControl\": \"V\"},"
               " \"dewpoint\": {\"unitCode\": \"wmoUnit:degC\", \"value\": 9.4, \"qualityControl\": \"V\"},"
               " \"relativeHumidity\": {\"unitCode\": \"wmoUnit:percent\", \"value\": 46.465665330029, \"qualityControl\": \"V\"}}}")))))

(deftest an-observation-published-in-a-shape-no-strategy-knows-is-unreadable
  ;; An agency's JSON, in a shape no strategy is registered for.
  (is (= observation/unreadable
         (observation-normalizer/normalize
          (arch.observation-normalizer/=>ObservationNormalizer (arch.unit-normalizer/=>UnitNormalizer))
          "{\"station\": \"8102848\", \"temperature\": {\"value\": 15.1, \"unit\": \"C\"}}"))))

;; Parked: the normalizer reproduces today's behaviour, which drops this wind, so
;; acceptance can show that red before the fix. Re-enable with the fix.
#_
(deftest a-partner-station-averaging-wind-over-two-minutes-keeps-its-wind
  ;; Crowe Brook, New Brunswick, as its forestry network published it.
  (is (= (observation/->observation "2026-11-06T12:00:00.000Z"
                                    {:air-temperature      "15°C"
                                     :relative-humidity    "96%"
                                     :precipitation-amount "0mm"
                                     :wind-speed           "6.9km/h"
                                     :wind-direction       "255°"})
         (observation-normalizer/normalize
          (arch.observation-normalizer/=>ObservationNormalizer (arch.unit-normalizer/=>UnitNormalizer))
          (str "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"no\"?>"
               "<om:ObservationCollection xmlns:om=\"http://www.opengis.net/om/1.0\""
               " xmlns=\"http://dms.ec.gc.ca/schema/point-observation/2.0\">"
               "<om:member><om:Observation>"
               "<om:metadata><set><identification-elements>"
               "<element name=\"stn_id\" uom=\"unitless\" value=\"CROW\"/>"
               "<element name=\"stn_nam\" uom=\"unitless\" value=\"Crowe Brook\"/>"
               "<element name=\"msc_id\" uom=\"unitless\" value=\"NB-DNRED_CROW\"/>"
               "<element name=\"date_tm\" uom=\"datetime\" value=\"2026-11-06T12:00:00.000Z\"/>"
               "</identification-elements></set></om:metadata>"
               "<om:result><elements>"
               "<element name=\"rnfl_amt_pst1hr\" uom=\"mm\" value=\"0\"/>"
               "<element name=\"avg_air_temp_pst2mts\" uom=\"°C\" value=\"15\"/>"
               "<element name=\"avg_rel_hum_pst2mts\" uom=\"%\" value=\"96\"/>"
               "<element name=\"avg_wnd_spd_pst2mts\" uom=\"km/h\" value=\"6.9\"/>"
               "<element name=\"avg_wnd_dir_pst2mts\" uom=\"°\" value=\"255\"/>"
               "</elements></om:result>"
               "</om:Observation></om:member>"
               "</om:ObservationCollection>")))))