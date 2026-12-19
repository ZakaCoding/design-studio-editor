;; DS: Design Studio file, not in upstream Penpot.

(ns frontend-tests.render-wasm.gpu-queue-test
  (:require
   [app.render-wasm.gpu-queue :as q]
   [cljs.test :as t :include-macros true]))

(defn- fake-gl
  "A WebGL2 stand-in: `done` holds the fences the GPU has reached."
  [done lost?]
  (let [n (atom 0)]
    #js {:SYNC_GPU_COMMANDS_COMPLETE 1
         :SYNC_STATUS 2
         :SIGNALED 3
         :UNSIGNALED 4
         :fenceSync (fn [_ _] (swap! n inc))
         :flush (fn [] nil)
         :deleteSync (fn [_] nil)
         :isContextLost (fn [] @lost?)
         :getSyncParameter (fn [sync _] (if (contains? @done sync) 3 4))}))

(t/deftest counts-fences-the-gpu-has-not-reached
  (q/reset-queue!)
  (let [done (atom #{}) gl (fake-gl done (atom false))]
    (dotimes [_ 4] (q/mark! gl))
    (t/is (= 4 (q/pending gl)))
    (reset! done #{1 2})
    (t/is (= 2 (q/pending gl)))
    ;; Reached out of order: the queue only drops from the front.
    (reset! done #{1 2 4})
    (t/is (= 2 (q/pending gl)))
    (reset! done #{1 2 3 4})
    (t/is (= 0 (q/pending gl)))))

(t/deftest holds-only-above-the-limit-and-in-a-visible-tab
  (q/reset-queue!)
  (let [done (atom #{}) gl (fake-gl done (atom false))]
    (dotimes [_ q/max-pending] (q/mark! gl))
    (t/is (false? (q/hold? gl false)))
    (q/mark! gl)
    (t/is (true? (q/hold? gl false)))
    (t/is (false? (q/hold? gl true)))))

(t/deftest stops-holding-after-the-cap
  (q/reset-queue!)
  (let [gl (fake-gl (atom #{}) (atom false))]
    (dotimes [_ (+ q/max-pending 1)] (q/mark! gl))
    (dotimes [_ q/max-held-frames] (t/is (true? (q/hold? gl false))))
    (t/is (false? (q/hold? gl false)))
    ;; The count starts again after a frame that ran.
    (t/is (true? (q/hold? gl false)))))

(t/deftest a-lost-context-or-no-context-empties-the-queue
  (q/reset-queue!)
  (let [lost? (atom false) gl (fake-gl (atom #{}) lost?)]
    (dotimes [_ 5] (q/mark! gl))
    (reset! lost? true)
    (t/is (= 0 (q/pending gl)))
    (t/is (false? (q/hold? gl false)))
    (t/is (= 0 (q/pending nil)))
    (q/mark! nil)
    (t/is (false? (q/hold? nil false)))))
