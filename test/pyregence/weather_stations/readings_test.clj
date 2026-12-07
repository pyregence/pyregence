(ns pyregence.weather-stations.readings-test
  (:require [clojure.test                        :refer [deftest is]]
            [pyregence.datatypes.observation     :as observation]
            [pyregence.weather-stations.readings :as readings]))

(deftest a-swob-ml-station-file-keeps-its-time-and-readings
  ;; Mechanic Settlement, New Brunswick, as Environment Canada published it.
  (is (= (observation/->observation "2026-11-06T17:00:00.000Z"
                                    {:air-temperature   {:value 15.1 :unit "°C"}
                                     :relative-humidity {:value 100 :unit "%"}})
         (readings/swob-ml
          (str "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"no\"?>"
               "<om:ObservationCollection xmlns:om=\"http://www.opengis.net/om/1.0\""
               " xmlns=\"http://dms.ec.gc.ca/schema/point-observation/2.0\">"
               "<om:member><om:Observation>"
               "<om:metadata><set><identification-elements>"
               "<element name=\"msc_id\" uom=\"unitless\" value=\"8102848\"/>"
               "<element name=\"date_tm\" uom=\"datetime\" value=\"2026-11-06T17:00:00.000Z\"/>"
               "</identification-elements></set></om:metadata>"
               "<om:result><elements>"
               "<element name=\"air_temp\" uom=\"°C\" value=\"15.1\"/>"
               "<element name=\"rel_hum\" uom=\"%\" value=\"100\"/>"
               "</elements></om:result>"
               "</om:Observation></om:member>"
               "</om:ObservationCollection>")))))

(deftest a-swob-realtime-reply-keeps-its-time-and-readings
  ;; Mechanic Settlement, from api.weather.gc.ca's swob-realtime.
  (is (= (observation/->observation "2026-11-06T17:00:00.000Z"
                                    {:air-temperature   {:value 15.1 :unit "°C"}
                                     :relative-humidity {:value 100 :unit "%"}})
         (readings/swob-realtime
          (str "{\"type\": \"FeatureCollection\","
               " \"features\": [{\"type\": \"Feature\","
               " \"properties\": {\"msc_id-value\": \"8102848\","
               " \"date_tm-value\": \"2026-11-06T17:00:00.000Z\","
               " \"air_temp\": 15.1, \"air_temp-uom\": \"°C\","
               " \"rel_hum\": 100, \"rel_hum-uom\": \"%\"}}]}")))))

(deftest a-nws-reply-keeps-its-time-and-readings-under-ecccs-names
  ;; Sacramento Executive Airport, from api.weather.gov. Its temperature and
  ;; dewpoint read as ECCC's air temperature and dew point temperature.
  (is (= (observation/->observation "2026-11-09T21:10:00+00:00"
                                    {:air-temperature       {:value 22 :unit "°C"}
                                     :dew-point-temperature {:value 9.4 :unit "°C"}
                                     :relative-humidity     {:value 46.465665330029 :unit "%"}
                                     :barometric-pressure   {:value 101080 :unit "Pa"}})
         (readings/nws-latest
          (str "{\"type\": \"Feature\","
               " \"properties\": {\"stationId\": \"KSAC\","
               " \"timestamp\": \"2026-11-09T21:10:00+00:00\","
               " \"temperature\": {\"unitCode\": \"wmoUnit:degC\", \"value\": 22},"
               " \"dewpoint\": {\"unitCode\": \"wmoUnit:degC\", \"value\": 9.4},"
               " \"windGust\": {\"unitCode\": \"wmoUnit:km_h-1\", \"value\": null},"
               " \"barometricPressure\": {\"unitCode\": \"wmoUnit:Pa\", \"value\": 101080},"
               " \"relativeHumidity\": {\"unitCode\": \"wmoUnit:percent\", \"value\": 46.465665330029}}}")))))

(deftest a-unit-spelling-pyrecast-does-not-know-is-shown-without-a-unit
  (is (= {:present-weather {:value 3 :unit nil}}
         (observation/readings
          (readings/swob-realtime
           (str "{\"features\": [{\"properties\": {\"date_tm-value\": \"2026-11-06T17:00:00.000Z\","
                " \"prsnt_wx_1\": 3, \"prsnt_wx_1-uom\": \"code\"}}]}"))))))

(deftest a-reply-with-no-observation-in-it-is-unreadable
  (is (= observation/unreadable
         (readings/swob-realtime "{\"type\": \"FeatureCollection\", \"features\": []}")))
  (is (= observation/unreadable
         (readings/nws-latest "{\"station\": \"KSAC\"}")))
  (is (= observation/unreadable
         (readings/swob-ml "not xml"))))
