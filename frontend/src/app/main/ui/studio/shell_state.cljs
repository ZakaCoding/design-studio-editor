;; Design Studio (WP4): read-only editor shell state.
;; Source: studio/editor-shell.mjs `GET /studio/api/editor-shell/state`, called with the
;; same `X-Design-Studio-Shell: 1` header the overlay used. Never writes anything.
;;
;; One copy per tab, shared by every `use-state`. `refresh!` asks again, and
;; whoever shows the state follows the answer, also when it changes later (an
;; AI app connects while the page is open).

(ns app.main.ui.studio.shell-state
  (:require
   [app.common.data.macros :as dm]
   [app.main.refs :as refs]
   [app.main.ui.studio.ai-state :as ai]
   [app.main.ui.studio.shell-client :as shell]
   [app.util.http :as http]
   [beicon.v2.core :as rx]
   [rumext.v2 :as mf]))

(def ^:private state-uri "/studio/api/editor-shell/state")

;; A request that got no answer by then counts as failed, so that one lost
;; request cannot stop every later one.
(def ^:private timeout-ms 20000)

;; Coming back to the window asks at most this often (the window also gets
;; the focus back from Craft's frame, on every click beside it).
(def ^:private focus-gap-ms 5000)

;; nil until the server answered once.
(defonce ^:private cache (atom nil))

;; The id of the member it is about: signing out does not reload the page.
(defonce ^:private owner (atom nil))

;; :idle, :busy (a request is on its way) or :again (and one more follows).
(defonce ^:private request (atom :idle))
(defonce ^:private asked-at (atom 0))

(defn open?
  "Open sign-up: the account only has this one password."
  [state]
  (true? (:open state)))

(defn backup?
  "True when the password is a backup of ZakaCoding ID. Also the fallback when
  the server could not answer."
  [state]
  (or (not (open? state))
      (not (false? (:sso state)))))

(defn next-state
  "What to keep after a request. `fresh` is nil when it failed: the last
  good answer stays, and without one the state settles on {}, so that the
  wording falls back to the \"backup\" text, as the overlay did. An equal
  answer keeps the same value, so nothing renders again."
  [current fresh]
  (cond
    (nil? fresh)      (if (some? current) current {})
    (= fresh current) current
    :else             fresh))

(defn- fetch-answer
  "An observable of one value: the state map, or nil when Studio could not
  answer."
  []
  (->> (http/send! {:method :get
                    :uri state-uri
                    :headers {"X-Design-Studio-Shell" "1"}
                    :response-type :json})
       (rx/timeout timeout-ms)
       (rx/map (fn [{:keys [status body]}]
                 (when (and (= 200 status) (object? body))
                   ;; The MCP tip reads this answer from the tab's storage.
                   (shell/store-set! :session "state" #js {:at (js/Date.now) :value body})
                   (js->clj body :keywordize-keys true))))
       (rx/catch (fn [_] (rx/of nil)))))

(defn refresh!
  "Ask Studio again, for every `use-state`. Calls made while a request is
  on its way share its answer."
  []
  (when (compare-and-set! request :idle :busy)
    (reset! asked-at (js/Date.now))
    (->> (fetch-answer)
         (rx/subs! (fn [fresh]
                     (let [again? (= :again @request)]
                       (reset! request :idle)
                       (swap! cache next-state fresh)
                       (when again? (refresh!)))))))
  nil)

(defn refresh-after-change!
  "`refresh!` for when what Studio stores has just changed: an answer that
  is already on its way may be older than the change, so it asks once more
  after it."
  []
  (when-not (compare-and-set! request :busy :again)
    (refresh!)))

(defn- ensure-answer!
  "Asks when nothing was asked yet, and from the start when another member
  signed in since."
  [profile-id]
  (let [before @owner]
    (when (some? profile-id)
      (reset! owner profile-id))
    (cond
      (and (some? before) (some? profile-id) (not= before profile-id))
      (do (reset! cache nil)
          (refresh-after-change!))

      (nil? @cache)
      (refresh!))))

;; --- Hooks

(defn use-state
  "Hook: the shell state map, or nil while it is loading."
  []
  (let [state      (mf/deref cache)
        profile-id (:id (mf/deref refs/profile))]
    (mf/with-effect [profile-id]
      (ensure-answer! profile-id))
    state))

(defn use-ai
  "Hook: `ai-state/summary` of this member (`:status`, `:apps`, `:access`)."
  []
  (let [state   (use-state)
        profile (mf/deref refs/profile)
        enabled (dm/get-in profile [:props :mcp-enabled])]
    (mf/with-memo [state enabled]
      (ai/summary state enabled))))

(defn use-refresh-on-focus
  "Hook: while `active?`, ask again when the member comes back to this
  window, from the AI app for example."
  [active?]
  (mf/with-effect [active?]
    (when ^boolean active?
      (let [on-focus (fn [_]
                       (when (> (- (js/Date.now) @asked-at) focus-gap-ms)
                         (refresh!)))]
        (.addEventListener js/window "focus" on-focus)
        (fn []
          (.removeEventListener js/window "focus" on-focus))))))
