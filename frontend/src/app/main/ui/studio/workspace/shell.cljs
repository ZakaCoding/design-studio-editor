;; This Source Code Form is subject to the terms of the Mozilla Public
;; License, v. 2.0. If a copy of the MPL was not distributed with this
;; file, You can obtain one at http://mozilla.org/MPL/2.0/.
;;
;; Copyright (c) ZakaCoding Studio

(ns app.main.ui.studio.workspace.shell
  "The Design Studio workspace shell (F3-A; boards F1 · 01 and F1 · 02).

  Mounted once by `app.main.ui.workspace/workspace*`. It does four things
  and renders no upstream component:

  1. Marks <body> while the workspace is mounted: class `ds-chrome` (the
     scope of every rule in `chrome.scss`), the light theme, and
     `data-ds-width` (wide | medium | narrow), for CSS and for Studio's own
     scripts.
  2. Applies the width rules (see `app.main.ui.studio.workspace.state`).
  3. Renders the mount points of the other F3 packages: `craft-dock` and
     `viewport-overlay` (listed in STUDIO-SEAMS.md), and in the overlay the
     floating toolbar at the bottom centre of the canvas.
  4. In canvas focus (upstream's hide-ui flag, key `\\`) renders what
     board F1 · 02 keeps of the panels: the file island (top left), the
     sharing island (top right), the key hint (bottom left) and the Craft
     pill (bottom right). The toolbar stays."
  (:require-macros
   [app.main.style :as stl])
  (:require
   [app.common.colors :as clr]
   [app.main.data.workspace :as dw]
   [app.main.refs :as refs]
   [app.main.store :as st]
   [app.main.ui.studio.canvas.health :as canvas-health]
   [app.main.ui.studio.craft.dock :refer [craft-toggle*]]
   [app.main.ui.studio.craft.state :as craft-state]
   [app.main.ui.studio.guard :refer [guard*]]
   [app.main.ui.studio.last-file :as last-file]
   [app.main.ui.studio.shell-state :as ss]
   [app.main.ui.studio.workspace.craft-dock :refer [craft-dock*]]
   [app.main.ui.studio.workspace.glyphs :refer [glyph*]]
   [app.main.ui.studio.workspace.header :as header]
   [app.main.ui.studio.workspace.quick-prompt :refer [quick-prompt*]]
   [app.main.ui.studio.workspace.ruler :as ds-ruler]
   [app.main.ui.studio.workspace.state :as state]
   [app.main.ui.studio.workspace.toolbar :refer [toolbar*]]
   [app.util.i18n :refer [tr]]
   [app.util.theme :as theme]
   [rumext.v2 :as mf]))

;; --- <body> marks

(defn- body-node
  []
  (.-body js/document))

(defn- apply-chrome!
  "The chrome is light only (owner, 15 Nov), so the Penpot theme class is
  forced to `light` while the workspace is mounted."
  []
  (let [classes (.-classList (body-node))]
    (.remove classes "default")
    (.add classes "light")
    (.add classes "ds-chrome")))

(defn- remove-chrome!
  "Gives <body> back to the theme of the profile (dashboard, settings)."
  []
  (let [body    (body-node)
        classes (.-classList body)
        theme   (theme/resolve-theme (:theme (deref refs/profile))
                                     (theme/get-system-theme))]
    (.remove classes "ds-chrome")
    (.removeAttribute body "data-ds-width")
    (.removeProperty (.-style body) "--ds-canvas-color")
    (when (= theme "dark")
      (.remove classes "light")
      (.add classes "default"))))

;; --- Canvas focus (F1 · 02)

(defn- show-panels
  []
  (st/emit! (dw/remove-layout-flag :hide-ui)))

(defn- open-craft
  "The Craft pill of canvas focus: back to the panels, with Craft open."
  []
  (craft-state/open!)
  (show-panels))

(mf/defc focus-islands*
  {::mf/private true}
  [{:keys [file layout file-id page-id]}]
  (let [shell   (ss/use-state)
        craft?  (true? (:craft shell))
        credits (get-in shell [:member :credits :left])
        label   (tr "ds.workspace.focus.show-panels")]
    [:*
     [:div {:class (stl/css :island :island-file)
            :data-testid "ds-focus-file"}
      [:> header/logo-button* {:size 26}]
      [:> header/file-title* {:file file
                              :layout layout}]
      [:div {:class (stl/css :island-divider)
             :role "separator"}]
      [:button {:class (stl/css :island-action)
                :type "button"
                :aria-label label
                :title label
                :data-testid "ds-focus-show-panels"
                :on-click show-panels}
       [:> glyph* {:id "panel"}]]]

     [:div {:class (stl/css :island :island-sharing)
            :data-testid "ds-focus-sharing"}
      [:> header/sharing* {:file-id file-id
                           :page-id page-id
                           :is-island true}]]

     ;; The key is upstream's hide-ui shortcut. A backslash is not a word,
     ;; so it stays out of the translations.
     [:p {:class (stl/css :focus-hint)
          :data-testid "ds-focus-hint"}
      (tr "ds.workspace.focus.hint" "\\")]

     (when ^boolean craft?
       [:> craft-toggle* {:class (stl/css :focus-craft)
                          :credits credits
                          :on-click open-craft}])]))

;; --- Shell

(mf/defc shell*
  [{:keys [layout file file-id page-id]}]
  (let [width-class (state/use-width-class)
        craft-open? (state/use-craft-open)

        collapsed?  (contains? layout :collapse-left-sidebar)
        hide-ui?    (contains? layout :hide-ui)
        ready?      (some? page-id)

        ;; As upstream's viewport paints it.
        page        (mf/deref refs/workspace-page)
        canvas-color (or (:background page) clr/canvas)

        team-id     (:id (mf/deref refs/team))

        ;; Whether the width rules ask for the Layers rail, what they asked
        ;; last time, and whether the rule itself collapsed Layers.
        rail?       (state/rail? width-class craft-open?)
        was-ref     (mf/use-ref false)
        auto-ref    (mf/use-ref false)

        mount-props
        (mf/with-memo [file-id page-id layout width-class]
          #js {:fileId file-id
               :pageId page-id
               :layout layout
               :widthClass width-class})]

    ;; Canvas health counts (track 1e); once per tab, see the namespace.
    (mf/with-effect []
      (canvas-health/install!))

    (mf/with-effect []
      (apply-chrome!)
      (let [dispose (theme/add-color-scheme-listener! apply-chrome!)]
        (fn []
          (dispose)
          (remove-chrome!))))

    ;; For "Back to your design" in Settings. `page-id` is there once the
    ;; file has loaded, so a file that did not open is never remembered.
    (mf/with-effect [team-id file-id page-id]
      (when (some? page-id)
        (last-file/remember! {:team-id team-id
                              :file-id file-id
                              :page-id page-id})))

    (mf/with-effect [width-class]
      (.setAttribute (body-node) "data-ds-width" (name width-class)))

    ;; The gaps around the floating panels show the colour of the page's
    ;; canvas, so the panels float over one surface.
    (mf/with-effect [canvas-color]
      (.setProperty (.-style (body-node)) "--ds-canvas-color" canvas-color)
      ;; The WebGL rulers are drawn in this colour (studio.workspace.ruler).
      (ds-ruler/canvas-color-changed!))

    ;; A panel the person reopened is theirs again.
    (mf/with-effect [collapsed?]
      (when-not ^boolean collapsed?
        (mf/set-ref-val! auto-ref false)))

    (mf/with-effect [rail? ready?]
      (when ^boolean ready?
        (let [action (state/layers-action {:was-rail? (mf/ref-val was-ref)
                                           :rail? rail?
                                           :collapsed? collapsed?
                                           :auto? (mf/ref-val auto-ref)})]
          (mf/set-ref-val! was-ref rail?)
          (case action
            :collapse
            (do
              (mf/set-ref-val! auto-ref true)
              (st/emit! (dw/toggle-layout-flag :collapse-left-sidebar :force? true)))

            :expand
            (do
              (mf/set-ref-val! auto-ref false)
              (st/emit! (dw/remove-layout-flag :collapse-left-sidebar)))

            nil))))

    [:*
     ;; Mount point `viewport-overlay`: covers the canvas area, ignores
     ;; pointer events itself.
     [:div {:id "ds-viewport-overlay"
            :class (stl/css :viewport-overlay)
            :data-ds-mount "viewport-overlay"}
      (when (and ^boolean ready? ^boolean hide-ui?)
        [:> guard* {}
         [:> focus-islands* {:file file
                             :layout layout
                             :file-id file-id
                             :page-id page-id}]])
      (when ^boolean ready?
        [:> guard* {}
         [:> toolbar* {:file-id file-id
                       :page-id page-id}]])
      (when ^boolean ready?
        [:> quick-prompt* mount-props])]

     ;; Mount point `craft-dock`: a grid column between the canvas and the
     ;; right sidebar. No width while the dock renders nothing.
     (when (and ^boolean ready? (not ^boolean hide-ui?))
       [:aside {:id "ds-craft-dock"
                :class (stl/css :craft-dock)
                :data-ds-mount "craft-dock"}
        [:> craft-dock* mount-props]])]))
