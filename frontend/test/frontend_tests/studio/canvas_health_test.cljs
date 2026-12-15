;; This Source Code Form is subject to the terms of the Mozilla Public
;; License, v. 2.0. If a copy of the MPL was not distributed with this
;; file, You can obtain one at http://mozilla.org/MPL/2.0/.
;;
;; Copyright (c) ZakaCoding

(ns frontend-tests.studio.canvas-health-test
  (:require
   [app.main.ui.studio.canvas.health :as health]
   [cljs.test :as t :include-macros true]))

(t/deftest gpu-family
  (t/testing "the family, never the chip"
    (t/is (= "intel" (health/gpu-family "ANGLE (Intel, Intel(R) Iris(R) Xe Graphics (0x000046A8) Direct3D11 vs_5_0 ps_5_0, D3D11)")))
    (t/is (= "nvidia" (health/gpu-family "ANGLE (NVIDIA, NVIDIA GeForce RTX 3060 Direct3D11 vs_5_0 ps_5_0, D3D11)")))
    (t/is (= "amd" (health/gpu-family "ANGLE (AMD, AMD Radeon(TM) Graphics Direct3D11 vs_5_0 ps_5_0, D3D11)")))
    (t/is (= "apple" (health/gpu-family "ANGLE (Apple, ANGLE Metal Renderer: Apple M2, Unspecified Version)")))
    (t/is (= "qualcomm" (health/gpu-family "Adreno (TM) 740")))
    (t/is (= "arm" (health/gpu-family "Mali-G78")))
    (t/is (= "software" (health/gpu-family "ANGLE (Google, Vulkan 1.3.0 (SwiftShader Device (Subzero) (0x0000C0DE)), SwiftShader driver)")))
    (t/is (= "software" (health/gpu-family "llvmpipe (LLVM 15.0.7, 256 bits)"))))
  (t/testing "what it does not know"
    (t/is (= "other" (health/gpu-family "PowerVR Rogue GE8320")))
    (t/is (= "unknown" (health/gpu-family nil)))
    (t/is (= "unknown" (health/gpu-family "")))))

(t/deftest transition
  (t/is (= "lost" (health/transition false true)))
  (t/is (= "restored" (health/transition true false)))
  (t/is (nil? (health/transition false false)))
  (t/is (nil? (health/transition true true))))

(t/deftest report-is-three-words
  (t/is (= {:event "lost" :gpu "intel" :view "hidden"} (health/report "lost" "intel" true)))
  (t/is (= {:event "open" :gpu "unknown" :view "visible"} (health/report "open" nil false))))
