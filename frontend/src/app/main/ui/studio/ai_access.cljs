;; Design Studio (F1 · 10 "Akses AI"): the content of Settings > AI access.
;; No AI app yet: the two-step Connect flow (F4-A), on step 1 or on step 2.
;; Connected: the switch card, the connected apps, a first sentence for the
;; assistant, the Craft credits and the privacy note of the board.
;; Unavailable: a link to Studio. State comes from
;; `GET /studio/api/editor-shell/state` (shell-state, ai-state); only
;; booleans, the app names and dates, and the `member` summary are read. No
;; token, key or link is ever shown or fetched here.

(ns app.main.ui.studio.ai-access
  (:require-macros [app.main.style :as stl])
  (:require
   [app.common.data :as d]
   [app.common.data.macros :as dm]
   [app.main.refs :as refs]
   [app.main.router :as rt]
   [app.main.store :as st]
   [app.main.ui.ds.foundations.assets.icon :as i]
   [app.main.ui.studio.ai-state :as ai]
   [app.main.ui.studio.dashboard.connect :as connect]
   [app.main.ui.studio.dashboard.connect-card :as cc]
   [app.main.ui.studio.dashboard.rules :as rules]
   [app.main.ui.studio.ds :as sds]
   [app.main.ui.studio.last-file :as last-file]
   [app.main.ui.studio.settings-shell.account :as acc]
   [app.main.ui.studio.settings-shell.page :refer [card* row*]]
   [app.main.ui.studio.shell-state :as ss]
   [app.util.clipboard :as clipboard]
   [app.util.i18n :refer [tr]]
   [rumext.v2 :as mf]))

(def manage-uri
  "Studio: pause or change an existing connection, see why AI access is
  unavailable. Starting a connection does not go there."
  "/studio/")

(def ^:private assistants-uri
  "The list of connected assistants in Studio, with the access of each."
  "/studio/#agents")

(defn page-view
  "What the page shows for the shell `state` and the profile's MCP switch:

  - `:loading`     Studio did not answer yet
  - `:unavailable` it could not answer, or this account has no AI access
  - `:steps`       no AI app yet: the two-step flow
  - `:paused`      AI was turned off; the apps are listed again when it is on
  - `:connected`   an AI app is connected"
  [state mcp-enabled]
  (cond
    (nil? state)
    :loading

    (not (true? (:aiAccess state)))
    :unavailable

    (= :app-connected (ai/status state mcp-enabled))
    :connected

    (and (false? mcp-enabled)
         (= :app-connected (ai/status state true)))
    :paused

    :else
    :steps))

;; --- Pure helpers

(defn app-initial
  "The letter in an app's avatar."
  [name]
  (let [name (some-> name str .trim)]
    (if (seq name) (.toUpperCase (subs name 0 1)) "?")))

(defn app-tone
  "Avatar colour class by app name: the two assistants the board names get
  their own, anything else the Craft indigo."
  [name]
  (let [name (some-> name str .toLowerCase)]
    (cond
      (= name "claude") "claude"
      (= name "codex")  "codex"
      :else             "other")))

(defn credits-ratio
  "0..1 for the bar, or nil without numbers."
  [{:keys [left total]}]
  (when (and (number? left) (number? total) (pos? total))
    (-> (/ left total) (max 0) (min 1))))

(defn- plan-name
  [plan]
  (cond
    (= plan "monthly")  "Monthly"
    (= plan "lifetime") "Lifetime"
    :else nil))

;; --- Parts

(mf/defc sparkle-icon*
  {::mf/private true}
  [{:keys [class]}]
  [:> sds/icon* {:class class :size "l" :view-box "0 0 24 24"}
   [:path {:d "M12 3l1.9 5.1L19 10l-5.1 1.9L12 17l-1.9-5.1L5 10l5.1-1.9z"}]
   [:path {:d "M19 16v4M17 18h4"}]])

(mf/defc lock-icon*
  {::mf/private true}
  [{:keys [class]}]
  [:> sds/icon* {:class class :size "m" :view-box "0 0 24 24"}
   [:rect {:x 5 :y 11 :width 14 :height 9 :rx 2}]
   [:path {:d "M8 11V8a4 4 0 0 1 8 0v3"}]])

(mf/defc switch-card*
  "P3D: one 64 px card, the title and one line of state left, the switch
  right; what turning it off does is the switch's tooltip (and the
  confirm dialog says it again)."
  {::mf/private true}
  [{:keys [on? busy? problem on-toggle]}]
  [:section {:class (stl/css-case :switch-card true :switch-card-off (not on?))
             :data-testid "ds-ai-access"
             :data-status (if on? "connected" "paused")}
   [:div {:class (stl/css :switch-text)}
    [:h2 {:class (stl/css :switch-title)} (tr "ds.ai.switch.title")]
    [:p {:class (stl/css :switch-state)}
     (if on? (tr "ds.ai.switch.on") (tr "ds.ai.switch.off"))]
    (when (some? problem)
      [:p {:class (stl/css :problem) :role "alert"}
       (tr "ds.connect.error.failed")])]
   [:button {:class (stl/css-case :switch true :switch-on on?)
             :type "button"
             :role "switch"
             :aria-checked (if on? "true" "false")
             :aria-label (tr "ds.ai.switch.title")
             :title (if on? (tr "ds.ai.switch.on-note") (tr "ds.ai.switch.off-note"))
             :disabled busy?
             :data-testid "ds-ai-switch"
             :on-click on-toggle}
    [:span {:class (stl/css :switch-knob)}]]])

(mf/defc app-row*
  {::mf/private true}
  [{:keys [app on-revoke]}]
  (let [label (:name app)
        since (ai/short-date (:connectedAt app))
        used  (ai/ago (:lastUsedAt app))
        info  (cond
                (and since used) (tr "ds.ai.apps.meta" since used)
                since            (tr "ds.ai.apps.meta-since" since)
                used             (tr "ds.ai.apps.meta-used" used))]
    [:li {:class (stl/css :app) :data-testid "ds-ai-app"}
     [:span {:class (stl/css-case :avatar true
                                  :avatar-claude (= "claude" (app-tone (:name app)))
                                  :avatar-codex (= "codex" (app-tone (:name app))))
             :aria-hidden "true"}
      (app-initial label)]
     [:div {:class (stl/css :app-text)}
      [:p {:class (stl/css :app-name)} label]
      (when (some? info)
        [:p {:class (stl/css :app-meta)} info])]
     (when (some? (:access app))
       [:span {:class (stl/css :access)}
        (if (ai/can-edit? app) (tr "ds.ai.apps.edit") (tr "ds.ai.apps.view"))])
     ;; Chat apps usually ask for view only; Studio is where the member
     ;; changes that (zakacoding-cloud #133).
     (when (= "read" (:access app))
       [:a {:class (stl/css :allow-edit)
            :href assistants-uri
            :data-testid "ds-ai-allow-edit"}
        (tr "ds.ai.apps.allow-edit")])
     [:button {:class (stl/css :revoke)
               :type "button"
               :data-testid "ds-ai-revoke"
               :on-click on-revoke}
      (tr "ds.ai.apps.revoke")]]))

(mf/defc add-app*
  {::mf/private true}
  []
  (let [open*   (mf/use-state false)
        copied* (mf/use-state false)
        uri     (mf/with-memo [] (rules/assistant-uri (.-origin js/location)))
        on-open (mf/use-fn #(swap! open* not))
        on-copy (mf/use-fn
                 (mf/deps uri)
                 (fn [_]
                   (-> (clipboard/to-clipboard uri)
                       (.then (fn []
                                (reset! copied* true)
                                (js/setTimeout #(reset! copied* false) 2400)))
                       (.catch (constantly nil)))))]
    [:div {:class (stl/css :add)}
     [:button {:class (stl/css :add-button)
               :type "button"
               :aria-expanded (if @open* "true" "false")
               :data-testid "ds-ai-add"
               :on-click on-open}
      [:> sds/icon* {:size "m" :view-box "0 0 24 24"}
       [:path {:d "M12 5v14M5 12h14"}]]
      (tr "ds.ai.apps.add")]
     (when @open*
       [:div {:class (stl/css :add-panel)}
        [:p {:class (stl/css :add-text)} (tr "ds.ai.apps.add-text")]
        [:div {:class (stl/css :address)}
         [:code {:class (stl/css :address-value)} uri]
         [:> sds/button* {:variant "secondary"
                          :size "sm"
                          :icon-id i/clipboard
                          :on-click on-copy}
          (if @copied* (tr "ds.connect.copied") (tr "ds.connect.copy"))]]])]))

(mf/defc first-sentence*
  "What to say to the assistant first, and the way back to the design it
  will look at: the AI works in the tab that has the file open."
  {::mf/private true}
  []
  (let [sentence (tr "ds.ai.first.sentence")
        back     (last-file/use-back)
        [copied? on-copy] (cc/use-copy sentence)]
    [:> card* {:title (tr "ds.ai.first.title")
               :subtitle (tr "ds.ai.first.hint")
               :test-id "ds-ai-first"
               :foot (mf/html
                      [:> sds/button* {:size "sm"
                                       :data-testid "ds-ai-back"
                                       :on-click (:on-click back)}
                       (:label back)])}
     [:div {:class (stl/css :first)}
      [:p {:class (stl/css :first-sentence)} sentence]
      [:> sds/button* {:variant "secondary"
                       :size "sm"
                       :icon-id i/clipboard
                       :data-testid "ds-ai-first-copy"
                       :on-click on-copy}
       (if copied? (tr "ds.connect.copied") (tr "ds.connect.copy"))]
      [:span {:class (stl/css :visually-hidden) :role "status"}
       (when copied? (tr "ds.connect.copied"))]]]))

(mf/defc craft-card*
  "P3D: Craft in one row (the Account panel already shows the meter)."
  {::mf/private true}
  [{:keys [member]}]
  (let [credits (:credits member)
        ratio   (credits-ratio credits)
        plan    (plan-name (:plan member))
        renews  (ai/short-date (:renewsAt member))
        on-plans (mf/use-fn #(st/emit! (rt/nav :settings-subscription)))]
    [:> card* {:class (stl/css :craft) :test-id "ds-ai-craft"}
     [:> row* {:label (tr "ds.ai.craft.title")
               :class (stl/css :craft-row)
               :action (mf/html
                        [:button {:class (stl/css :craft-link) :type "button" :on-click on-plans}
                         (if (and (some? ratio) (some? plan))
                           (tr "ds.ai.craft.link")
                           (tr "ds.ai.craft.see"))
                         " →"])}
      [:> sparkle-icon* {:class (stl/css :craft-icon)}]
      (if (and (some? ratio) (some? plan))
        [:p {:class (stl/css :craft-text)}
         [:strong (tr "ds.ai.craft.left" (acc/format-number (:left credits)) (acc/format-number (:total credits)))]
         [:span " · "
          (if (some? renews)
            (tr "ds.ai.craft.plan-renews" plan renews)
            (tr "ds.ai.craft.plan" plan))]]
        [:p {:class (stl/css :craft-text)}
         [:strong (tr "ds.ai.craft.free")]
         [:span " · " (tr "ds.ai.craft.free-text")]])]]))

(mf/defc privacy-note*
  "P3D: one line."
  {::mf/private true}
  []
  [:aside {:class (stl/css :privacy)}
   [:> lock-icon* {:class (stl/css :privacy-icon)}]
   [:p {:class (stl/css :privacy-text)}
    (tr "ds.ai.privacy") " "
    [:a {:class (stl/css :privacy-link) :href manage-uri}
     (tr "ds.ai.privacy.history") " →"]]])

(mf/defc connected-view*
  "`is-on` is false while AI is turned off: only its switch shows then."
  {::mf/private true}
  [{:keys [state apps is-on]}]
  (let [busy*    (mf/use-state false)
        problem* (mf/use-state nil)

        on-revoke
        (mf/use-fn #(connect/confirm-turn-off! nil))

        on-toggle
        (mf/use-fn
         (mf/deps is-on)
         (fn [_]
           (if ^boolean is-on
             (connect/confirm-turn-off! nil)
             (do
               (reset! busy* true)
               (reset! problem* nil)
               (-> (connect/activate!)
                   (.then (fn [outcome]
                            (reset! busy* false)
                            (when-not (= :connected outcome)
                              (reset! problem* outcome)))))))))]
    [:div {:class (stl/css :connected)}
     [:> switch-card* {:on? is-on
                       :busy? (deref busy*)
                       :problem (deref problem*)
                       :on-toggle on-toggle}]
     (when ^boolean is-on
       ;; P3D: the apps are 48 px rows of one card, "Connect another app"
       ;; in its foot.
       [:> card* {:title (tr "ds.ai.apps.title")
                  :class (stl/css :apps)
                  :foot (mf/html [:> add-app* {}])}
        [:ul {:class (stl/css :app-list)}
         (for [[idx app] (d/enumerate apps)]
           [:> app-row* {:key idx :app app :on-revoke on-revoke}])]])
     (when ^boolean is-on
       [:> first-sentence* {}])
     (when (true? (:craft state))
       [:> craft-card* {:member (:member state)}])
     [:> privacy-note* {}]]))

(mf/defc ai-access-card*
  []
  (let [state    (ss/use-state)
        profile  (mf/deref refs/profile)
        view     (page-view state (dm/get-in profile [:props :mcp-enabled]))
        apps     (ai/apps state)
        app-name (:name (first apps))
        was-ref  (mf/use-ref nil)
        news*    (mf/use-state nil)]

    ;; Asked fresh when the page opens, and again when the member comes back
    ;; from the AI app: an app may have been added or removed there.
    (mf/with-effect []
      (ss/refresh!))

    (ss/use-refresh-on-focus true)

    ;; The steps turn into the connected view by themselves; a screen reader
    ;; hears it too.
    (mf/with-effect [view app-name]
      (when (and (= view :connected)
                 (= :steps (mf/ref-val was-ref)))
        (reset! news* app-name))
      (mf/set-ref-val! was-ref view))

    [:*
     [:span {:class (stl/css :visually-hidden) :role "status"}
      (when (and (= view :connected) (some? (deref news*)))
        (tr "ds.ai.connected-news" (deref news*)))]

     (cond
       (= view :loading)
       nil

       (= view :steps)
       [:div {:class (stl/css :connect)
              :data-testid "ds-ai-access"
              :data-status "not-connected"}
        [:> cc/connect-card* {}]]

       (or (= view :connected) (= view :paused))
       [:> connected-view* {:state state
                            :apps apps
                            :is-on (= view :connected)}]

       :else
       [:> sds/card* {:class (stl/css :card)
                      :padding "md"
                      :data-testid "ds-ai-access"
                      :data-status "unavailable"}
        [:div {:class (stl/css :head)}
         [:h3 {:class (stl/css :title)} (tr "ds.ai-access.title")]
         [:> sds/badge* {:tone "neutral"}
          (tr "ds.ai-access.unavailable")]]
        [:p {:class (stl/css :text)} (tr "ds.ai-access.unavailable-text")]
        [:div
         [:> sds/button* {:variant "secondary"
                          :to manage-uri
                          :data-testid "ds-ai-access-manage"}
          (tr "ds.ai-access.manage")]]])]))
