;; This Source Code Form is subject to the terms of the Mozilla Public
;; License, v. 2.0. If a copy of the MPL was not distributed with this
;; file, You can obtain one at http://mozilla.org/MPL/2.0/.
;;
;; Copyright (c) ZakaCoding

(ns app.main.ui.studio.canvas.health
  "Counts of how the WebGL canvas fares, sent to Studio (track 1e).

  A report is three words and nothing else: what happened (`open`, `lost`,
  `restored`, `not-restored`), the family of the graphics chip (`intel`,
  `nvidia`, ...; never the chip's name) and whether the tab was in view.
  Studio adds one to that day's count. It keeps nothing of the sender, and
  answers 404 until the owner turns the count on.

  - `open`: once per tab load, when the WebGL renderer has a context.
  - `lost`: the editor marked the renderer as lost (the browser took the
    context away; a context the editor disposes itself on a page change
    never sets that mark).
  - `restored`: the mark was cleared, i.e. the renderer was rebuilt.
  - `not-restored`: `wait-ms` after a loss the mark is still set, in a tab
    that is in view.

  `gpu-family`, `transition` and `report` are the whole logic and have no
  side effects."
  (:require
   [app.common.render-wasm.wasm :as wasm]
   [app.main.store :as st]
   [cuerdas.core :as str]))

(def ^:private uri "/studio/api/editor-shell/canvas-health")

(def wait-ms 30000)

(defn gpu-family
  "The family of a WebGL renderer string (`UNMASKED_RENDERER_WEBGL`)."
  [renderer]
  (let [s (str/lower (or renderer ""))
        has? (fn [& words] (some #(str/includes? s %) words))]
    (cond
      (str/blank? s) "unknown"
      (has? "swiftshader" "llvmpipe" "software" "basic render") "software"
      (has? "nvidia" "geforce" "quadro") "nvidia"
      (has? "intel") "intel"
      (has? "amd" "radeon") "amd"
      (has? "apple") "apple"
      (has? "adreno" "qualcomm") "qualcomm"
      (has? "mali" "arm") "arm"
      :else "other")))

(defn transition
  "What a change of the renderer's lost mark means: `\"lost\"`,
  `\"restored\"` or nil."
  [was now]
  (cond
    (and (not was) now) "lost"
    (and was (not now)) "restored"
    :else nil))

(defn report
  "The body of a report."
  [event family hidden?]
  {:event event
   :gpu (or family "unknown")
   :view (if hidden? "hidden" "visible")})

;; --- Side effects

(defonce ^:private family* (volatile! nil))
(defonce ^:private installed? (volatile! false))

(defn- hidden?
  []
  (= "hidden" (.-visibilityState js/document)))

(defn- read-family!
  "Reads the chip family from the renderer's context once it has one."
  []
  (or @family*
      (when-let [gl wasm/gl-context]
        (when-not (.isContextLost ^js gl)
          (let [ext (.getExtension ^js gl "WEBGL_debug_renderer_info")
                renderer (if ext
                           (.getParameter ^js gl (.-UNMASKED_RENDERER_WEBGL ^js ext))
                           (.getParameter ^js gl (.-RENDERER ^js gl)))]
            (vreset! family* (gpu-family renderer)))))))

(defn- send!
  [event]
  (try
    (-> (js/fetch uri #js {:method "POST"
                           :credentials "omit"
                           :keepalive true
                           :headers #js {"Content-Type" "application/json"
                                         "X-Design-Studio-Shell" "1"}
                           :body (js/JSON.stringify (clj->js (report event @family* (hidden?))))})
        (.catch (fn [_] nil)))
    (catch :default _ nil)))

(defn- await-open!
  "Reports `open` when the WebGL renderer has a context; gives up after a
  minute (the SVG renderer never has one)."
  [tries]
  (cond
    (some? (try (read-family!) (catch :default _ nil))) (send! "open")
    (pos? tries) (js/setTimeout #(await-open! (dec tries)) 2000)
    :else nil))

(defn install!
  "Starts counting, once per tab. Called when the workspace mounts."
  []
  (when-not @installed?
    (vreset! installed? true)
    (await-open! 30)
    (add-watch st/state ::canvas-health
               (fn [_ _ old new]
                 (let [was (boolean (get-in old [:render-state :lost]))
                       now (boolean (get-in new [:render-state :lost]))]
                   (when-let [event (transition was now)]
                     (send! event)
                     (when (= "lost" event)
                       (js/setTimeout
                        (fn []
                          (when (and (get-in @st/state [:render-state :lost]) (not (hidden?)))
                            (send! "not-restored")))
                        wait-ms))))))))
