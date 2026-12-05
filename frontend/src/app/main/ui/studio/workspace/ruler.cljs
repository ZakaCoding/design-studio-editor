;; This Source Code Form is subject to the terms of the Mozilla Public
;; License, v. 2.0. If a copy of the MPL was not distributed with this
;; file, You can obtain one at http://mozilla.org/MPL/2.0/.
;;
;; Copyright (c) ZakaCoding

(ns app.main.ui.studio.workspace.ruler
  "E6 (design sync, 29 Nov 2026, board \"E6\"): how far apart the numbers
  of the rulers are. Upstream's steps put them 50 px apart at 100 % and
  as close as 28 px at some zooms, where 3 and 4 digit numbers touch.
  Here the numbers stay at least `min-gap` px apart on screen at every
  zoom, on round steps.

  P5 (5 Dec 2026): the colours of the rulers the WebGL renderer draws.
  Upstream reads four theme variables from `body`; in our theme one of
  them is a `color-mix()`, which its parser does not read, so no colour
  reached the renderer and the rulers stayed black. Here the rulers take
  the colour of the page's canvas (as the SVG rulers do, area 1), with
  `text.body` numbers and the accent for the selection band."
  (:require
   [app.util.color :as uc]))

(def ^:const min-gap
  "Least distance between two ruler numbers, in screen px."
  80)

(def steps
  "The round steps a ruler may use, in design px."
  [1 2 5 10 25 50 100 250 500 1000 2500 5000 10000 25000 50000])

(defn step-size
  "The step (design px) between ruler numbers at `zoom`: the smallest
  round step whose numbers are at least `min-gap` screen px apart."
  [zoom]
  (if (and (number? zoom) (pos? zoom))
    (or (some #(when (>= (* % zoom) min-gap) %) steps)
        (peek steps))
    100))

;; --- Colours for the WebGL rulers

(defonce ^:private canvas-listeners (atom {}))

(defn on-canvas-color!
  "Calls `f` each time the shell puts a new canvas colour on `body`."
  [k f]
  (swap! canvas-listeners assoc k f))

(defn off-canvas-color!
  [k]
  (swap! canvas-listeners dissoc k))

(defn canvas-color-changed!
  "The shell calls this after it wrote `--ds-canvas-color`."
  []
  (run! (fn [f] (f)) (vals @canvas-listeners)))

(defn- css-color
  [style k]
  (some-> (.getPropertyValue style k) uc/parse-css-color))

(defn theme-colors
  "The ruler colours of the Design Studio chrome as `#rrggbb`, or nil
  when the page is not in our chrome (then upstream's own apply). The
  band and its inner line are the canvas colour, so the canvas has no
  box around it and both sides look the same."
  []
  (when-let [body (when (exists? js/document) (.-body js/document))]
    (when (.contains (.-classList body) "ds-chrome")
      (let [style  (js/getComputedStyle body)
            canvas (or (css-color style "--ds-canvas-color")
                       (css-color style "--ds-bg-canvas"))
            label  (css-color style "--ds-text-body")
            accent (css-color style "--ds-accent-default")]
        (when (and canvas label accent)
          {:bg canvas :border canvas :label label :accent accent})))))
