;; This Source Code Form is subject to the terms of the Mozilla Public
;; License, v. 2.0. If a copy of the MPL was not distributed with this
;; file, You can obtain one at http://mozilla.org/MPL/2.0/.
;;
;; Copyright (c) ZakaCoding Studio

(ns app.main.ui.studio.workspace.header
  "Headers of the two workspace panels as on board F1 · 01, and their
  parts, which the canvas focus islands of F1 · 02 reuse.

  Left: logo (back to the dashboard), project, file name with the main
  menu behind a chevron, and the button that collapses the panel.
  Right: who is here, the AI status pill and the black \"Share\" button.

  `app.main.ui.workspace.sidebar` mounts `left-header*` and
  `right-header*` in place of upstream's headers, which stay in their files
  and unused. What upstream's right header also had moved to the floating
  toolbar (zoom, comments, viewer); the file history is in the main menu.
  Every control emits the events the upstream control emits."
  (:require-macros
   [app.main.style :as stl])
  (:require
   [app.common.data :as d]
   [app.config :as cf]
   [app.main.data.common :as dcm]
   [app.main.data.event :as ev]
   [app.main.data.modal :as modal]
   [app.main.data.team :as dtm]
   [app.main.data.workspace :as dw]
   [app.main.data.workspace.colors :as dc]
   [app.main.data.workspace.mcp :as mcp]
   [app.main.refs :as refs]
   [app.main.router :as rt]
   [app.main.store :as st]
   [app.main.ui.components.dropdown-menu :refer [dropdown-menu* dropdown-menu-item*]]
   [app.main.ui.ds.foundations.assets.icon :as i]
   [app.main.ui.exports.assets :refer [progress-widget]]
   [app.main.ui.studio.ai-state :as ai]
   [app.main.ui.studio.ds :as sds]
   [app.main.ui.studio.guard :refer [guard*]]
   [app.main.ui.studio.shell-state :as ss]
   [app.main.ui.studio.workspace.glyphs :refer [glyph*]]
   [app.main.ui.workspace.main-menu :as main-menu]
   [app.main.ui.workspace.presence :refer [active-sessions*]]
   [app.util.dom :as dom]
   [app.util.i18n :refer [tr]]
   [app.util.keyboard :as kbd]
   [cuerdas.core :as str]
   [rumext.v2 :as mf]))

;; --- Parts

(defn- go-back
  "Same events as the logo of upstream's left header."
  []
  (st/emit! (dc/stop-picker)
            (modal/hide)
            :interrupt
            (dw/set-options-mode :design)
            (dcm/go-to-dashboard-recent)))

(mf/defc logo-button*
  "The logo, as the way back to the dashboard. Props: `size` in px."
  [{:keys [size]}]
  [:button {:class (stl/css :logo)
            :type "button"
            :aria-label (tr "ds.workspace.rail.back")
            :title (tr "ds.workspace.rail.back")
            :data-testid "ds-header-back"
            :on-click go-back}
   [:> sds/logo-mark* {:size size}]])

(defn- status-title
  [status]
  (cond
    (= status :saved)    (tr "workspace.header.saved")
    (= status :retrying) (tr "workspace.header.retrying")
    (= status :error)    (tr "workspace.header.save-error")
    :else                (tr "workspace.header.saving")))

(mf/defc file-title*
  "File name (double click renames it, as upstream), the save state as a
  dot, and upstream's main menu behind the chevron. Props: `file`,
  `layout`."
  [{:keys [file layout]}]
  (let [file-id   (:id file)
        file-name (:name file)

        ;; Nothing queued to save means the file is up to date.
        status    (or (:status (mf/deref refs/persistence)) :saved)

        editing*  (mf/use-state false)
        editing?  (deref editing*)
        input-ref (mf/use-ref nil)

        on-blur
        (mf/use-fn
         (mf/deps file-id)
         (fn [_]
           (let [value (str/trim (-> input-ref mf/ref-val dom/get-value))]
             (when (not= value "")
               (st/emit! (dw/rename-file file-id value)))
             (reset! editing* false))))

        on-key-down
        (mf/use-fn
         (mf/deps on-blur)
         (fn [event]
           (when (kbd/enter? event)
             (on-blur event))))

        on-double-click
        (mf/use-fn
         (fn [event]
           (dom/prevent-default event)
           (reset! editing* true)))]

    (mf/with-effect [editing?]
      (when ^boolean editing?
        (dom/select-text! (mf/ref-val input-ref))))

    [:div {:class (stl/css :file)}
     (if ^boolean editing?
       [:input {:class (stl/css :file-input)
                :type "text"
                :ref input-ref
                :auto-focus true
                :default-value (or file-name "")
                :on-blur on-blur
                :on-key-down on-key-down}]
       [:div {:class (stl/css :file-name)
              :title file-name
              :data-testid "ds-file-name"
              :on-double-click on-double-click}
        [:span {:class (stl/css-case :status true
                                     :status-saved (= status :saved)
                                     :status-error (= status :error))
                :title (status-title status)}]
        [:span {:class (stl/css :file-label)}
         file-name]])
     ;; Upstream's main menu, unchanged. The stylesheet draws its button
     ;; as the chevron of the boards.
     [:div {:class (stl/css :file-menu)}
      [:> main-menu/menu* {:layout layout
                           :file file}]]]))

(def ^:private joining-ms
  "How long a file may take to reach the MCP server before the pill says
  that the AI is not here."
  15000)

(defn- app-facts
  "\"Can edit · last used 2 hours ago\": what is known of it."
  [app]
  (let [used (ai/ago (:lastUsedAt app))]
    (str/join " · "
              (cond-> []
                (some? (:access app))
                (conj (if (ai/can-edit? app)
                        (tr "ds.ai.apps.edit")
                        (tr "ds.ai.apps.view")))

                (some? used)
                (conj (tr "ds.ai.apps.meta-used" used))))))

(mf/defc mcp-pill*
  "How far the member's AI is (`ai-state/status`), in words and as a dot:
  grey \"Connect your AI\", amber \"1 of 2\", green with the app's name.
  Green also needs the AI to reach this tab: it works in one tab at a time,
  so the pill says \"not here\" in the others and its menu brings the
  connection over (upstream's \"connect here\"). `data-connected` is the
  connection of this tab, `data-ai-state` the member's. `is-island`: the
  menu hangs from the right edge, which is the window's in canvas focus."
  {::mf/private true}
  [{:keys [is-island]}]
  (let [state      (mf/deref refs/mcp)
        connected? (= "connected" (get state :connection-status))
        ready?     (and (contains? cf/flags :mcp)
                        (true? (get state :enabled))
                        (true? (get state :token-valid)))

        summary    (ss/use-ai)
        status     (:status summary)
        apps       (:apps summary)
        app?       (= status :app-connected)
        app-name   (:name (first apps))

        ;; A tab that is still opening after a while is not going to open.
        late*      (mf/use-state false)
        tab-now    (ai/tab-status state)
        joining?   (= tab-now :joining)
        tab        (if (and ^boolean joining? (deref late*)) :away tab-now)
        pill       (ai/pill status tab)

        open*      (mf/use-state false)
        open?      (deref open*)

        label      (cond
                     (= pill :unknown) (tr "workspace.toolbar.mcp")
                     (= pill :idle)    (tr "ds.ai.state.start")
                     (= pill :waiting) (tr "ds.workspace.mcp.waiting")
                     :else             app-name)

        ;; The longer version: the tooltip, and what a screen reader adds.
        detail     (cond
                     (= pill :waiting) (tr "ds.ai.state.waiting")
                     (= pill :on)      (tr "ds.workspace.mcp.tab-on")
                     (= pill :joining) (tr "ds.workspace.mcp.tab-joining")
                     (= pill :away)    (tr "ds.workspace.mcp.tab-away"))

        ;; The menu's line about this tab, also while no app is connected.
        tab-line   (cond
                     app?                          detail
                     (= tab :here)                 (tr "ds.workspace.mcp.tab-ready")
                     (and ready? (= tab :joining)) (tr "ds.workspace.mcp.tab-joining")
                     ready?                        (tr "ds.workspace.mcp.tab-off"))

        on-toggle
        (mf/use-fn
         (mf/deps open?)
         (fn [event]
           (dom/stop-propagation event)
           ;; The menu shows when the app was last used: ask for it now.
           (when-not ^boolean open?
             (ss/refresh!))
           (reset! open* (not open?))))

        on-close
        (mf/use-fn #(reset! open* false))

        on-connect
        (mf/use-fn
         #(st/emit! (mcp/connect-mcp)
                    (ev/event {::ev/name "connect-mcp-plugin"
                               ::ev/origin "workspace:toolbar"})))

        on-settings
        (mf/use-fn #(st/emit! (rt/nav :settings-integrations)))]

    (mf/with-effect [joining?]
      (when ^boolean joining?
        (let [timer (js/setTimeout #(reset! late* true) joining-ms)]
          (fn []
            (js/clearTimeout timer)
            (reset! late* false)))))

    ;; Back from the AI app to this window: has it connected? Once one has,
    ;; nothing is asked until the menu opens.
    (ss/use-refresh-on-focus (and (contains? cf/flags :mcp)
                                  (ai/app-awaited? summary)))

    [:div {:class (stl/css :mcp)}
     [:button {:class (stl/css :mcp-pill)
               :type "button"
               :aria-haspopup "menu"
               :aria-expanded open?
               :title (or detail label)
               :data-tool "mcp"
               :data-testid "ds-mcp-pill"
               :data-connected (if connected? "true" "false")
               :data-ai-state (if (some? status) (name status) "unknown")
               :on-click on-toggle}
      [:span {:class (stl/css-case :mcp-dot true
                                   :mcp-dot-waiting (= pill :waiting)
                                   :mcp-dot-on (= pill :on))
              :aria-hidden true}]
      [:span {:class (stl/css :mcp-label)} label]
      (when (= pill :away)
        [:span {:class (stl/css :mcp-away)}
         (str "· " (tr "ds.workspace.mcp.not-here"))])
      (when (some? detail)
        [:span {:class (stl/css :visually-hidden)} (str " (" detail ")")])]

     [:> dropdown-menu* {:show open?
                         :on-close on-close
                         :class (stl/css-case :mcp-menu true
                                              :mcp-menu-end is-island)}
      (when ^boolean app?
        (for [[idx app] (d/enumerate (take 3 apps))]
          (let [facts (app-facts app)]
            [:li {:key idx
                  :class (stl/css :mcp-app)
                  :role "presentation"
                  :data-testid "ds-mcp-app"}
             [:span {:class (stl/css :mcp-app-name)} (:name app)]
             (when-not (str/empty? facts)
               [:span {:class (stl/css :mcp-app-facts)} facts])])))

      (when (some? tab-line)
        [:li {:class (stl/css :mcp-info)
              :role "presentation"
              :data-testid "ds-mcp-tab"}
         tab-line])

      (when (and ready? (not connected?))
        [:> dropdown-menu-item* {:class (stl/css :mcp-item)
                                 :data-testid "ds-mcp-connect-here"
                                 :on-click on-connect}
         (tr "workspace.toolbar.mcp-connect-here")])

      [:> dropdown-menu-item* {:class (stl/css :mcp-item)
                               :data-testid (if (or app? (nil? status))
                                              "ds-mcp-manage"
                                              "ds-mcp-setup")
                               :on-click on-settings}
       (cond
         (= status :not-started) (tr "ds.ai.state.start")
         (= status :tab-ready)   (tr "ds.ai.state.waiting")
         :else                   (tr "ds.ai-access.manage"))]]]))

(mf/defc share-button*
  "The black \"Share\" button. A team that can invite gets upstream's
  invite dialog; a personal team has nobody to invite, so the button opens
  the viewer, where upstream makes the share link. Props: `file-id`,
  `page-id`."
  [{:keys [file-id page-id]}]
  (let [team        (mf/deref refs/team)
        team-id     (:id team)
        permissions (get team :permissions)
        invite?     (and (not (:is-default team))
                         (or (:is-admin permissions)
                             (:is-owner permissions)))

        on-click
        (mf/use-fn
         (mf/deps team-id invite? file-id page-id)
         (fn []
           (if ^boolean invite?
             (st/emit! (dtm/check-and-invite-members {:team-id team-id
                                                      :origin :workspace}))
             (st/emit! (dcm/go-to-viewer {:page-id page-id
                                          :file-id file-id
                                          :section "interactions"})))))]
    [:button {:class (stl/css :share)
              :type "button"
              :data-testid "ds-share"
              :on-click on-click}
     (tr "ds.workspace.share")]))

(mf/defc sharing*
  "Who is here, the MCP pill and \"Share\": the content of the right header
  and of the top right island in canvas focus (`is-island`). Props:
  `file-id`, `page-id`."
  [{:keys [file-id page-id is-island]}]
  [:*
   [:div {:class (stl/css :users)}
    [:> active-sessions*]]
   [:& progress-widget]
   [:> mcp-pill* {:is-island is-island}]
   [:div {:class (stl/css :spacer)}]
   [:> share-button* {:file-id file-id
                      :page-id page-id}]])

;; --- Panel headers

(defn- collapse-left-sidebar
  []
  (st/emit! (dw/toggle-layout-flag :collapse-left-sidebar)))

(mf/defc left-header-content*
  {::mf/private true}
  [{:keys [file layout project class]}]
  (let [project-id (:id project)

        nav-to-project
        (mf/use-fn
         (mf/deps project-id)
         #(st/emit! :interrupt
                    (dcm/go-to-dashboard-files ::rt/new-window true :project-id project-id)))]

    [:header {:class [class (stl/css :left-header)]
              :data-testid "ds-left-header"}
     [:> logo-button* {:size 28}]
     [:div {:class (stl/css :titles)}
      [:button {:class (stl/css :project)
                :type "button"
                :on-click nav-to-project}
       (:name project)]
      [:> file-title* {:file file
                       :layout layout}]]
     (when (true? (:is-shared file))
       [:span {:class (stl/css :shared)
               :title (tr "workspace.assets.shared-library")}
        [:> sds/icon* {:icon-id i/library :size "m"}]])
     [:button {:class (stl/css :icon-action)
               :type "button"
               :aria-label (tr "workspace.sidebar.collapse")
               :title (tr "workspace.sidebar.collapse")
               :data-testid "ds-collapse-left"
               :on-click collapse-left-sidebar}
      [:> glyph* {:id "panel" :size 18}]]]))

(mf/defc left-header*
  "Props: those of upstream's `left-header*` (`file`, `layout`, `project`,
  `class`)."
  [{:keys [file layout project class]}]
  [:> guard* {}
   [:> left-header-content* {:file file
                             :layout layout
                             :project project
                             :class class}]])

(mf/defc right-header*
  "Props: those of upstream's `right-header*` (`file-id`, `page-id`,
  `layout`)."
  [{:keys [file-id page-id]}]
  [:> guard* {}
   [:div {:class (stl/css :right-header)
          :data-testid "ds-right-header"}
    [:> sharing* {:file-id file-id
                  :page-id page-id}]]])
