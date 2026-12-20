;; This Source Code Form is subject to the terms of the Mozilla Public
;; License, v. 2.0. If a copy of the MPL was not distributed with this
;; file, You can obtain one at http://mozilla.org/MPL/2.0/.
;;
;; Copyright (c) ZakaCoding

(ns app.main.ui.studio.dashboard.connect
  "The two-step \"Connect AI\" flow of the dashboard card (F1 · 03).

  Step 1 is one click. It does what a member used to do by hand in
  Settings > Integrations and in /studio:

  1. reuse the account's valid MCP key, or create one, with the same RPC
     commands the Integrations page uses (a valid key is never replaced:
     creating one deletes the old key and unpairs every client using it);
  2. hand the key to Studio once, in the body of a same-origin POST, so it
     stores the editor connection;
  3. turn the MCP switch of the profile on, so an open file connects.

  The key is a local value of that one call. It is never put in a URL, the
  app state, browser storage, the DOM or a log line.

  Who is connected is not asked here: see `app.main.ui.studio.shell-state`
  and `app.main.ui.studio.ai-state`."
  (:require
   [app.common.time :as ct]
   [app.config :as cf]
   [app.main.broadcast :as mbc]
   [app.main.data.modal :as modal]
   [app.main.data.profile :as du]
   [app.main.repo :as rp]
   [app.main.store :as st]
   [app.main.ui.studio.dashboard.rules :as rules]
   [app.main.ui.studio.shell-client :as shell]
   [app.main.ui.studio.shell-state :as ss]
   [app.util.i18n :refer [tr]]
   [beicon.v2.core :as rx]
   [cuerdas.core :as str]
   [potok.v2.core :as ptk]))

(def ^:private api-uri "/studio/api/editor-shell/")
(def ^:private shell-header "X-Design-Studio-Shell")
(def guide-uri cf/mcp-help-center-uri)

;; --- Studio

(defn- store-connection
  "A promise of `:connected` or a `rules/failure` keyword. `mcp-key` goes in the
  request body, nowhere else."
  [mcp-key]
  (-> (js/fetch (str api-uri "connection")
                #js {:method "POST"
                     :credentials "same-origin"
                     :headers (js-obj "Content-Type" "application/json"
                                      shell-header "1")
                     :body (js/JSON.stringify #js {:mcpKey mcp-key})})
      (.then (fn [response]
               (if (.-ok response)
                 :connected
                 (-> (.json response)
                     (.catch (constantly nil))
                     (.then (fn [data]
                              (rules/failure (.-status response)
                                             (when (object? data)
                                               (unchecked-get data "reason")))))))))
      (.catch (constantly :failed))))

;; --- Editor

(defn- ensure-key
  "A promise of the account's MCP key: the valid one it has, else a new
  one without an expiry (Penpot's own default)."
  []
  (js/Promise.
   (fn [resolve reject]
     (->> (rp/cmd! :get-access-tokens)
          (rx/mapcat
           (fn [tokens]
             (if-let [mcp-key (rules/usable-key tokens (ct/now))]
               (rx/of mcp-key)
               (->> (rp/cmd! :create-access-token {:name "MCP key" :type "mcp"})
                    (rx/map :token)))))
          (rx/take 1)
          (rx/subs! resolve reject)))))

(defn- forget-cached-state!
  "The tab's cached Studio answer still says \"not connected\"."
  []
  (shell/store-remove! :session "state"))

(defn activate!
  "Step 1. A promise of `:connected` or of `:session`, `:no-access`,
  `:busy` or `:failed`. Never rejects, and never says why in terms of the
  key."
  []
  (-> (ensure-key)
      (.then (fn [mcp-key]
               (if (and (string? mcp-key) (not (str/blank? mcp-key)))
                 (store-connection mcp-key)
                 :failed)))
      (.then (fn [outcome]
               (when (= :connected outcome)
                 (forget-cached-state!)
                 ;; As Settings > Integrations does after it creates a key:
                 ;; the profile switch, then the open editor tabs.
                 (st/emit! (du/update-profile-props {:mcp-enabled true})
                           (mbc/event :mcp/enable {}))
                 (ss/refresh-after-change!))
               outcome))
      ;; The RPC error may describe the request; nothing of it is shown.
      (.catch (constantly :failed))))

(defn- turn-off
  "Turns AI off for the account: the profile switch and the open editor
  tabs, then its MCP key, so that no AI app reaches a design. The keys are
  asked for here, because the list Settings loaded is older than a key
  step 1 has just made."
  []
  (ptk/reify ::turn-off
    ptk/WatchEvent
    (watch [_ _ _]
      (rx/concat
       (rx/of (du/update-profile-props {:mcp-enabled false})
              (mbc/event :mcp/disable {}))
       (->> (rp/cmd! :get-access-tokens)
            (rx/mapcat
             (fn [tokens]
               (->> (rx/from (filterv #(= "mcp" (:type %)) tokens))
                    (rx/map (fn [{:keys [id]}]
                              (du/delete-access-token
                               (with-meta {:id id}
                                 {:on-success #(st/emit! (du/fetch-access-tokens))}))))))))))))

(defn confirm-turn-off!
  "Asks first: turning AI off cuts off every app at once. `on-off` (or nil)
  is called when the member says yes."
  [on-off]
  (st/emit! (modal/show {:type :confirm
                         :title (tr "ds.ai.revoke.title")
                         :message (tr "ds.ai.revoke.message")
                         :accept-label (tr "ds.ai.apps.revoke")
                         :on-accept (fn [_]
                                      (when (some? on-off) (on-off))
                                      (st/emit! (turn-off)))})))

(def guides
  "The setup guide of each AI app step 2 offers."
  {:claude "/start/guides/claude-mcp"
   :codex  "/start/guides/codex-mcp"
   :other  guide-uri})
