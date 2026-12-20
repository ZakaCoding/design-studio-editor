;; DS: Design Studio file, not in upstream Penpot.

(ns app.render-wasm.gpu-queue
  "How much work the GPU still has from the progressive render.

   A render slice is limited by CPU time only, so the editor could send
   slices faster than the GPU drew them. Measured on an Intel Iris Xe
   (19 Dec 2026): after a zoom out to 20 % the view was announced complete
   0.3 s after the gesture and the GPU finished about 1.5 s later; a zoom
   gesture started in between waited behind that queue.

   After each slice a fence is put into the command stream. A continuation
   slice waits while `limit` or more fences have not been reached, so work
   that has not been sent yet can still be dropped when the view changes.")

(def ^:const default-limit 2)

;; A held frame is asked for again on the next animation frame. After this
;; long the queue is thrown away and the slice runs: a fence that never
;; signals must not hold the render back for good.
(def ^:const max-hold-ms 1000)

;; :off (no fence at all), :fence (fences, never holds) or :hold. Off until
;; `configure!` has run.
(defonce ^:private mode (atom :off))
(defonce ^:private limit (atom default-limit))
(defonce ^:private fences (array))
(defonce ^:private held-since (atom nil))

;; Where the limiter is on unless the page asks otherwise. It relies on a
;; fence being reached without an explicit flush; that was measured in Chrome
;; only. In a browser where the fence is never reached the render would wait
;; `max-hold-ms` again and again without any error, so everything else starts
;; off until it has been measured there.
(def ^:private measured-browsers #{:chrome :edge})

(defn configure!
  "`raw` is the `gpu_queue` query parameter: `off`, `fence`, or the number of
   unreached fences from which a slice waits; it wins over the default. Without
   it (or with anything else) the limiter holds at `default-limit` in the
   browsers it was measured in and is off elsewhere. `browser` is
   `app.config/browser`."
  [raw browser]
  (let [n (when (some? raw) (js/parseInt raw 10))]
    (reset! limit default-limit)
    (cond
      (= raw "off")   (reset! mode :off)
      (= raw "fence") (reset! mode :fence)
      (and (number? n) (not (js/isNaN n)) (pos? n))
      (do (reset! mode :hold) (reset! limit n))
      :else
      (reset! mode (if (contains? measured-browsers browser) :hold :off)))))

(defn- usable?
  [^js gl]
  (and (some? gl)
       (fn? (.-fenceSync gl))
       (not (.isContextLost gl))))

(defn reset-queue!
  "Forgets every fence: the canvas is going away, or its context was lost.
   Fences of another context can never be reached."
  ([] (reset-queue! nil))
  ([^js gl]
   (when (usable? gl)
     (dotimes [i (.-length fences)]
       (.deleteSync gl (aget fences i))))
   (set! (.-length fences) 0)
   (reset! held-since nil)))

(defn pending
  "Number of fences the GPU has not reached yet. Fences are reached in order,
   so only the oldest are asked. A fence whose status is anything but
   UNSIGNALED is dropped: reached, or (null) from a context that is gone."
  [^js gl]
  (if (usable? gl)
    (do
      (loop []
        (when (pos? (.-length fences))
          (let [sync (aget fences 0)]
            (when (not= (.getSyncParameter gl sync (.-SYNC_STATUS gl)) (.-UNSIGNALED gl))
              (.deleteSync gl sync)
              (.shift fences)
              (recur)))))
      (.-length fences))
    (do (reset-queue!) 0)))

(defn mark!
  "Puts a fence after the commands sent so far, after dropping the reached
   ones, so the queue stays short when nothing ever asks `hold?`."
  [^js gl]
  (when (not= @mode :off)
    ;; A slice ran: whatever wait comes next starts its own clock.
    (reset! held-since nil)
    (if (usable? gl)
      (do
        (pending gl)
        ;; No `gl.flush()` here. A fence followed by a flush made the browser
        ;; hold the next frame until the GPU had drawn the slice: measured on
        ;; an Iris Xe in Chrome (20 Dec 2026), every pan then ended with a
        ;; frame of 0.3 to 0.7 s (22 of 22), against none with the fence alone
        ;; or the flush alone. Without the flush the fences were still reached
        ;; there: in the zoom and pan runs none was given up on (0 of 156, 207
        ;; and 66). Not measured in any other browser: see `measured-browsers`.
        (when-let [sync (.fenceSync gl (.-SYNC_GPU_COMMANDS_COMPLETE gl) 0)]
          (.push fences sync)))
      (reset-queue!))))

(defn hold?
  "True when a continuation slice should wait for the GPU. Never in a hidden
   tab (no animation frames to come back on). After `max-hold-ms` of waiting
   the queue is thrown away and the slice runs."
  [^js gl hidden? now]
  (cond
    (or (not= @mode :hold) hidden? (< (pending gl) @limit))
    (do (reset! held-since nil) false)

    (nil? @held-since)
    (do (reset! held-since now) true)

    (< (- now @held-since) max-hold-ms)
    true

    :else
    (do (reset-queue! gl) false)))
