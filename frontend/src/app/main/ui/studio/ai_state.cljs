;; This Source Code Form is subject to the terms of the Mozilla Public
;; License, v. 2.0. If a copy of the MPL was not distributed with this
;; file, You can obtain one at http://mozilla.org/MPL/2.0/.
;;
;; Copyright (c) ZakaCoding

(ns app.main.ui.studio.ai-state
  "The one answer to \"is my AI connected?\", as pure functions over the
  editor-shell state (`app.main.ui.studio.shell-state`).

  Connecting an AI takes two steps, and only the second one connects it:
  Studio stores the editor link (`connected`), then an AI app is authorised
  (`apps`, `assistant`). Every place that says something about it (Settings
  > AI access, the dashboard sidebar and home, the pill in the editor)
  reads `status`, so they cannot disagree. Green and the word \"connected\"
  belong to `:app-connected` alone.

  Whether the AI reaches *this* tab is another question: `tab-status`."
  (:require
   [app.util.i18n :as i18n]
   [cuerdas.core :as str]))

;; --- Status

(defn- named?
  [app]
  (and (map? app)
       (string? (:name app))
       (not (str/blank? (:name app)))))

(defn apps
  "The AI apps that are authorised, the one used last first: `apps` of the
  state, or its `assistant` when there is only that. Never a made-up row."
  [state]
  (let [listed (:apps state)
        listed (when (sequential? listed)
                 (filterv named? listed))]
    (cond
      (seq listed)                listed
      (named? (:assistant state)) [(:assistant state)]
      :else                       [])))

(defn status
  "How far the member's AI is:

  - `:not-started`   step 1 is open: no editor link is stored, or AI was
                     turned off (`mcp-enabled`, the profile's MCP switch,
                     is false)
  - `:tab-ready`     1 of 2: the editor is ready, no AI app is authorised
  - `:app-connected` an AI app is authorised

  nil while that is not known (`state` nil, or {} when Studio could not
  answer) and for an account without AI access."
  [state mcp-enabled]
  (cond
    (not (true? (:aiAccess state)))  nil
    (not (true? (:connected state))) :not-started
    (false? mcp-enabled)             :not-started
    (seq (apps state))               :app-connected
    :else                            :tab-ready))

(defn summary
  "What the widgets read: `:status`, `:apps` and `:access` (true, false, or
  nil while unknown)."
  [state mcp-enabled]
  {:status (status state mcp-enabled)
   :apps   (apps state)
   :access (:aiAccess state)})

(defn app-awaited?
  "True while an AI app may still connect, so it is worth asking Studio
  again when the member comes back to the window."
  [{:keys [access apps]}]
  (and (not (false? access))
       (empty? apps)))

(defn can-edit?
  "Whether an app may change designs. Studio says \"write\" or \"read\"."
  [app]
  (contains? #{"write" "edit"} (:access app)))

;; --- This tab

(defn tab-status
  "Whether the AI reaches this tab, from the workspace's `:mcp` state:
  `:here`, `:joining` (the first seconds after a file opens) or `:away`
  (another tab has the connection, or it was lost). The AI works in one
  tab at a time."
  [{:keys [connection-status enabled token-valid]}]
  (cond
    (= "connected" connection-status)
    :here

    (and (true? enabled)
         (not (false? token-valid))
         (or (nil? connection-status)
             (= "connecting" connection-status)))
    :joining

    :else
    :away))

(defn pill
  "What the pill in the editor says, from `status` and `tab-status`:

  - `:unknown` Studio did not say how far the member is
  - `:idle`    grey: step 1 is open
  - `:waiting` amber: 1 of 2
  - `:on`      green: the app is connected and reaches this tab
  - `:joining` the app is connected, this tab is still opening
  - `:away`    grey: the app is connected, but does not reach this tab"
  [status tab]
  (cond
    (nil? status)            :unknown
    (= status :not-started)  :idle
    (= status :tab-ready)    :waiting
    (= tab :here)            :on
    (= tab :joining)         :joining
    :else                    :away))

;; --- Dates
;;
;; Through Intl: inside the editor Date.prototype.toLocaleDateString is
;; replaced by toDateString upstream, which printed "Mon Nov 09 2026".

(defn- locale-tag [] (if (= "id" (deref i18n/locale)) "id-ID" "en-US"))

(defn- parse-date
  [value]
  (when (or (string? value) (number? value))
    (let [date (js/Date. value)]
      (when-not (js/isNaN (.getTime date)) date))))

(defn short-date
  "\"9 Nov\", or nil without a date."
  [value]
  (when-let [date (parse-date value)]
    (.format (js/Intl.DateTimeFormat. (locale-tag) #js {:day "numeric" :month "short"}) date)))

(defn ago
  "\"2 minutes ago\", or nil without a date."
  [value]
  (when-let [date (parse-date value)]
    (let [secs (js/Math.round (/ (- (.getTime date) (js/Date.now)) 1000))
          fmt  (js/Intl.RelativeTimeFormat. (locale-tag) #js {:numeric "auto"})
          abs  (js/Math.abs secs)]
      (cond
        (< abs 60)    (.format fmt secs "second")
        (< abs 3600)  (.format fmt (js/Math.round (/ secs 60)) "minute")
        (< abs 86400) (.format fmt (js/Math.round (/ secs 3600)) "hour")
        :else         (.format fmt (js/Math.round (/ secs 86400)) "day")))))
