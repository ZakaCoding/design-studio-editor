;; This Source Code Form is subject to the terms of the Mozilla Public
;; License, v. 2.0. If a copy of the MPL was not distributed with this
;; file, You can obtain one at http://mozilla.org/MPL/2.0/.
;;
;; Copyright (c) ZakaCoding

(ns frontend-tests.studio.font-search-test
  (:require
   [app.common.data :as d]
   [app.common.fonts :as cfnt]
   [app.main.fonts :as fonts]
   [app.plugins.fonts :as plugin-fonts]
   [cljs.test :as t :include-macros true]))

(def ^:private plugin-id "00000000-0000-0000-0000-000000000000")

(def ^:private installed
  [{:id "gfont-inter-tight" :name "Inter Tight"}
   {:id "gfont-playfair-display-sc" :name "Playfair Display SC"}
   {:id "gfont-inter" :name "Inter"}
   {:id "gfont-roboto-mono" :name "Roboto Mono"}
   {:id "gfont-playfair-display" :name "Playfair Display"}
   {:id "custom-no-name" :name nil}])

(defn- names
  [query]
  (mapv :name (plugin-fonts/search-fonts installed :name query)))

(t/deftest the-closest-font-comes-first
  (t/is (= ["Inter" "Inter Tight"] (names "Inter")))
  (t/is (= ["Playfair Display" "Playfair Display SC"] (names "playfair display")))
  (t/testing "spaces around the name do not matter, a partial name still works"
    (t/is (= ["Inter" "Inter Tight"] (names " inter ")))
    (t/is (= ["Roboto Mono"] (names "Roboto"))))
  (t/testing "ids are searched the same way"
    (t/is (= "gfont-inter" (:id (first (plugin-fonts/search-fonts installed :id "inter"))))))
  (t/is (= [] (names "Comic Papyrus"))))

(t/deftest the-google-catalog-gives-the-font-that-was-asked-for
  (doseq [family ["Inter" "Roboto" "Playfair Display" "Noto Sans" "Montserrat"]]
    (t/is (= family (:name (first (plugin-fonts/search-fonts cfnt/catalog :name family)))))))

(t/deftest the-plugin-api-uses-the-search
  (with-redefs [fonts/fontsdb (atom (d/index-by :id installed))]
    (let [^js api (plugin-fonts/fonts-subcontext plugin-id)]
      (t/is (= "Inter" (.-name ^js (.findByName api "Inter"))))
      (t/is (= "Inter" (.-name ^js (aget (.findAllByName api "Inter") 0))))
      (t/is (= "gfont-inter" (.-fontId ^js (.findById api "gfont-inter"))))
      (t/is (= "gfont-inter" (.-fontId ^js (aget (.findAllById api "gfont-inter") 0))))
      (t/is (nil? (.findByName api "Comic Papyrus")))
      (t/is (zero? (alength (.findAllByName api "Comic Papyrus")))))))
