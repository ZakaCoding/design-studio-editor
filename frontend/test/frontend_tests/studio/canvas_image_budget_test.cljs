;; This Source Code Form is subject to the terms of the Mozilla Public
;; License, v. 2.0. If a copy of the MPL was not distributed with this
;; file, You can obtain one at http://mozilla.org/MPL/2.0/.
;;
;; Copyright (c) ZakaCoding

(ns frontend-tests.studio.canvas-image-budget-test
  (:require
   [app.main.ui.studio.canvas.image-budget :as image-budget]
   [cljs.test :as t :include-macros true]))

(def ^:private mib (* 1024 1024))

(t/deftest budget
  (t/testing "a device with little memory keeps less"
    (t/is (= (* 128 mib) (image-budget/budget 2)))
    (t/is (= (* 128 mib) (image-budget/budget 4))))
  (t/testing "a larger device, or one that does not say, keeps 256 MiB"
    (t/is (= (* 256 mib) (image-budget/budget 8)))
    (t/is (= (* 256 mib) (image-budget/budget nil)))
    (t/is (= (* 256 mib) (image-budget/budget js/NaN)))
    (t/is (= (* 256 mib) (image-budget/budget 0))))
  (t/testing "the budget fits the renderer's 32-bit argument"
    (t/is (< (image-budget/budget nil) 4294967296))))
