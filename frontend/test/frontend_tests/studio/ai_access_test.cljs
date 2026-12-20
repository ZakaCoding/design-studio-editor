(ns frontend-tests.studio.ai-access-test
  (:require
   [app.main.ui.studio.ai-access :as aa]
   [cljs.test :as t :include-macros true]))

(def ^:private linked {:aiAccess true :connected true :assistant nil :apps []})
(def ^:private connected (assoc linked :apps [{:name "Claude" :access "write"}]))

(t/deftest page-view
  (t/is (= :loading (aa/page-view nil true)))
  ;; The server could not answer ({}), or the account has no AI access.
  (t/is (= :unavailable (aa/page-view {} true)))
  (t/is (= :unavailable (aa/page-view (assoc connected :aiAccess false) true)))
  (t/testing "the two steps stay until an AI app is connected"
    (t/is (= :steps (aa/page-view {:aiAccess true :connected false} nil)))
    (t/is (= :steps (aa/page-view linked true)))
    (t/is (= :steps (aa/page-view {:aiAccess true :connected true} true))))
  (t/testing "an app turns the page into the connected view"
    (t/is (= :connected (aa/page-view connected true)))
    (t/is (= :connected (aa/page-view connected nil))))
  (t/testing "turned off"
    (t/is (= :paused (aa/page-view connected false)))
    (t/is (= :steps (aa/page-view linked false)))))

(t/deftest manage-link
  (t/is (= "/studio/" aa/manage-uri)))
