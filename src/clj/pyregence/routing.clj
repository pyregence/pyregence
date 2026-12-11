(ns pyregence.routing
  (:require [pyregence.authentication                 :as authentication]
            [pyregence.cameras                        :as cameras]
            [pyregence.capabilities                   :as capabilities]
            [pyregence.email                          :as email]
            [pyregence.handlers                       :refer [clj-handler render-page]]
            [pyregence.marketplace                    :as marketplace]
            [pyregence.match-drop                     :as match-drop]
            [pyregence.red-flag                       :as red-flag]
            [pyregence.session                        :as session]
            [pyregence.weather-stations               :as weather-stations]
            [pyregence.weather-stations.CA.xml-server :as ca-xml-server]))

(def routes
  {;; Page Routes
   [:get "/"]                                        {:handler (render-page "/")}
   [:get "/account-settings"]                        {:handler     (render-page "/account-settings")
                                                     :auth-type   :member
                                                     :auth-action :redirect}
   [:get "/backup-codes"]                            {:handler (render-page "/backup-codes")
                                                     :auth-type :member
                                                     :auth-action :redirect}
   [:get "/disable-2fa"]                             {:handler (render-page "/disable-2fa")
                                                     :auth-type :member
                                                     :auth-action :redirect}
   [:get "/switch-2fa"]                              {:handler (render-page "/switch-2fa")
                                                     :auth-type :member
                                                     :auth-action :redirect}
   [:get "/dashboard"]                               {:handler (render-page "/dashboard")
                                                     :auth-type #{:match-drop :member}
                                                     :auth-action :redirect}
   [:get "/forecast"]                                {:handler (render-page "/forecast")}
   [:get "/help"]                                    {:handler (render-page "/help")}
   [:get "/login"]                                   {:handler (render-page "/login")}
   [:get "/long-term-forecast"]                      {:handler (render-page "/long-term-forecast")}
   [:get "/near-term-forecast"]                      {:handler (render-page "/near-term-forecast")}
   [:get "/privacy-policy"]                          {:handler (render-page "/privacy-policy")}
   [:get "/register"]                                {:handler (render-page "/register")}
   [:get "/reset-password"]                          {:handler (render-page "/reset-password")}
   [:get "/setup-2fa"]                               {:handler (render-page "/setup-2fa")
                                                     :auth-type :member
                                                     :auth-action :redirect}
   [:get "/terms-of-use"]                            {:handler (render-page "/terms-of-use")}
   [:get "/verify-2fa"]                              {:handler (render-page "/verify-2fa")}
   [:get "/verify-email"]                            {:handler (render-page "/verify-email")}

   ;; Users API
   ;; {:log-args? false} wherever an argument is a password, a token or a 2FA code.
   ;; -- Core Authentication
   [:post "/clj/log-in"]                             {:handler (clj-handler authentication/log-in {:log-args? false})
                                                     :auth-type :token
                                                     :auth-action :block}
   [:post "/clj/log-out"]                            {:handler (clj-handler authentication/log-out)
                                                     :auth-type :token
                                                     :auth-action :block}
   ;; The heartbeat. :member and not :token, because consulting the session is
   ;; the entire point: a beat has to be refused when the session is gone, and
   ;; :token routes deliberately skip the liveness gate.
   [:post "/clj/note-activity"]                      {:handler (clj-handler session/note-activity)
                                                     :auth-type :member
                                                     :auth-action :block}
   [:post "/clj/check-reset-link"]                   {:handler (clj-handler authentication/check-reset-link {:log-args? false})
                                                     :auth-type :token
                                                     :auth-action :block}
   [:post "/clj/send-reset-code"]                    {:handler (clj-handler authentication/send-reset-code {:log-args? false})
                                                     :auth-type :token
                                                     :auth-action :block}
   [:post "/clj/verify-reset-code"]                  {:handler (clj-handler authentication/verify-reset-code {:log-args? false})
                                                     :auth-type :token
                                                     :auth-action :block}
   [:post "/clj/set-user-password"]                  {:handler (clj-handler authentication/set-user-password {:log-args? false})
                                                     :auth-type :token
                                                     :auth-action :block}
   [:post "/clj/verify-2fa"]                         {:handler (clj-handler authentication/verify-2fa {:log-args? false})
                                                     :auth-type :token
                                                     :auth-action :block}
   ;; :token, since a login still waiting on its code asks too. The handler reads the session itself.
   [:post "/clj/send-2fa-code"]                      {:handler (clj-handler authentication/send-2fa-code)
                                                     :auth-type :token
                                                     :auth-action :block}
   [:post "/clj/verify-user-email"]                  {:handler (clj-handler authentication/verify-user-email {:log-args? false})
                                                     :auth-type :token
                                                     :auth-action :block}

   ;; -- TOTP Management
   [:post "/clj/begin-totp-setup"]                   {:handler (clj-handler authentication/begin-totp-setup)
                                                     :auth-type :member
                                                     :auth-action :block}
   [:post "/clj/complete-totp-setup"]                {:handler (clj-handler authentication/complete-totp-setup {:log-args? false})
                                                     :auth-type :member
                                                     :auth-action :block}
   [:post "/clj/get-backup-codes"]                   {:handler (clj-handler authentication/get-backup-codes)
                                                     :auth-type :member
                                                     :auth-action :block}
   [:post "/clj/regenerate-backup-codes"]            {:handler (clj-handler authentication/regenerate-backup-codes {:log-args? false})
                                                     :auth-type :member
                                                     :auth-action :block}
   [:post "/clj/enable-email-2fa"]                   {:handler (clj-handler authentication/enable-email-2fa {:log-args? false})
                                                     :auth-type :member
                                                     :auth-action :block}
   [:post "/clj/disable-2fa"]                        {:handler (clj-handler authentication/disable-2fa {:log-args? false})
                                                     :auth-type :member
                                                     :auth-action :block}

   ;; -- User Management
   [:post "/clj/add-new-user"]                       {:handler (clj-handler authentication/add-new-user {:log-args? false})
                                                     :auth-type :token
                                                     :auth-action :block}
   [:post "/clj/delete-users"]                       {:handler     (clj-handler authentication/delete-users)
                                                     :auth-type   #{:token :super-admin}
                                                     :auth-action :block}
   [:post "/clj/get-current-user-settings"]          {:handler (clj-handler authentication/get-current-user-settings)
                                                     :auth-type :member
                                                     :auth-action :block}
   [:post "/clj/get-password-set-date"]              {:handler     (clj-handler authentication/get-password-set-date)
                                                     :auth-type   :member
                                                     :auth-action :block}
   [:post "/clj/get-user-name-by-email"]             {:handler (clj-handler authentication/get-current-user-name-by-email)
                                                     :auth-type   :member
                                                     :auth-action :block}
   [:post "/clj/update-own-user-name"]               {:handler (clj-handler authentication/update-own-user-name)
                                                     :auth-type #{:member :token}
                                                     :auth-action :block}
   [:post "/clj/update-users-roles"]                 {:handler (clj-handler authentication/update-users-roles)
                                                     :auth-type #{:organization-admin :small-utility :token}
                                                     :auth-action :block}

   [:post "/clj/update-users-status"]                {:handler (clj-handler authentication/update-users-status)
                                                     :auth-type #{:organization-admin :small-utility :token}
                                                     :auth-action :block}

   ;; -- Access Control
   [:post "/clj/get-user-match-drop-access"]         {:handler (clj-handler authentication/get-user-match-drop-access)
                                                     :auth-type #{:member :token}
                                                     :auth-action :block}
   [:post "/clj/update-user-match-drop-access"]      {:handler (clj-handler authentication/update-user-match-drop-access)
                                                     :auth-type #{:account-manager :token}
                                                     :auth-action :block}

   ;; -- Organization Management
   [:post "/clj/add-org-users"]                      {:handler (clj-handler authentication/add-org-users)
                                                     :auth-type #{:organization-admin :small-utility :token}
                                                     :auth-action :block}

   [:post "/clj/get-all-organizations"]              {:handler (clj-handler authentication/get-all-organizations)
                                                     :auth-type #{:account-manager :token}
                                                     :auth-action :block}
   [:post "/clj/get-all-users"]                      {:handler (clj-handler authentication/get-all-users)
                                                     :auth-type #{:account-manager :token}
                                                     :auth-action :block}
   [:post "/clj/get-current-user-organization"]      {:handler (clj-handler authentication/get-current-user-organization)
                                                     :auth-type #{:member :token}
                                                     :auth-action :block}
   [:post "/clj/get-observations-from-ca-xml-server"] {:handler (clj-handler ca-xml-server/get-observations)
                                                       :auth-type #{:token :member}
                                                       :auth-action :block}
   [:post "/clj/get-org-member-users"]               {:handler (clj-handler authentication/get-org-member-users)
                                                     :auth-type #{:organization-admin :small-utility :token}
                                                     :auth-action :block}
   [:post "/clj/get-orgs-with-system-assets"]        {:handler     (clj-handler authentication/get-orgs-with-system-assets)
                                                     :auth-type   #{:organization-member :small-utility :token}
                                                     :auth-action :block}
   [:post "/clj/get-psps-organizations"]             {:handler (clj-handler authentication/get-psps-organizations)
                                                     :auth-type :token
                                                     :auth-action :block}
   [:post "/clj/update-org-info"]                    {:handler (clj-handler authentication/update-org-info)
                                                     :auth-type #{:organization-admin :small-utility :token}
                                                     :auth-action :block}

   ;; Cameras API
   [:post "/clj/get-cameras"]                        {:handler (clj-handler cameras/get-cameras)
                                                     :auth-type :token
                                                     :auth-action :block}
   ;; Weather Station API
   [:post "/clj/get-weather-stations"]               {:handler (clj-handler weather-stations/get-weather-stations)
                                                     :auth-type   #{:member :token}
                                                     :auth-action :block}

   [:post "/clj/get-current-image"]                  {:handler (clj-handler cameras/get-current-image)
                                                     :auth-type :token
                                                     :auth-action :block}

   ;; Capabilities API
   [:post "/clj/get-all-layers"]                     {:handler (clj-handler capabilities/get-all-layers)
                                                     :auth-type :token
                                                     :auth-action :block}
   [:post "/clj/get-fire-names"]                     {:handler (clj-handler capabilities/get-fire-names)
                                                     :auth-type :token
                                                     :auth-action :block}
   [:post "/clj/get-layer-name"]                     {:handler (clj-handler capabilities/get-layer-name)
                                                     :auth-type :token
                                                     :auth-action :block}
   [:post "/clj/get-layers"]                         {:handler (clj-handler capabilities/get-layers)
                                                     :auth-type :token
                                                     :auth-action :block}
   [:post "/clj/get-user-layers"]                    {:handler (clj-handler capabilities/get-user-layers)
                                                     :auth-type #{:organization-member :small-utility :token}
                                                     :auth-action :block}
   [:get "/clj/remove-workspace"]                    {:handler (clj-handler capabilities/remove-workspace!)
                                                     :auth-type :token
                                                     :auth-action :block}
   [:get "/clj/set-all-capabilities"]                {:handler (clj-handler capabilities/set-all-capabilities!)
                                                     :auth-type :token
                                                     :auth-action :block}
   [:get "/clj/set-capabilities"]                    {:handler (clj-handler capabilities/set-capabilities!)
                                                     :auth-type :token
                                                     :auth-action :block}

   ;; Email API
   [:post "/clj/send-email"]                         {:handler (clj-handler email/send-email!)
                                                     :auth-type :token
                                                     :auth-action :block}

   ;; Match Drop API
   [:post "/clj/delete-match-drop"]                  {:handler (clj-handler match-drop/delete-match-drop!)
                                                     :auth-type #{:match-drop :token}
                                                     :auth-action :block}
   [:post "/clj/get-match-drops"]                    {:handler (clj-handler match-drop/get-match-drops)
                                                     :auth-type #{:match-drop :token}
                                                     :auth-action :block}
   [:post "/clj/get-md-available-dates"]             {:handler (clj-handler match-drop/get-md-available-dates)
                                                     :auth-type #{:match-drop :token}
                                                     :auth-action :block}
   [:post "/clj/get-md-status"]                      {:handler (clj-handler match-drop/get-md-status)
                                                     :auth-type #{:match-drop :token}
                                                     :auth-action :block}
   [:post "/clj/initiate-md"]                        {:handler (clj-handler match-drop/initiate-md!)
                                                     :auth-type #{:match-drop :token}
                                                     :auth-action :block}
   [:post "/clj/get-fuel-extent"]                    {:handler (clj-handler match-drop/get-fuel-extent)
                                                     :auth-type #{:match-drop :token}
                                                     :auth-action :block}

   ;; Red Flag API
   [:post "/clj/get-red-flag-layer"]                 {:handler (clj-handler red-flag/get-red-flag-layer)
                                                     :auth-type :token
                                                     :auth-action :block}

   ;; Marketplace API
   [:post "/marketplace-signup"]                     {:handler marketplace/signup}
   [:post "/marketplace-login"]                      {:handler authentication/marketplace-sso-login}})
