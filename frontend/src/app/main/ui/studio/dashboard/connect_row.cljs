;; This Source Code Form is subject to the terms of the Mozilla Public
;; License, v. 2.0. If a copy of the MPL was not distributed with this
;; file, You can obtain one at http://mozilla.org/MPL/2.0/.
;;
;; Copyright (c) ZakaCoding

(ns app.main.ui.studio.dashboard.connect-row
  "The \"Connect your AI\" row of the dashboard home: one thin line between
  Craft and the recent files (owner, 20 Dec 2026), in the place of the
  two-step card that stood under them, out of sight. It says how far the
  member is and opens Settings > AI access, where the two steps are. The
  member can close it (kept per browser); it is gone once an AI app is
  connected."
  (:require-macros [app.main.style :as stl])
  (:require
   [app.config :as cf]
   [app.main.router :as rt]
   [app.main.store :as st]
   [app.main.ui.studio.dashboard.icons :as icons]
   [app.main.ui.studio.dashboard.rules :as rules]
   [app.main.ui.studio.ds :as sds]
   [app.main.ui.studio.settings-shell.icons :as settings-icons]
   [app.main.ui.studio.shell-client :as shell]
   [app.main.ui.studio.shell-state :as ss]
   [app.util.i18n :refer [tr]]
   [rumext.v2 :as mf]))

(def ^:private closed-key "connect-row-closed")

(mf/defc connect-row*
  []
  (let [{:keys [status]} (ss/use-ai)
        closed*  (mf/use-state #(true? (shell/store-get :local closed-key)))
        waiting? (= status :tab-ready)

        on-open
        (mf/use-fn #(st/emit! (rt/nav :settings-integrations)))

        on-close
        (mf/use-fn
         (fn [_]
           (shell/store-set! :local closed-key true)
           (reset! closed* true)))]

    (when (and (contains? cf/flags :mcp)
               (rules/connect-row? status (deref closed*)))
      [:section {:class (stl/css :row)
                 :aria-labelledby "ds-connect-row-title"
                 :data-testid "ds-connect-row"
                 :data-ai-state (name status)}
       [:> settings-icons/plug* {:size "m" :class (stl/css :icon)}]
       [:div {:class (stl/css :text)}
        [:h2 {:id "ds-connect-row-title" :class (stl/css :title)}
         (if waiting?
           (tr "ds.ai.state.waiting")
           (tr "ds.ai.state.start"))]
        [:p {:class (stl/css :lead)}
         (if waiting?
           (tr "ds.home.connect.waiting")
           (tr "ds.home.connect.start"))]]
       [:> sds/button* {:variant "secondary"
                        :size "sm"
                        :data-testid "ds-connect-row-open"
                        :on-click on-open}
        (if waiting?
          (tr "ds.home.connect.continue")
          (tr "ds.home.connect.cta"))]
       [:> sds/icon-button* {:size "sm"
                             :aria-label (tr "labels.close")
                             :data-testid "ds-connect-row-close"
                             :on-click on-close}
        [:> icons/close* {:size "s"}]]])))
