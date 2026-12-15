;; This Source Code Form is subject to the terms of the Mozilla Public
;; License, v. 2.0. If a copy of the MPL was not distributed with this
;; file, You can obtain one at http://mozilla.org/MPL/2.0/.
;;
;; Copyright (c) ZakaCoding

(ns app.main.ui.studio.canvas.thumbnail
  "Size of the component thumbnails the WebGL renderer draws.

  Upstream draws a component thumbnail at the component's full size (scale 1,
  or larger for a component under 200 px), through the export surface of the
  workspace's only WebGL context. A 3000 px component therefore allocated
  3000 px surfaces for a picture that is shown a few hundred pixels wide, and
  one over the renderer's surface limit could not be drawn at all.

  `cap` keeps upstream's scale for small components and limits the longest
  side of the drawn thumbnail to `max-side`.")

(def max-side
  "Longest side of a drawn component thumbnail, in pixels: twice the largest
  size the assets panel shows one at, for screens with a pixel ratio of 2."
  512)

(defn cap
  "`scale` is what upstream would draw at, `size` the component's longest
  side in design pixels. Returns the scale to draw at."
  [scale size]
  (if (and (number? size) (pos? size) (number? scale) (pos? scale))
    (min scale (/ max-side size))
    scale))
