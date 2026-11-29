;; This Source Code Form is subject to the terms of the Mozilla Public
;; License, v. 2.0. If a copy of the MPL was not distributed with this
;; file, You can obtain one at http://mozilla.org/MPL/2.0/.
;;
;; Copyright (c) ZakaCoding

(ns app.main.ui.studio.workspace.craft-dock
  "What the workspace shell mounts in its `craft-dock` mount point: the
  Craft dock of `app.main.ui.studio.craft`, laid out as a column.

  E1 (design sync, 29 Nov 2026, board \"E1\"): the open dock stands in
  the design panel's column (`chrome.scss` hides that panel meanwhile), so
  the canvas and Layers keep their room. The dock therefore carries the
  panel's header (people, MCP, Share) and its tab row, with Craft as the
  current tab; Design, Prototype and Inspect close Craft and open that
  tab. `craft-tab` adds the matching \"Craft\" tab to the design panel.

  Props: `file-id`, `page-id` (`layout` and `width-class` are unused)."
  (:require-macros [app.main.style :as stl])
  (:require
   [app.main.data.workspace :as dw]
   [app.main.data.workspace.common :as dwc]
   [app.main.store :as st]
   [app.main.ui.studio.craft :as craft]
   [app.main.ui.studio.craft.state :as craft-state]
   [app.main.ui.studio.guard :refer [guard*]]
   [app.main.ui.studio.shell-state :as ss]
   [app.main.ui.studio.workspace.glyphs :refer [glyph*]]
   [app.main.ui.studio.workspace.header :as header]
   [app.util.i18n :refer [tr]]
   [rumext.v2 :as mf]))

(def ^:private panel-tabs
  [[:design    "workspace.options.design"]
   [:prototype "workspace.options.prototype"]
   [:inspect   "workspace.options.inspect"]])

(defn- go-panel!
  "Close Craft and show `mode` of the design panel, as its own tab does."
  [mode]
  (st/emit! (dw/set-options-mode mode)
            :interrupt
            (dwc/set-workspace-read-only (= mode :inspect)))
  (craft-state/close!))

(mf/defc dock-head*
  {::mf/private true}
  [{:keys [file-id page-id]}]
  (let [credits (get-in (ss/use-state) [:member :credits :left])
        on-tab  (mf/use-fn
                 (fn [event]
                   (go-panel! (keyword (.getAttribute (.-currentTarget event) "data-mode")))))]
    [:header {:class (stl/css :head)
              :data-testid "ds-craft-head"}
     [:div {:class (stl/css :head-row)}
      [:> header/sharing* {:file-id file-id
                           :page-id page-id}]]
     [:div {:class (stl/css :tab-row)}
      ;; E7: the credits the pill used to say, in the room the wider
      ;; column leaves beside the tab row.
      (when (number? credits)
        [:span {:class (stl/css :credits)
                :data-testid "ds-craft-head-credits"}
         (tr "ds.craft.credits" credits)])
      [:div {:class (stl/css :tabs)
             :role "tablist"
             :aria-label (tr "ds.craft.tabs.label")}
       (for [[mode label] panel-tabs]
         [:button {:key (name mode)
                   :class (stl/css :tab)
                   :type "button"
                   :role "tab"
                   :aria-selected false
                   :data-mode (name mode)
                   :data-testid (str "ds-craft-tab-" (name mode))
                   :on-click on-tab}
          (tr label)])
       [:span {:class (stl/css :tab :tab-current)
               :role "tab"
               :aria-selected true
               :data-testid "ds-craft-tab-craft"}
        [:> glyph* {:id "craft" :size 14}]
        (tr "ds.craft.tab")]]]]))

(mf/defc craft-dock*
  [{:keys [file-id page-id]}]
  (when (craft/use-access)
    [:> craft/craft-dock*
     {:placement "column"
      :head (mf/html
             [:> guard* {}
              [:> dock-head* {:file-id file-id
                              :page-id page-id}]])}]))
