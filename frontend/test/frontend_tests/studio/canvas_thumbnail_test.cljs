;; This Source Code Form is subject to the terms of the Mozilla Public
;; License, v. 2.0. If a copy of the MPL was not distributed with this
;; file, You can obtain one at http://mozilla.org/MPL/2.0/.
;;
;; Copyright (c) ZakaCoding

(ns frontend-tests.studio.canvas-thumbnail-test
  (:require
   [app.main.ui.studio.canvas.thumbnail :as thumbnail]
   [cljs.test :as t :include-macros true]))

(t/deftest cap
  (t/testing "a small component keeps upstream's scale"
    ;; upstream: (max 1 (/ 200 size))
    (t/is (= 4 (thumbnail/cap 4 50)))
    (t/is (= 1 (thumbnail/cap 1 200)))
    (t/is (= 1 (thumbnail/cap 1 512))))
  (t/testing "a large component is drawn with its longest side at max-side"
    (t/is (< (abs (- 512 (* 3000 (thumbnail/cap 1 3000)))) 0.001))
    (t/is (< (abs (- 512 (* 12000 (thumbnail/cap 4 12000)))) 0.001))
    (t/is (< (thumbnail/cap 1 513) 1)))
  (t/testing "a size the renderer did not give leaves the scale alone"
    (t/is (= 1 (thumbnail/cap 1 nil)))
    (t/is (= 1 (thumbnail/cap 1 0)))
    (t/is (= 1 (thumbnail/cap 1 js/NaN)))))
