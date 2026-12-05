;; This Source Code Form is subject to the terms of the Mozilla Public
;; License, v. 2.0. If a copy of the MPL was not distributed with this
;; file, You can obtain one at http://mozilla.org/MPL/2.0/.
;;
;; Copyright (c) ZakaCoding

(ns frontend-tests.studio.ruler-test
  (:require
   [app.main.ui.studio.workspace.ruler :as ruler]
   [cljs.test :as t :include-macros true]))

(t/deftest ruler-numbers-keep-their-distance
  (t/testing "100 px at 100 %, as on board E6"
    (t/is (= 100 (ruler/step-size 1))))
  (t/testing "round steps at other zooms"
    (t/is (= 500 (ruler/step-size 0.25)))
    (t/is (= 250 (ruler/step-size 0.5)))
    (t/is (= 50 (ruler/step-size 2)))
    (t/is (= 10 (ruler/step-size 8)))
    (t/is (= 1 (ruler/step-size 100))))
  (t/testing "never closer than the least gap on screen"
    (doseq [zoom [0.01 0.02 0.05 0.1 0.33 0.75 1 1.5 3 6 12 30]]
      (t/is (>= (* zoom (ruler/step-size zoom)) ruler/min-gap) (str "zoom " zoom))))
  (t/testing "a zoom that is not a number yet"
    (t/is (= 100 (ruler/step-size nil)))
    (t/is (= 100 (ruler/step-size 0)))))

(t/deftest ruler-colours-follow-the-canvas
  (t/testing "everyone who listens hears a new canvas colour, until they stop"
    (let [calls (atom 0)]
      (ruler/on-canvas-color! ::test #(swap! calls inc))
      (ruler/canvas-color-changed!)
      (ruler/canvas-color-changed!)
      (ruler/off-canvas-color! ::test)
      (ruler/canvas-color-changed!)
      (t/is (= 2 @calls)))))
