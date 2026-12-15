;; This Source Code Form is subject to the terms of the Mozilla Public
;; License, v. 2.0. If a copy of the MPL was not distributed with this
;; file, You can obtain one at http://mozilla.org/MPL/2.0/.
;;
;; Copyright (c) KALEIDOS INC Sucursal en España SL

(ns frontend-tests.plugins.export-guard-test
  (:require
   [app.common.uuid :as uuid]
   [app.main.store :as st]
   [app.plugins.export-guard :as eguard]
   [app.render-wasm.api :as wasm.api]
   [cljs.test :as t :include-macros true]
   [clojure.string :as str]
   [frontend-tests.helpers.mock :as mock]))

(def ^:private id (uuid/next))

(defn- route
  [type ready? target]
  (eguard/route {:wasm? true :type type :ready? ready? :target target}))

(t/deftest route-leaves-other-renderers-to-upstream
  (t/is (= :upstream (eguard/route {:wasm? false :type :png :ready? true :target :client})))
  (t/is (= :upstream (eguard/route {:wasm? false :type :svg :ready? false :target nil})))
  (t/is (= :upstream (eguard/route {:wasm? true :type :gif :ready? true :target nil}))))

(t/deftest route-refuses-while-the-renderer-is-not-ready
  (doseq [type [:png :jpeg :webp :svg :pdf]]
    (t/is (= :recovering (route type false nil)) (str type)))
  ;; a renderer that gives no answer for a bitmap is not drawn on either
  (t/is (= :recovering (route :png true nil))))

(t/deftest route-follows-the-renderer-for-bitmaps
  (doseq [type [:png :jpeg :webp]]
    (t/is (= :browser (route type true :client)) (str type))
    (t/is (= :exporter (route type true :exporter)) (str type))
    (t/is (= :too-large (route type true :too-large)) (str type))))

(t/deftest route-draws-vector-exports-in-the-browser
  (t/is (= :browser (route :svg true nil)))
  (t/is (= :browser (route :pdf true nil))))

(t/deftest rendered-never-accepts-a-missing-image
  (let [bytes (js/Uint8Array. #js [137 80 78 71])]
    (t/is (= [:ok bytes] (eguard/rendered bytes false)))
    (t/is (= [:error eguard/recovering-message] (eguard/rendered nil false)))
    (t/is (= [:error eguard/recovering-message] (eguard/rendered bytes true)))
    (t/is (= :error (first (eguard/rendered (js/Uint8Array. 0) false))))))

(t/deftest too-large-message-names-size-and-limits
  (let [message (eguard/too-large-message {:width 9000.2 :height 40000} 2)]
    (t/is (str/includes? message "18001 × 80000 px"))
    (t/is (str/includes? message "scale 2"))
    (t/is (str/includes? message (str eguard/surface-limit " px")))
    (t/is (str/includes? message (str eguard/raster-megapixel-limit " megapixels"))))
  (t/is (str/includes? (eguard/too-large-message nil 1) "unknown size")))

(defn- with-renderer
  "Calls `f` with the renderer functions replaced: `ready?`, the `target`
  the renderer answers and the `bytes` it draws. `calls` counts draws."
  [{:keys [ready? target bytes calls]} f]
  (with-redefs [wasm.api/initialized?        (constantly ready?)
                wasm.api/export-target       (constantly target)
                wasm.api/get-shape-extrect   (constantly {:width 20000 :height 100})
                wasm.api/render-shape-pixels (fn [& _] (swap! calls inc) bytes)
                wasm.api/render-shape-svg    (fn [& _] (swap! calls inc) bytes)
                wasm.api/render-shape-pdf    (fn [& _] (swap! calls inc) bytes)
                st/emit!                     (mock/stub (fn [& _] nil))]
    (f)))

(defn- settle
  "Resolves with `[:ok value]` or `[:error message]`."
  [promise]
  (-> promise
      (.then (fn [value] [:ok value]))
      (.catch (fn [cause] [:error (.-message cause)]))))

(t/deftest handles-and-exporter-split-the-exports
  (let [calls (atom 0)]
    (with-renderer
      {:ready? true :target :exporter :calls calls}
      (fn []
        (t/is (false? (eguard/handles? true id {:type :png :scale 1})))
        (t/is (true? (eguard/exporter? true id {:type :png :scale 1})))
        (t/is (true? (eguard/handles? true id {:type :svg :scale 1})))
        (t/is (false? (eguard/exporter? true id {:type :svg :scale 1})))
        (t/is (false? (eguard/handles? false id {:type :png :scale 1})))
        (t/is (false? (eguard/exporter? false id {:type :png :scale 1})))))
    (with-renderer
      {:ready? false :target nil :calls calls}
      (fn []
        (t/is (true? (eguard/handles? true id {:type :png :scale 1})))
        (t/is (false? (eguard/exporter? true id {:type :png :scale 1})))))
    (t/is (zero? @calls))))

(t/deftest export-resolves-with-the-rendered-bytes
  (t/async done
    (let [calls (atom 0)
          bytes (js/Uint8Array. #js [137 80 78 71])
          p     (with-renderer
                  {:ready? true :target :client :bytes bytes :calls calls}
                  #(eguard/export "plugin" id {:type :png :scale 1}))]
      (.then (settle p)
             (fn [result]
               (t/is (= [:ok bytes] result))
               (t/is (= 1 @calls))
               (done))))))

(t/deftest export-rejects-instead-of-a-null-image
  (t/async done
    (let [calls (atom 0)
          ;; the renderer says it is ready and then draws nothing
          p1    (with-renderer
                  {:ready? true :target :client :bytes nil :calls calls}
                  #(eguard/export "plugin" id {:type :png :scale 1}))
          ;; the renderer is lost or rebuilding: nothing is drawn at all
          p2    (with-renderer
                  {:ready? false :target nil :bytes nil :calls calls}
                  #(eguard/export "plugin" id {:type :svg :scale 1}))]
      (.then (js/Promise.all #js [(settle p1) (settle p2)])
             (fn [results]
               (doseq [[status message] results]
                 (t/is (= :error status))
                 (t/is (str/includes? message eguard/recovering-message)))
               (t/is (= 1 @calls))
               (done))))))

(t/deftest export-rejects-a-too-large-bitmap-without-drawing
  (t/async done
    (let [calls (atom 0)
          p     (with-renderer
                  {:ready? true :target :too-large :calls calls}
                  #(eguard/export "plugin" id {:type :png :scale 4}))]
      (.then (settle p)
             (fn [[status message]]
               (t/is (= :error status))
               (t/is (str/includes? message "80000 × 400 px"))
               (t/is (zero? @calls))
               (done))))))

(t/deftest empty-page-is-only-the-page-root-with-nothing-to-draw
  (t/is (true? (eguard/empty-page? uuid/zero nil)))
  (t/is (true? (eguard/empty-page? uuid/zero {:x 0 :y 0 :width 0 :height 0})))
  (t/is (true? (eguard/empty-page? uuid/zero {:x 0 :y 0 :width 10 :height 0})))
  (t/is (false? (eguard/empty-page? uuid/zero {:x -40 :y 50 :width 340 :height 210})))
  ;; any other shape is the renderer's business, whatever its size
  (t/is (false? (eguard/empty-page? (uuid/next) nil))))
