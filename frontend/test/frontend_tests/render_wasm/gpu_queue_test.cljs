;; DS: Design Studio file, not in upstream Penpot.

(ns frontend-tests.render-wasm.gpu-queue-test
  (:require
   [app.render-wasm.gpu-queue :as q]
   [cljs.test :as t :include-macros true]))

(defn- fake-gl
  "A WebGL2 stand-in. `done` holds the fences the GPU has reached; a fence not
   in `own` belongs to another context and has no status (null)."
  [done lost? own]
  (let [n (atom 0)]
    #js {:SYNC_GPU_COMMANDS_COMPLETE 1
         :SYNC_STATUS 2
         :SIGNALED 3
         :UNSIGNALED 4
         :fenceSync (fn [_ _] (let [id (swap! n inc)] (swap! own conj id) id))
         ;; `mark!` must not flush: see the comment there.
         :flush (fn [] (throw (js/Error. "mark! must not call gl.flush")))
         :deleteSync (fn [_] nil)
         :isContextLost (fn [] @lost?)
         :getSyncParameter (fn [sync _]
                             (cond
                               (not (contains? @own sync)) nil
                               (contains? @done sync) 3
                               :else 4))}))

(defn- start!
  ([raw] (start! raw :chrome))
  ([raw browser]
   (q/reset-queue!)
   (q/configure! raw browser)))

(t/deftest counts-fences-the-gpu-has-not-reached
  (start! nil)
  (let [done (atom #{}) gl (fake-gl done (atom false) (atom #{}))]
    (dotimes [_ 4] (q/mark! gl))
    (t/is (= 4 (q/pending gl)))
    (reset! done #{1 2})
    (t/is (= 2 (q/pending gl)))
    ;; Reached out of order: the queue only drops from the front.
    (reset! done #{1 2 4})
    (t/is (= 2 (q/pending gl)))
    (reset! done #{1 2 3 4})
    (t/is (= 0 (q/pending gl)))))

(t/deftest holds-from-the-limit-and-only-in-a-visible-tab
  (start! nil)
  (let [gl (fake-gl (atom #{}) (atom false) (atom #{}))]
    (q/mark! gl)
    (t/is (false? (q/hold? gl false 0)))
    (q/mark! gl)
    (t/is (true? (q/hold? gl false 0)))
    (t/is (false? (q/hold? gl true 0)))))

(t/deftest the-limit-and-the-mode-come-from-the-parameter
  (let [gl (fake-gl (atom #{}) (atom false) (atom #{}))]
    (start! "3")
    (dotimes [_ 2] (q/mark! gl))
    (t/is (false? (q/hold? gl false 0)))
    (q/mark! gl)
    (t/is (true? (q/hold? gl false 0)))
    (start! "fence")
    (dotimes [_ 5] (q/mark! gl))
    (t/is (= 5 (q/pending gl)))
    (t/is (false? (q/hold? gl false 0)))
    (start! "off")
    (dotimes [_ 5] (q/mark! gl))
    (t/is (= 0 (q/pending gl)))
    (t/is (false? (q/hold? gl false 0)))
    (start! "nonsense")
    (dotimes [_ 2] (q/mark! gl))
    (t/is (true? (q/hold? gl false 0)))))

(t/deftest on-by-default-only-where-it-was-measured
  (doseq [[browser on?] [[:chrome true] [:edge true] [:firefox false] [:safari false]
                         [:safari-18 false] [:unknown false] [nil false]]]
    (let [gl (fake-gl (atom #{}) (atom false) (atom #{}))]
      (start! nil browser)
      (dotimes [_ 3] (q/mark! gl))
      (t/is (= (if on? 3 0) (q/pending gl)) (str browser))
      (t/is (= on? (q/hold? gl false 0)) (str browser)))))

(t/deftest the-parameter-wins-over-the-browser-default
  (let [gl (fake-gl (atom #{}) (atom false) (atom #{}))]
    (start! "2" :firefox)
    (dotimes [_ 2] (q/mark! gl))
    (t/is (true? (q/hold? gl false 0)))
    (start! "fence" :safari)
    (dotimes [_ 4] (q/mark! gl))
    (t/is (= 4 (q/pending gl)))
    (t/is (false? (q/hold? gl false 0)))
    (start! "off" :chrome)
    (dotimes [_ 4] (q/mark! gl))
    (t/is (= 0 (q/pending gl)))
    ;; A limit from the parameter does not stick to the next configuration.
    (start! "5" :chrome)
    (start! nil :chrome)
    (dotimes [_ 2] (q/mark! gl))
    (t/is (true? (q/hold? gl false 0)))))

(t/deftest gives-up-after-the-longest-wait-and-empties-the-queue
  (start! nil)
  (let [gl (fake-gl (atom #{}) (atom false) (atom #{}))]
    (dotimes [_ 3] (q/mark! gl))
    (t/is (true? (q/hold? gl false 100)))
    (t/is (true? (q/hold? gl false (+ 100 (dec q/max-hold-ms)))))
    (t/is (false? (q/hold? gl false (+ 100 q/max-hold-ms))))
    ;; Not another full wait for the slice after it.
    (t/is (= 0 (q/pending gl)))
    (t/is (false? (q/hold? gl false (+ 101 q/max-hold-ms))))))

(t/deftest a-slice-that-ran-restarts-the-clock
  (start! nil)
  (let [gl (fake-gl (atom #{}) (atom false) (atom #{}))]
    (dotimes [_ 3] (q/mark! gl))
    (t/is (true? (q/hold? gl false 100)))
    ;; A slice sent directly while holding, e.g. the end of a gesture.
    (q/mark! gl)
    (t/is (true? (q/hold? gl false (+ 100 q/max-hold-ms))))
    (t/is (true? (q/hold? gl false (+ 99 (* 2 q/max-hold-ms)))))
    (t/is (false? (q/hold? gl false (+ 100 (* 2 q/max-hold-ms)))))))

(t/deftest fences-of-another-context-are-dropped
  (start! nil)
  (let [old (fake-gl (atom #{}) (atom false) (atom #{}))]
    (dotimes [_ 3] (q/mark! old))
    ;; A new canvas, or the same context object after lost and restored: the
    ;; old fences have no status there.
    (let [gl (fake-gl (atom #{}) (atom false) (atom #{}))]
      (t/is (= 0 (q/pending gl)))
      (t/is (false? (q/hold? gl false 0))))))

(t/deftest a-lost-context-or-no-context-empties-the-queue
  (start! nil)
  (let [lost? (atom false) gl (fake-gl (atom #{}) lost? (atom #{}))]
    (dotimes [_ 5] (q/mark! gl))
    (reset! lost? true)
    (t/is (= 0 (q/pending gl)))
    (t/is (false? (q/hold? gl false 0)))
    (t/is (= 0 (q/pending nil)))
    (q/mark! nil)
    (t/is (false? (q/hold? nil false 0)))))

(t/deftest the-queue-stays-short-when-nothing-asks
  (start! nil)
  (let [done (atom #{}) own (atom #{}) gl (fake-gl done (atom false) own)]
    (dotimes [_ 1000]
      (q/mark! gl)
      ;; The GPU reaches every fence before the next frame.
      (reset! done @own))
    (t/is (<= (q/pending gl) 1))))
