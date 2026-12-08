(ns pyregence.archetypes.partner-networks.datamart-test
  (:require [clojure.test                                :refer [deftest is]]
            [pyregence.api.partner-networks              :as partner-networks]
            [pyregence.archetypes.partner-networks       :as arch.partner-networks]
            [pyregence.archetypes.partner-networks.datamart :as arch.partner-networks.datamart]
            [pyregence.clock                             :as clock]
            [pyregence.wiring                            :as wiring])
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
      (wiring/with-wiring
        (reify
          wiring/IWiring
          (-partner-networks [_]
            (arch.partner-networks.datamart/PartnerNetworks (str "http://127.0.0.1:" (.getPort (.getAddress datamart)))
                                                            1000
                                                            (reify
                                                              clock/IClock
                                                              (now-ms [_] 1796070600000)))))
        (let [partner-networks (arch.partner-networks/=>PartnerNetworks)]
          (partner-networks/refresh-networks! partner-networks)
          (is (= #{"bc-forestry"}
                 (partner-networks/networks-of partner-networks "1029")))))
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
      (wiring/with-wiring
        (reify
          wiring/IWiring
          (-partner-networks [_]
            (arch.partner-networks.datamart/PartnerNetworks (str "http://127.0.0.1:" (.getPort (.getAddress datamart)))
                                                            1000
                                                            (reify
                                                              clock/IClock
                                                              (now-ms [_] 1796070600000)))))
        (let [partner-networks (arch.partner-networks/=>PartnerNetworks)]
          (partner-networks/refresh-networks! partner-networks)
          (reset! down? true)
          (partner-networks/refresh-networks! partner-networks)
          (is (= #{"bc-forestry"}
                 (partner-networks/networks-of partner-networks "1029")))))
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
      (wiring/with-wiring
        (reify
          wiring/IWiring
          (-partner-networks [_]
            (arch.partner-networks.datamart/PartnerNetworks (str "http://127.0.0.1:" (.getPort (.getAddress datamart)))
                                                            1000
                                                            (reify
                                                              clock/IClock
                                                              (now-ms [_] 1796070600000)))))
        (let [partner-networks (arch.partner-networks/=>PartnerNetworks)]
          (partner-networks/refresh-networks! partner-networks)
          (reset! down? true)
          (partner-networks/refresh-networks! partner-networks)
          (is (= #{"bc-forestry"}
                 (partner-networks/networks-of partner-networks "1029")))))
      (finally
        (.stop datamart 0)))))

(deftest a-network-missing-from-the-days-partners-listing-keeps-its-stations
  ;; On the second refresh the partners listing no longer names bc-forestry,
  ;; as before its first file of the day.
  (let [not-filed? (atom false)
        datamart   (doto (HttpServer/create (InetSocketAddress. "127.0.0.1" 0) 0)
                     (.createContext "/20261130/WXO-DD/observations/swob-ml/partners/"
                                     (reify
                                       HttpHandler
                                       (handle [_ exchange]
                                         (let [listed {"/20261130/WXO-DD/observations/swob-ml/partners/"
                                                       (if @not-filed? ["ab-firewx/"] ["ab-firewx/" "bc-forestry/"])
                                                       "/20261130/WXO-DD/observations/swob-ml/partners/ab-firewx/20261130/"
                                                       ["3050019/"]
                                                       "/20261130/WXO-DD/observations/swob-ml/partners/bc-forestry/20261130/"
                                                       ["1029/"]}
                                               path   (.getPath (.getRequestURI exchange))
                                               reply  (.getBytes (apply str (map (fn [entry] (str "<a href=\"" entry "\">" entry "</a>"))
                                                                                 (get listed path)))
                                                                 "UTF-8")]
                                           (.sendResponseHeaders exchange 200 (alength reply))
                                           (with-open [body (.getResponseBody exchange)]
                                             (.write body reply))))))
                     (.start))]
    (try
      (wiring/with-wiring
        (reify
          wiring/IWiring
          (-partner-networks [_]
            (arch.partner-networks.datamart/PartnerNetworks (str "http://127.0.0.1:" (.getPort (.getAddress datamart)))
                                                            1000
                                                            (reify
                                                              clock/IClock
                                                              (now-ms [_] 1796070600000)))))
        (let [partner-networks (arch.partner-networks/=>PartnerNetworks)]
          (partner-networks/refresh-networks! partner-networks)
          (reset! not-filed? true)
          (partner-networks/refresh-networks! partner-networks)
          (is (= #{"bc-forestry"}
                 (partner-networks/networks-of partner-networks "1029")))))
      (finally
        (.stop datamart 0)))))

(deftest a-station-missing-from-its-networks-day-listing-keeps-its-network
  ;; On the second refresh bc-forestry's day listing names another station
  ;; but not 1029 yet, as just after 00:00 UTC.
  (let [early?   (atom false)
        datamart (doto (HttpServer/create (InetSocketAddress. "127.0.0.1" 0) 0)
                   (.createContext "/20261130/WXO-DD/observations/swob-ml/partners/"
                                   (reify
                                     HttpHandler
                                     (handle [_ exchange]
                                       (let [listed {"/20261130/WXO-DD/observations/swob-ml/partners/"
                                                     ["bc-forestry/"]
                                                     "/20261130/WXO-DD/observations/swob-ml/partners/bc-forestry/20261130/"
                                                     (if @early? ["1030/"] ["1029/" "1030/"])}
                                             path   (.getPath (.getRequestURI exchange))
                                             reply  (.getBytes (apply str (map (fn [entry] (str "<a href=\"" entry "\">" entry "</a>"))
                                                                               (get listed path)))
                                                               "UTF-8")]
                                         (.sendResponseHeaders exchange 200 (alength reply))
                                         (with-open [body (.getResponseBody exchange)]
                                           (.write body reply))))))
                   (.start))]
    (try
      (wiring/with-wiring
        (reify
          wiring/IWiring
          (-partner-networks [_]
            (arch.partner-networks.datamart/PartnerNetworks (str "http://127.0.0.1:" (.getPort (.getAddress datamart)))
                                                            1000
                                                            (reify
                                                              clock/IClock
                                                              (now-ms [_] 1796070600000)))))
        (let [partner-networks (arch.partner-networks/=>PartnerNetworks)]
          (partner-networks/refresh-networks! partner-networks)
          (reset! early? true)
          (partner-networks/refresh-networks! partner-networks)
          (is (= #{"bc-forestry"}
                 (partner-networks/networks-of partner-networks "1029")))))
      (finally
        (.stop datamart 0)))))

(deftest a-refresh-that-reads-every-network-listing-says-so
  (let [datamart (doto (HttpServer/create (InetSocketAddress. "127.0.0.1" 0) 0)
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
                                         (.sendResponseHeaders exchange 200 (alength reply))
                                         (with-open [body (.getResponseBody exchange)]
                                           (.write body reply))))))
                   (.start))]
    (try
      (wiring/with-wiring
        (reify
          wiring/IWiring
          (-partner-networks [_]
            (arch.partner-networks.datamart/PartnerNetworks (str "http://127.0.0.1:" (.getPort (.getAddress datamart)))
                                                            1000
                                                            (reify
                                                              clock/IClock
                                                              (now-ms [_] 1796070600000)))))
        (is (true? (partner-networks/refresh-networks! (arch.partner-networks/=>PartnerNetworks)))))
      (finally
        (.stop datamart 0)))))

(deftest a-refresh-that-cannot-read-the-days-partners-listing-says-it-fell-short
  (let [datamart (doto (HttpServer/create (InetSocketAddress. "127.0.0.1" 0) 0)
                   (.createContext "/20261130/WXO-DD/observations/swob-ml/partners/"
                                   (reify
                                     HttpHandler
                                     (handle [_ exchange]
                                       (.sendResponseHeaders exchange 503 -1)
                                       (.close exchange))))
                   (.start))]
    (try
      (wiring/with-wiring
        (reify
          wiring/IWiring
          (-partner-networks [_]
            (arch.partner-networks.datamart/PartnerNetworks (str "http://127.0.0.1:" (.getPort (.getAddress datamart)))
                                                            1000
                                                            (reify
                                                              clock/IClock
                                                              (now-ms [_] 1796070600000)))))
        (is (false? (partner-networks/refresh-networks! (arch.partner-networks/=>PartnerNetworks)))))
      (finally
        (.stop datamart 0)))))

(deftest a-refresh-that-cannot-read-a-networks-listing-says-it-fell-short
  (let [datamart (doto (HttpServer/create (InetSocketAddress. "127.0.0.1" 0) 0)
                   (.createContext "/20261130/WXO-DD/observations/swob-ml/partners/"
                                   (reify
                                     HttpHandler
                                     (handle [_ exchange]
                                       (let [path (.getPath (.getRequestURI exchange))]
                                         (if (= "/20261130/WXO-DD/observations/swob-ml/partners/" path)
                                           (let [reply (.getBytes "<a href=\"bc-forestry/\">bc-forestry/</a>" "UTF-8")]
                                             (.sendResponseHeaders exchange 200 (alength reply))
                                             (with-open [body (.getResponseBody exchange)]
                                               (.write body reply)))
                                           (do (.sendResponseHeaders exchange 503 -1)
                                               (.close exchange)))))))
                   (.start))]
    (try
      (wiring/with-wiring
        (reify
          wiring/IWiring
          (-partner-networks [_]
            (arch.partner-networks.datamart/PartnerNetworks (str "http://127.0.0.1:" (.getPort (.getAddress datamart)))
                                                            1000
                                                            (reify
                                                              clock/IClock
                                                              (now-ms [_] 1796070600000)))))
        (is (false? (partner-networks/refresh-networks! (arch.partner-networks/=>PartnerNetworks)))))
      (finally
        (.stop datamart 0)))))
