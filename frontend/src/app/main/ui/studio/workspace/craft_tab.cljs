;; This Source Code Form is subject to the terms of the Mozilla Public
;; License, v. 2.0. If a copy of the MPL was not distributed with this
;; file, You can obtain one at http://mozilla.org/MPL/2.0/.
;;
;; Copyright (c) ZakaCoding

(ns app.main.ui.studio.workspace.craft-tab
  "E1 (design sync, 29 Nov 2026): Craft as the fourth tab of the design
  panel (Design, Prototype, Inspect, Craft). Choosing it opens the Craft
  dock, which then stands in the panel's column with the same tab row
  (`craft-dock`). The tab is only there for members with Craft."
  (:require
   [app.main.ui.studio.craft :as craft]
   [app.main.ui.studio.craft.state :as craft-state]
   [app.util.i18n :refer [tr]]
   [rumext.v2 :as mf]))

(def tab-id "craft")

(defn use-tabs
  "Hook: `tabs` of the design panel, with the Craft tab at the end when
  Studio says the member has Craft. `shown?` says whether the panel shows
  its tab row at all (a viewer's panel has none); while it does, the tab
  is the one way to Craft and the dock hides its pill (E7)."
  [tabs shown?]
  (let [access? (craft/use-access)
        tab?    (and (true? access?) (true? shown?))]
    (mf/with-effect [tab?]
      (reset! craft-state/tab? tab?)
      #(reset! craft-state/tab? false))
    (if access?
      (conj (vec tabs) {:label (tr "ds.craft.tab") :id tab-id})
      tabs)))

(defn open?
  "True (and Craft opens) when `mode` is the Craft tab: then the design
  panel keeps the mode it has."
  [mode]
  (if (= tab-id (name mode))
    (do (craft-state/open!) true)
    false))
