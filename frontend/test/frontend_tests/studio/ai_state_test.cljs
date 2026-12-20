;; This Source Code Form is subject to the terms of the Mozilla Public
;; License, v. 2.0. If a copy of the MPL was not distributed with this
;; file, You can obtain one at http://mozilla.org/MPL/2.0/.
;;
;; Copyright (c) ZakaCoding

(ns frontend-tests.studio.ai-state-test
  "\"Is my AI connected?\": one answer for Settings, the dashboard and the
  editor. Step 1 (the editor link) is never \"connected\"."
  (:require
   [app.main.ui.studio.ai-state :as ai]
   [cljs.test :as t :include-macros true]))

(def ^:private claude {:name "Claude" :access "write"})
(def ^:private codex {:name "Codex" :access "read"})

(def ^:private fresh {:aiAccess true :connected false :assistant nil :apps []})
(def ^:private linked (assoc fresh :connected true))
(def ^:private connected (assoc linked :assistant claude :apps [claude codex]))

(t/deftest three-states
  (t/testing "step 1 open"
    (t/is (= :not-started (ai/status fresh nil)))
    (t/is (= :not-started (ai/status fresh true))))
  (t/testing "step 1 done, no AI app: 1 of 2, not connected"
    (t/is (= :tab-ready (ai/status linked nil)))
    (t/is (= :tab-ready (ai/status linked true)))
    (t/is (= :tab-ready (ai/status (dissoc linked :apps :assistant) true))))
  (t/testing "an AI app is authorised"
    (t/is (= :app-connected (ai/status connected nil)))
    (t/is (= :app-connected (ai/status connected true)))
    (t/is (= :app-connected (ai/status (dissoc connected :apps) true))))
  (t/testing "an app without the editor link reaches nothing"
    (t/is (= :not-started (ai/status (assoc connected :connected false) true))))
  (t/testing "AI turned off in this account"
    (t/is (= :not-started (ai/status linked false)))
    (t/is (= :not-started (ai/status connected false)))))

(t/deftest unknown-is-no-state
  (t/is (nil? (ai/status nil true)))
  ;; Studio could not answer, or the account has no AI access.
  (t/is (nil? (ai/status {} true)))
  (t/is (nil? (ai/status (assoc connected :aiAccess false) true))))

(t/deftest only-real-apps
  (t/is (= [claude codex] (ai/apps connected)))
  (t/is (= [claude] (ai/apps {:assistant claude})))
  (t/is (= [claude] (ai/apps {:assistant claude :apps []})))
  (t/is (= [codex] (ai/apps {:apps [{} {:name " "} {:access "read"} "x" codex]})))
  (doseq [state [nil {} linked {:apps "x"} {:apps [{}]} {:assistant {:access "read"}}]]
    (t/is (= [] (ai/apps state)))))

(t/deftest who-may-still-connect
  (t/is (true? (ai/app-awaited? (ai/summary nil nil))))
  (t/is (true? (ai/app-awaited? (ai/summary {} nil))))
  (t/is (true? (ai/app-awaited? (ai/summary linked true))))
  (t/is (false? (ai/app-awaited? (ai/summary connected true))))
  (t/is (false? (ai/app-awaited? (ai/summary {:aiAccess false} true)))))

(t/deftest app-access
  (t/is (true? (ai/can-edit? claude)))
  (t/is (true? (ai/can-edit? {:name "Claude" :access "edit"})))
  (t/is (false? (ai/can-edit? codex)))
  (t/is (false? (ai/can-edit? {:name "Claude"}))))

(t/deftest this-tab
  (let [ready {:enabled true :token-valid true}]
    (t/is (= :here (ai/tab-status (assoc ready :connection-status "connected"))))
    (t/is (= :joining (ai/tab-status ready)))
    (t/is (= :joining (ai/tab-status {:enabled true})))
    (t/is (= :joining (ai/tab-status (assoc ready :connection-status "connecting"))))
    (t/is (= :away (ai/tab-status (assoc ready :connection-status "disconnected"))))
    (t/is (= :away (ai/tab-status (assoc ready :connection-status "error"))))
    (t/is (= :away (ai/tab-status {:enabled true :token-valid false})))
    (t/is (= :away (ai/tab-status {:enabled false})))
    (t/is (= :away (ai/tab-status nil)))))

(t/deftest pill-is-green-for-an-app-that-reaches-this-tab
  (let [tabs [:here :joining :away]]
    (t/is (= [:on :joining :away] (mapv #(ai/pill :app-connected %) tabs)))
    (t/testing "the tab alone is never green"
      (t/is (= [:waiting :waiting :waiting] (mapv #(ai/pill :tab-ready %) tabs)))
      (t/is (= [:idle :idle :idle] (mapv #(ai/pill :not-started %) tabs)))
      (t/is (= [:unknown :unknown :unknown] (mapv #(ai/pill nil %) tabs))))))

(t/deftest dates
  (t/is (nil? (ai/ago nil)))
  (t/is (nil? (ai/ago "no date")))
  (t/is (string? (ai/ago (js/Date.now))))
  (t/is (nil? (ai/short-date nil)))
  (t/is (string? (ai/short-date "2026-12-20T10:00:00.000Z"))))
