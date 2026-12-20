;; This Source Code Form is subject to the terms of the Mozilla Public
;; License, v. 2.0. If a copy of the MPL was not distributed with this
;; file, You can obtain one at http://mozilla.org/MPL/2.0/.
;;
;; Copyright (c) ZakaCoding

(ns frontend-tests.studio.last-file-test
  "\"Back to your design\": what the tab remembers is read back as ids or not
  at all."
  (:require
   [app.common.uuid :as uuid]
   [app.main.ui.studio.last-file :as last-file]
   [cljs.test :as t :include-macros true]))

(def ^:private team-id (uuid/next))
(def ^:private file-id (uuid/next))
(def ^:private page-id (uuid/next))

(defn- stored
  "As it comes back from the storage of the tab."
  [value]
  (js/JSON.parse (js/JSON.stringify value)))

(t/deftest remembers-ids
  (let [ids {:team-id team-id :file-id file-id :page-id page-id}]
    (t/is (= ids (last-file/parse (stored (last-file/unparse ids)))))
    (t/testing "the page is optional"
      (t/is (= (assoc ids :page-id nil)
               (last-file/parse (stored (last-file/unparse (dissoc ids :page-id)))))))
    (t/testing "nothing is stored without a team and a file"
      (t/is (nil? (last-file/unparse (dissoc ids :team-id))))
      (t/is (nil? (last-file/unparse (dissoc ids :file-id))))
      (t/is (nil? (last-file/unparse (assoc ids :file-id (str file-id))))))))

(t/deftest only-uuids-come-back
  (let [team (str team-id)
        file (str file-id)]
    (doseq [value [nil
                   "x"
                   7
                   #js []
                   #js {}
                   #js {:team team}
                   #js {:file file}
                   #js {:team team :file "../../settings"}
                   #js {:team "javascript:alert(1)" :file file}
                   #js {:team team :file #js {:id file}}]]
      (t/is (nil? (last-file/parse value))))
    (t/testing "a bad page id is dropped, the file still opens"
      (t/is (= {:team-id team-id :file-id file-id :page-id nil}
               (last-file/parse #js {:team team :file file :page "x"}))))))
