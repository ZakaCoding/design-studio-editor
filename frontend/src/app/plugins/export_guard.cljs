;; This Source Code Form is subject to the terms of the Mozilla Public
;; License, v. 2.0. If a copy of the MPL was not distributed with this
;; file, You can obtain one at http://mozilla.org/MPL/2.0/.
;;
;; Copyright (c) KALEIDOS INC Sucursal en España SL

(ns app.plugins.export-guard
  "Guard for `shape.export()` of the plugin API (the MCP `export_shape`
  tool ends here) when the WebGL renderer is active.

  The export dialog asks the renderer where an export may be rendered
  (`exports.assets/export-target`) before it draws anything. The plugin
  API did not: it drew every bitmap in the workspace's only WebGL context,
  at any size, and when the renderer was lost or being rebuilt it resolved
  with the four bytes \"null\".

  With the guard a plugin export

  - of a bitmap larger than the renderer's surface limit goes to the
    export service, as it does from the export dialog;
  - of a bitmap larger than the export service takes is rejected with the
    size in the message;
  - is rejected with a message that says to retry while the renderer is
    lost, rebuilding or not started, and when the context is lost by the
    export itself;
  - of a page that shows nothing is rejected with a message that says so;
  - otherwise resolves with the rendered bytes, without the object URL
    upstream created for each export and never revoked.

  `route` is the whole decision and has no side effects."
  (:require
   [app.common.render-wasm.wasm :as wasm]
   [app.common.uuid :as uuid]
   [app.main.store :as st]
   [app.plugins.system-events :as se]
   [app.render-wasm.api :as wasm.api]))

(def ^:private browser-types
  "The export types the WebGL renderer produces in the browser."
  #{:jpeg :webp :png :pdf :svg})

(def ^:private raster-types #{:jpeg :webp :png})

(def recovering-message
  "The canvas renderer is recovering; retry the export in a few seconds.")

(def surface-limit
  "Upper bound of the renderer's surface limit in pixels per side
  (`MAX_SURFACE_SIZE` in render-wasm/src/render/gpu_state.rs); a GPU with a
  smaller maximum texture size has a smaller limit."
  8192)

(def raster-megapixel-limit
  "What the export service renders: `MAX_RASTER_BYTES` (1 GiB of RGBA) in
  render-wasm/src/render/raster.rs, in megapixels."
  268)

(defn route
  "Where an export is rendered.

  `wasm?`   the WebGL renderer is the active renderer
  `type`    the export type
  `ready?`  the renderer takes calls (not lost, not rebuilding)
  `target`  the renderer's answer for a bitmap: `:client`, `:exporter`,
            `:too-large`, or nil when it did not answer

  Returns `:upstream` (not ours: the SVG renderer or a type the browser
  does not produce), `:recovering`, `:browser`, `:exporter` or
  `:too-large`."
  [{:keys [wasm? type ready? target]}]
  (cond
    (not (and wasm? (contains? browser-types type))) :upstream
    (not ready?) :recovering
    (not (contains? raster-types type)) :browser
    (= :client target) :browser
    (= :too-large target) :too-large
    (= :exporter target) :exporter
    :else :recovering))

(defn too-large-message
  "`extrect` is the shape's rendered rectangle in design pixels, or nil."
  [extrect scale]
  (let [side (fn [v] (js/Math.ceil (* v scale)))
        size (if (some? extrect)
               (str (side (:width extrect)) " × " (side (:height extrect)) " px")
               "unknown size")]
    (str "The export is too large: " size " at scale " scale ". "
         "The canvas renderer draws at most " surface-limit " px per side and "
         "the export service at most " raster-megapixel-limit " megapixels. "
         "Export a smaller shape or pass a smaller scale.")))

(def empty-page-message
  "The page has no visible content to export.")

(defn empty-page?
  "True for an export of the page root (`penpot.root`, the MCP shape id
  \"page\") when the page shows nothing. `extrect` is what the renderer
  would draw: for the root, the rectangle around its visible shapes."
  [id extrect]
  (and (= id uuid/zero)
       (or (nil? extrect)
           (not (pos? (:width extrect)))
           (not (pos? (:height extrect))))))

(defn- context-lost?
  "True when the browser already reports the WebGL context as lost. The
  `webglcontextlost` event, which sets the renderer's own flag, is only
  delivered after the current task."
  []
  (let [gl wasm/gl-context]
    (boolean (and (some? gl) (.isContextLost ^js gl)))))

(defn- current-route
  [wasm-enabled? id {:keys [type scale]}]
  (let [ready? (and (wasm.api/initialized?) (not (context-lost?)))]
    (route {:wasm? wasm-enabled?
            :type type
            :ready? ready?
            :target (when (and wasm-enabled? ready? (contains? raster-types type))
                      (wasm.api/export-target id (or scale 1) type))})))

(defn handles?
  "True when the guard answers this export itself (`export`)."
  [wasm-enabled? id value]
  (contains? #{:recovering :browser :too-large}
             (current-route wasm-enabled? id value)))

(defn exporter?
  "True when this export must be rendered by the export service although
  the WebGL renderer is active."
  [wasm-enabled? id value]
  (= :exporter (current-route wasm-enabled? id value)))

(defn rendered
  "The answer for what the renderer returned: `[:ok bytes]` or
  `[:error message]`. No bytes, or a context that was lost while drawing,
  is never a result."
  [bytes lost?]
  (cond
    lost?
    [:error recovering-message]

    (not (instance? js/Uint8Array bytes))
    [:error recovering-message]

    (zero? (.-length ^js bytes))
    [:error "The renderer returned an empty image for this shape."]

    :else
    [:ok bytes]))

(defn- render
  [id {:keys [type scale]}]
  (case type
    :pdf (wasm.api/render-shape-pdf id)
    :svg (wasm.api/render-shape-svg id (or scale 1))
    (wasm.api/render-shape-pixels id (or scale 1) type)))

(defn export
  "The promise `shape.export()` returns for an export the guard handles."
  [plugin-id id {:keys [scale] :as value}]
  (js/Promise.
   (fn [resolve reject]
     (let [fail (fn [message] (reject (js/Error. (str "[PENPOT PLUGIN] " message))))]
       (case (current-route true id value)
         :recovering
         (fail recovering-message)

         :too-large
         (fail (too-large-message (wasm.api/get-shape-extrect id) (or scale 1)))

         :browser
         (if (empty-page? id (when (= id uuid/zero) (wasm.api/get-shape-extrect id)))
           (fail empty-page-message)
           (let [[status result] (rendered (render id value) (context-lost?))]
             (if (= :ok status)
               (do
                 (st/emit! (se/event plugin-id "export-shapes" :method "wasm"))
                 (resolve result))
               (fail result))))

         ;; The answer changed between `handles?` and here: do not draw.
         (fail recovering-message))))))
