;; This Source Code Form is subject to the terms of the Mozilla Public
;; License, v. 2.0. If a copy of the MPL was not distributed with this
;; file, You can obtain one at http://mozilla.org/MPL/2.0/.
;;
;; Copyright (c) ZakaCoding

(ns app.main.ui.studio.canvas.image-budget
  "How much image data the WebGL renderer keeps when the page changes.

  Upstream uploads every image a page shows as a WebGL texture of the
  image's full size and never deletes it: after a visit to each page of a
  file, the textures of all of them are on the GPU until the tab closes. A
  4000 × 3000 px photo is 48 MB there.

  When a page is loaded the renderer now evicts the least recently used
  images down to `budget` and deletes their textures; the page being loaded
  fetches again what it needs (from the browser's cache). A single page that
  needs more than the budget still gets all of it: the budget is applied
  between pages only.")

(def ^:private mib (* 1024 1024))

(defn budget
  "The budget in bytes of decoded RGBA. `device-memory` is
  `navigator.deviceMemory` in GiB (Chrome reports at most 8), or nil."
  [device-memory]
  (if (and (number? device-memory) (pos? device-memory) (<= device-memory 4))
    (* 128 mib)
    (* 256 mib)))

(defn current
  []
  (budget (unchecked-get js/navigator "deviceMemory")))
