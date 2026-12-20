;; This Source Code Form is subject to the terms of the Mozilla Public
;; License, v. 2.0. If a copy of the MPL was not distributed with this
;; file, You can obtain one at http://mozilla.org/MPL/2.0/.
;;
;; Copyright (c) ZakaCoding

(ns app.main.ui.studio.dashboard.connect-card
  "The two-step \"Connect AI\" card of Settings > AI access (F1 · 03, 03b,
  12) and the chip of the dashboard's top bar once an AI app is connected.
  The flow itself is in `app.main.ui.studio.dashboard.connect`.

  The two steps sit side by side: step 1 turns AI on for the account (one
  click), step 2 is the address for the member's AI app, with the three
  kinds of app to choose from. The card says how many steps are done. It
  goes away by itself when the app connects: the page then shows the
  connected view (`app.main.ui.studio.ai-access`)."
  (:require-macros [app.main.style :as stl])
  (:require
   [app.config :as cf]
   [app.main.router :as rt]
   [app.main.store :as st]
   [app.main.ui.studio.dashboard.connect :as connect]
   [app.main.ui.studio.dashboard.icons :as icons]
   [app.main.ui.studio.dashboard.rules :as rules]
   [app.main.ui.studio.shell-state :as ss]
   [app.util.clipboard :as clipboard]
   [app.util.i18n :refer [tr]]
   [rumext.v2 :as mf]))

(def ^:private failure-text
  {:session   "ds.connect.error.session"
   :no-access "ds.connect.error.no-access"
   :busy      "ds.connect.error.busy"
   :failed    "ds.connect.error.failed"})

(def ^:private assistant-copy
  {:claude {:name "ds.connect.app.claude"
            :note "ds.connect.app.claude-note"
            :hint "ds.connect.hint.claude"
            :waiting "ds.connect.waiting.claude"}
   :codex  {:name "ds.connect.app.codex"
            :note "ds.connect.app.codex-note"
            :hint "ds.connect.hint.codex"
            :waiting "ds.connect.waiting.codex"}
   :other  {:name "ds.connect.app.other"
            :note "ds.connect.app.other-note"
            :hint "ds.connect.hint.other"
            :waiting "ds.connect.waiting.other"}})

;; How often, and for how long, the open card asks Studio whether the AI
;; app has connected ("halaman ini berubah sendiri").
(def ^:private poll-ms 5000)
(def ^:private poll-max 120)

(defn use-copy
  "Returns `[copied? on-copy]` for `text`; `copied?` falls back after a
  moment."
  [text]
  (let [copied* (mf/use-state false)
        timer   (mf/use-ref nil)
        on-copy (mf/use-fn
                 (mf/deps text)
                 (fn [_]
                   (-> (clipboard/to-clipboard text)
                       (.then (fn []
                                (reset! copied* true)
                                (js/clearTimeout (mf/ref-val timer))
                                (mf/set-ref-val! timer (js/setTimeout #(reset! copied* false) 2400))))
                       (.catch (constantly nil)))))]
    (mf/with-effect []
      (fn [] (js/clearTimeout (mf/ref-val timer))))
    [(deref copied*) on-copy]))

(mf/defc address*
  "The assistant address with its copy button. The address is public: it
  holds no key."
  {::mf/private true}
  [{:keys [uri is-disabled]}]
  (let [[copied? on-copy] (use-copy uri)]
    [:div {:class (stl/css :address)}
     [:> icons/link* {:size "m" :class (stl/css :address-icon)}]
     [:code {:class (stl/css :address-value)
             :title uri
             :data-testid "ds-connect-address"}
      (rules/display-uri uri)]
     [:button {:class (stl/css :copy)
               :type "button"
               :disabled is-disabled
               :on-click on-copy
               :data-testid "ds-connect-copy"}
      (if copied?
        (tr "ds.connect.copied")
        (tr "ds.connect.copy"))]
     ;; Announced once, without moving focus.
     [:span {:class (stl/css :visually-hidden) :role "status"}
      (when copied? (tr "ds.connect.copied"))]]))

(mf/defc choices*
  "Step 2: which AI app the member connects. It changes the instruction
  under the address, nothing else."
  {::mf/private true}
  [{:keys [selected is-disabled on-select]}]
  (let [on-click
        (mf/use-fn
         (mf/deps on-select)
         (fn [event]
           (on-select (keyword (.getAttribute (.-currentTarget event) "data-app")))))]
    [:div {:class (stl/css :choices)
           :role "radiogroup"
           :aria-label (tr "ds.connect.apps")}
     (for [app rules/assistants]
       (let [copy      (get assistant-copy app)
             selected? (= app selected)]
         [:button {:key (name app)
                   :class (stl/css-case :choice true
                                        :choice-selected selected?)
                   :type "button"
                   :role "radio"
                   :aria-checked selected?
                   :disabled is-disabled
                   :data-app (name app)
                   :data-testid "ds-connect-app"
                   :on-click on-click}
          [:span {:class (stl/css :choice-name)} (tr (:name copy))]
          [:span {:class (stl/css :choice-note)} (tr (:note copy))]]))]))

(mf/defc ai-chip*
  "D1 (design sync, owner 28 Nov 2026): once an AI app is connected, a
  small chip in the home's top bar says so. It opens Settings → AI access,
  where apps are managed and added. Renders nothing in every other state:
  the sidebar's \"AI access\" row and the row above the recent files say
  what is left to do."
  []
  (let [{:keys [status apps]} (ss/use-ai)
        on-click (mf/use-fn #(st/emit! (rt/nav :settings-integrations)))]
    (when (and (contains? cf/flags :mcp)
               (= status :app-connected))
      [:button {:class (stl/css :chip)
                :type "button"
                :title (tr "ds.connect.bar.manage")
                :on-click on-click
                :data-testid "ds-ai-chip"}
       [:span {:class (stl/css :chip-dot) :aria-hidden true}]
       [:span {:class (stl/css :chip-text)}
        (tr "ds.connect.chip.app" (:name (first apps)))]])))

(mf/defc connect-card*
  "Renders nothing until Studio says the account has AI access, and nothing
  once an AI app is connected."
  []
  (let [{:keys [status]} (ss/use-ai)

        ;; Step 1 finished in this visit.
        activated* (mf/use-state false)
        activated? (deref activated*)
        busy*      (mf/use-state false)
        problem*   (mf/use-state nil)
        ;; The app the member picked.
        app*       (mf/use-state :claude)

        uri        (mf/with-memo []
                     (rules/assistant-uri (.-origin js/location)))

        mode       (rules/card-mode {:enabled (contains? cf/flags :mcp)
                                     :status status
                                     :activated activated?})
        pairing?   (= mode :pairing)
        app        (deref app*)
        copy       (get assistant-copy app)
        problem    (deref problem*)

        on-activate
        (mf/use-fn
         (fn [_]
           (reset! busy* true)
           (reset! problem* nil)
           (-> (connect/activate!)
               (.then (fn [outcome]
                        (reset! busy* false)
                        (if (= :connected outcome)
                          (reset! activated* true)
                          (reset! problem* outcome)))))))

        on-turn-off
        (mf/use-fn
         (fn [_]
           (connect/confirm-turn-off! #(reset! activated* false))))

        on-select
        (mf/use-fn #(reset! app* %))]

    ;; From here on Studio's answer says it (AI may be turned off again).
    (mf/with-effect [status activated?]
      (when (and ^boolean activated? (= status :tab-ready))
        (reset! activated* false)))

    ;; While step 2 is open, ask now and then whether the app has connected.
    ;; Not while the tab is hidden, and not for ever; the page also asks when
    ;; the member comes back to this window.
    (mf/with-effect [pairing?]
      (when ^boolean pairing?
        (let [asked (volatile! 0)
              timer (volatile! nil)]
          (vreset! timer (js/setInterval
                          (fn []
                            (cond
                              (>= @asked poll-max)
                              (js/clearInterval @timer)

                              (not (.-hidden js/document))
                              (do
                                (vswap! asked inc)
                                (ss/refresh!))))
                          poll-ms))
          (fn []
            (js/clearInterval @timer)))))

    ;; `cond`, not `case`: the component macro compiled a `case` with a
    ;; default branch around hiccup into code that threw for every mode.
    (cond
      (or (= mode :hidden) (= mode :connected))
      nil

      :else
      [:section {:class (stl/css :card)
                 :aria-labelledby "ds-connect-title"
                 :data-testid "ds-connect-card"
                 :data-ds-connect (if pairing? "pairing" "card")}
       [:header {:class (stl/css :card-header)}
        [:div {:class (stl/css :card-heading)}
         [:h2 {:id "ds-connect-title" :class (stl/css :card-title)}
          (tr "ds.connect.title")]
         [:p {:class (stl/css :card-lead)} (tr "ds.connect.lead")]]
        [:span {:class (stl/css :progress)
                :data-testid "ds-connect-progress"}
         (tr "ds.connect.progress" (str (rules/steps-done mode)))]]

       [:div {:class (stl/css :steps)}
        ;; Step 1
        [:div {:class (stl/css-case :step-one true
                                    :step-one-done pairing?)
               :data-testid "ds-connect-step-1"}
         [:div {:class (stl/css :step-head)}
          [:span {:class (stl/css :mark) :aria-hidden true}
           (if pairing?
             [:> icons/check* {:size "s"}]
             "1")]
          [:h3 {:class (stl/css :step-title)}
           (tr "ds.connect.step-1.title")
           (when pairing?
             [:span {:class (stl/css :visually-hidden)}
              (str " (" (tr "ds.connect.step-done") ")")])]
          [:button {:class (stl/css :switch)
                    :type "button"
                    :role "switch"
                    :aria-checked pairing?
                    :aria-label (tr "ds.connect.step-1.switch")
                    :aria-busy (when (deref busy*) true)
                    :on-click (if pairing? on-turn-off on-activate)
                    :data-testid "ds-connect-switch"}
           [:span {:class (stl/css :switch-knob) :aria-hidden true}]]]
         [:p {:class (stl/css :step-text)}
          (if pairing?
            (tr "ds.connect.step-1.done")
            (tr "ds.connect.step-1.text"))]
         (if pairing?
           [:p {:class (stl/css :active)}
            [:> icons/check* {:size "s"}]
            (tr "ds.connect.step-1.active")]
           [:button {:class (stl/css :activate)
                     :type "button"
                     :aria-busy (when (deref busy*) true)
                     :disabled (deref busy*)
                     :on-click on-activate
                     :data-testid "ds-connect-activate"}
            (tr "ds.connect.step-1.cta")])
         (when (and (not pairing?) (some? problem))
           [:p {:class (stl/css :problem) :role "alert"}
            (tr (get failure-text problem "ds.connect.error.failed"))])]

        ;; Step 2
        [:div {:class (stl/css-case :step-two true
                                    :step-two-locked (not pairing?))
               :data-testid "ds-connect-step-2"}
         [:div {:class (stl/css :step-head)}
          [:span {:class (stl/css :mark :mark-two) :aria-hidden true} "2"]
          [:h3 {:class (stl/css :step-title)} (tr "ds.connect.step-2.title")]]
         [:div {:class (stl/css :step-two-body)}
          [:div {:class (stl/css :apps)}
           [:> choices* {:selected app
                         :is-disabled (not pairing?)
                         :on-select on-select}]
           (if pairing?
             [:p {:class (stl/css :waiting) :role "status"}
              [:span {:class (stl/css :waiting-dot) :aria-hidden true}]
              (tr (:waiting copy))]
             [:p {:class (stl/css :locked)} (tr "ds.connect.step-2.locked")])]
          [:div {:class (stl/css :link)}
           [:> address* {:uri uri :is-disabled (not pairing?)}]
           [:p {:class (stl/css :hint)}
            (tr (:hint copy))
            " "
            [:a {:class (stl/css :guide)
                 :href (get connect/guides app)
                 :target "_blank"
                 :rel "noopener"
                 :tab-index (when-not pairing? -1)}
             (tr "ds.connect.guide")]]]]]]])))
