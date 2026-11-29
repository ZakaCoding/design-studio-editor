;; This Source Code Form is subject to the terms of the Mozilla Public
;; License, v. 2.0. If a copy of the MPL was not distributed with this
;; file, You can obtain one at http://mozilla.org/MPL/2.0/.
;;
;; Copyright (c) ZakaCoding

(ns app.main.ui.studio.workspace.empty-inspector
  "E3 (design sync, 29 Nov 2026, board \"E3\" and the owner's comment on
  it: \"tambah hint, what Craft can do\"): what the design panel shows
  under the page options while nothing is selected, where it used to be
  empty: the shortcuts people reach for first, and one calm Craft card
  that says what Craft can do. For a member without Craft the card leads
  to the plans instead.

  The card's rows hand a first sentence to Craft
  (`craft.state/send-prompt!`), so a row is a working example, not only a
  label."
  (:require-macros [app.main.style :as stl])
  (:require
   [app.config :as cf]
   [app.main.router :as rt]
   [app.main.store :as st]
   [app.main.ui.studio.craft.state :as craft-state]
   [app.main.ui.studio.guard :refer [guard*]]
   [app.main.ui.studio.shell-state :as ss]
   [app.main.ui.studio.workspace.glyphs :refer [glyph*]]
   [app.util.i18n :refer [tr]]
   [rumext.v2 :as mf]))

(def ^:private shortcuts
  "Label key and key cap, in the order of the toolbar."
  [["ds.inspector.shortcut.move"    "V"]
   ["ds.inspector.shortcut.board"   "B"]
   ["ds.inspector.shortcut.rect"    "R"]
   ["ds.inspector.shortcut.ellipse" "E"]
   ["ds.inspector.shortcut.text"    "T"]
   ["ds.inspector.shortcut.comment" "C"]])

(def ^:private hints
  "What Craft can do: title key, example key, and the sentence a click
  sends to Craft."
  [["ds.inspector.craft.review"  "ds.inspector.craft.review-text"  "ds.inspector.craft.review-prompt"]
   ["ds.inspector.craft.section" "ds.inspector.craft.section-text" "ds.inspector.craft.section-prompt"]
   ["ds.inspector.craft.handoff" "ds.inspector.craft.handoff-text" "ds.inspector.craft.handoff-prompt"]])

(defn- mod-key
  "The modifier as the member's keyboard names it."
  []
  (if (cf/check-platform? :macos) "\u2318" "Ctrl"))

(mf/defc content*
  {::mf/private true}
  []
  (let [shell    (ss/use-state)
        craft?   (true? (:craft shell))
        on-hint  (mf/use-fn
                  (fn [event]
                    (craft-state/send-prompt!
                     (.getAttribute (.-currentTarget event) "data-prompt"))))
        on-open  (mf/use-fn #(craft-state/open!))
        on-plans (mf/use-fn #(st/emit! (rt/nav :settings-subscription)))]
    [:div {:class (stl/css :empty)
           :data-testid "ds-empty-inspector"}
     [:section {:class (stl/css :block)
                :aria-labelledby "ds-inspector-shortcuts"}
      [:h3 {:id "ds-inspector-shortcuts" :class (stl/css :label)}
       (tr "ds.inspector.shortcuts")]
      [:dl {:class (stl/css :keys)}
       (for [[label cap] shortcuts]
         [:div {:key cap :class (stl/css :key-row)}
          [:dt (tr label)]
          [:dd [:kbd {:class (stl/css :kbd)} cap]]])
       (when ^boolean craft?
         [:div {:class (stl/css :key-row)}
          [:dt (tr "ds.inspector.shortcut.craft")]
          [:dd [:kbd {:class (stl/css :kbd)} (str (mod-key) " \u21b5")]]])]]

     (when (some? shell)
       [:section {:class (stl/css :craft)
                  :aria-labelledby "ds-inspector-craft"
                  :data-testid "ds-empty-inspector-craft"}
        [:h3 {:id "ds-inspector-craft" :class (stl/css :craft-title)}
         [:> glyph* {:id "craft" :size 14}]
         (tr "ds.inspector.craft.title")]
        (if ^boolean craft?
          [:*
           [:ul {:class (stl/css :hints)}
            (for [[title text prompt] hints]
              [:li {:key title}
               [:button {:class (stl/css :hint)
                         :type "button"
                         :data-prompt (tr prompt)
                         :data-testid "ds-empty-inspector-hint"
                         :on-click on-hint}
                [:span {:class (stl/css :hint-title)} (tr title)]
                [:span {:class (stl/css :hint-text)} (tr text)]]])]
           [:button {:class (stl/css :craft-link)
                     :type "button"
                     :on-click on-open
                     :data-testid "ds-empty-inspector-open"}
            (tr "ds.inspector.craft.open")]]
          [:*
           [:p {:class (stl/css :craft-text)} (tr "ds.inspector.craft.locked")]
           [:button {:class (stl/css :craft-link)
                     :type "button"
                     :on-click on-plans
                     :data-testid "ds-empty-inspector-plans"}
            (tr "ds.upsell.plans")]])])]))

(mf/defc empty-inspector*
  []
  [:> guard* {}
   [:> content*]])
