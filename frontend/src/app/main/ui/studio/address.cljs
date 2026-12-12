;; This Source Code Form is subject to the terms of the Mozilla Public
;; License, v. 2.0. If a copy of the MPL was not distributed with this
;; file, You can obtain one at http://mozilla.org/MPL/2.0/.
;;
;; Copyright (c) ZakaCoding

(ns app.main.ui.studio.address
  "Which addresses name no page.

  Up to Penpot 2.18 the route was in the hash (`#/workspace?…`) and a hash
  that matched no route showed the not-found page. From 2.19 the route is
  in the query (`?screen=workspace&…`); a legacy hash is translated when it
  names a route, and when it does not, upstream reads the address as if the
  hash were not there. An address like `/#/nope` then has no `screen`, which
  is the application root, and opens the home page. Every mistyped or
  outdated link of the old form ended there instead of on our 404 page.

  `app.main.ui.routes` asks here before it treats an address as the root."
  (:require
   [app.util.globals :as globals]))

(defn unknown-legacy-hash?
  "True for a hash of the old route form that names a page (`#/nope`,
  `#/dashboard/nope?team-id=…`). False for the bare root (`#/`,
  `#/?template=…`), for `#?…` (root links with parameters) and for
  anything that is not the old form.

  The router calls this only after the legacy table had no match for the
  hash, so here \"names a page\" means \"names a page that does not exist\"."
  [hash]
  (some? (re-find #"^#/[^?]" (str hash))))

(defn unknown-legacy-address?
  "The same test on the address of the page."
  []
  (unknown-legacy-hash? (some-> globals/location .-hash)))
