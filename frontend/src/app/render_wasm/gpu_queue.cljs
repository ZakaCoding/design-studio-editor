;; DS: Design Studio file, not in upstream Penpot.

(ns app.render-wasm.gpu-queue
  "How much work the GPU still has from the progressive render.

   A render slice is limited by CPU time only, so the editor could send
   slices faster than the GPU drew them. Measured on an Intel Iris Xe
   (19 Dec 2026): after a zoom out to 20 % the view was announced complete
   0.3 s after the gesture and the GPU finished about 1.5 s later; a zoom
   gesture started in between waited behind that queue.

   After each slice a fence is put into the command stream. The next
   continuation slice waits while more than `max-pending` fences have not
   been reached, so work that has not been sent yet can still be dropped
   when the view changes.")

(def ^:const max-pending 2)

;; A frame that is held back is asked for again on the next animation frame.
;; The cap keeps a broken driver, or a fence that never signals, from holding
;; the render back for good.
(def ^:const max-held-frames 120)

(defonce ^:private fences (array))
(defonce ^:private held (atom 0))

(defn reset-queue!
  "Forgets every fence, e.g. after the WebGL context was lost."
  []
  (set! (.-length fences) 0)
  (reset! held 0))

(defn- usable?
  [^js gl]
  (and (some? gl)
       (fn? (.-fenceSync gl))
       (not (.isContextLost gl))))

(defn mark!
  "Puts a fence after the commands sent so far."
  [^js gl]
  (if (usable? gl)
    (when-let [sync (.fenceSync gl (.-SYNC_GPU_COMMANDS_COMPLETE gl) 0)]
      (.flush gl)
      (.push fences sync))
    (reset-queue!)))

(defn pending
  "Number of fences the GPU has not reached yet. Fences are reached in order,
   so only the oldest ones are asked."
  [^js gl]
  (if (usable? gl)
    (do
      (loop []
        (when (pos? (.-length fences))
          (let [sync (aget fences 0)]
            (when (= (.getSyncParameter gl sync (.-SYNC_STATUS gl)) (.-SIGNALED gl))
              (.deleteSync gl sync)
              (.shift fences)
              (recur)))))
      (.-length fences))
    (do (reset-queue!) 0)))

(defn hold?
  "True when a continuation slice should wait for the GPU. Never in a hidden
   tab (no animation frames to come back on), and never more than
   `max-held-frames` times in a row."
  [^js gl hidden?]
  (if (and (not hidden?)
           (> (pending gl) max-pending)
           (< @held max-held-frames))
    (do (swap! held inc) true)
    (do (reset! held 0) false)))
