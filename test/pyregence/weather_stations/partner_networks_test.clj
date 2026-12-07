(ns pyregence.weather-stations.partner-networks-test
  (:require [clojure.test                                :refer [deftest is]]
            [pyregence.datatypes.moment                  :as moment]
            [pyregence.weather-stations.partner-networks :as partner-networks])
  (:import [com.sun.net.httpserver HttpHandler HttpServer]
           [java.net InetSocketAddress]))

(deftest a-refresh-learns-which-network-files-a-partner-station
  ;; The Datamart on 2026-11-30: FIVE MILE's directory, 1029, is under
  ;; bc-forestry; ab-firewx holds other stations.
  (let [datamart (doto (HttpServer/create (InetSocketAddress. "127.0.0.1" 0) 0)
                   (.createContext "/20261130/WXO-DD/observations/swob-ml/partners/"
                                   (reify
                                     HttpHandler
                                     (handle [_ exchange]
                                       (let [listed {"/20261130/WXO-DD/observations/swob-ml/partners/"
                                                     ["ab-firewx/" "bc-forestry/"]
                                                     "/20261130/WXO-DD/observations/swob-ml/partners/ab-firewx/20261130/"
                                                     ["3050019/" "3050520/"]
                                                     "/20261130/WXO-DD/observations/swob-ml/partners/bc-forestry/20261130/"
                                                     ["1002/" "1029/"]}
                                             path   (.getPath (.getRequestURI exchange))
                                             reply  (.getBytes (str "<html><body><h1>Index of " path "</h1>"
                                                                    "<a href=\"/20261130/WXO-DD/observations/swob-ml/\">Parent Directory</a>"
                                                                    (apply str (map (fn [entry] (str "<a href=\"" entry "\">" entry "</a>"))
                                                                                    (get listed path)))
                                                                    "</body></html>")
                                                               "UTF-8")]
                                         (.sendResponseHeaders exchange (if (contains? listed path) 200 404) (alength reply))
                                         (with-open [body (.getResponseBody exchange)]
                                           (.write body reply))))))
                   (.start))]
    (try
      (let [partner-networks (atom {})]
        (partner-networks/refresh! partner-networks {:eccc-datamart-uri (str "http://127.0.0.1:" (.getPort (.getAddress datamart))) :request-timeout-ms 1000} (moment/->moment 1796070600000))
        (is (= #{"bc-forestry"}
               (get @partner-networks "1029"))))
      (finally
        (.stop datamart 0)))))

(deftest a-refresh-the-datamart-cannot-answer-keeps-what-was-learned
  (let [down?    (atom false)
        datamart (doto (HttpServer/create (InetSocketAddress. "127.0.0.1" 0) 0)
                   (.createContext "/20261130/WXO-DD/observations/swob-ml/partners/"
                                   (reify
                                     HttpHandler
                                     (handle [_ exchange]
                                       (let [listed {"/20261130/WXO-DD/observations/swob-ml/partners/"
                                                     ["bc-forestry/"]
                                                     "/20261130/WXO-DD/observations/swob-ml/partners/bc-forestry/20261130/"
                                                     ["1029/"]}
                                             path   (.getPath (.getRequestURI exchange))
                                             reply  (.getBytes (apply str (map (fn [entry] (str "<a href=\"" entry "\">" entry "</a>"))
                                                                               (get listed path)))
                                                               "UTF-8")]
                                         (if @down?
                                           (do (.sendResponseHeaders exchange 503 -1)
                                               (.close exchange))
                                           (do (.sendResponseHeaders exchange 200 (alength reply))
                                               (with-open [body (.getResponseBody exchange)]
                                                 (.write body reply))))))))
                   (.start))]
    (try
      (let [partner-networks (atom {})]
        (partner-networks/refresh! partner-networks {:eccc-datamart-uri (str "http://127.0.0.1:" (.getPort (.getAddress datamart))) :request-timeout-ms 1000} (moment/->moment 1796070600000))
        (reset! down? true)
        (partner-networks/refresh! partner-networks {:eccc-datamart-uri (str "http://127.0.0.1:" (.getPort (.getAddress datamart))) :request-timeout-ms 1000} (moment/->moment 1796070600000))
        (is (= #{"bc-forestry"}
               (get @partner-networks "1029"))))
      (finally
        (.stop datamart 0)))))

(deftest a-network-whose-listing-cannot-be-read-keeps-its-stations
  ;; The partners listing is served throughout; on the second refresh only
  ;; bc-forestry's day listing answers 503.
  (let [down?    (atom false)
        datamart (doto (HttpServer/create (InetSocketAddress. "127.0.0.1" 0) 0)
                   (.createContext "/20261130/WXO-DD/observations/swob-ml/partners/"
                                   (reify
                                     HttpHandler
                                     (handle [_ exchange]
                                       (let [listed {"/20261130/WXO-DD/observations/swob-ml/partners/"
                                                     ["ab-firewx/" "bc-forestry/"]
                                                     "/20261130/WXO-DD/observations/swob-ml/partners/ab-firewx/20261130/"
                                                     ["3050019/"]
                                                     "/20261130/WXO-DD/observations/swob-ml/partners/bc-forestry/20261130/"
                                                     ["1029/"]}
                                             path   (.getPath (.getRequestURI exchange))
                                             reply  (.getBytes (apply str (map (fn [entry] (str "<a href=\"" entry "\">" entry "</a>"))
                                                                               (get listed path)))
                                                               "UTF-8")]
                                         (if (and @down?
                                                  (= "/20261130/WXO-DD/observations/swob-ml/partners/bc-forestry/20261130/" path))
                                           (do (.sendResponseHeaders exchange 503 -1)
                                               (.close exchange))
                                           (do (.sendResponseHeaders exchange 200 (alength reply))
                                               (with-open [body (.getResponseBody exchange)]
                                                 (.write body reply))))))))
                   (.start))]
    (try
      (let [partner-networks (atom {})]
        (partner-networks/refresh! partner-networks {:eccc-datamart-uri (str "http://127.0.0.1:" (.getPort (.getAddress datamart))) :request-timeout-ms 1000} (moment/->moment 1796070600000))
        (reset! down? true)
        (partner-networks/refresh! partner-networks {:eccc-datamart-uri (str "http://127.0.0.1:" (.getPort (.getAddress datamart))) :request-timeout-ms 1000} (moment/->moment 1796070600000))
        (is (= #{"bc-forestry"}
               (get @partner-networks "1029"))))
      (finally
        (.stop datamart 0)))))
