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
  zoom, on round steps.")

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
