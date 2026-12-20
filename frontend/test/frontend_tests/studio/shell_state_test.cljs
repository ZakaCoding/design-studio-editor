(ns frontend-tests.studio.shell-state-test
  (:require
   [app.main.ui.studio.plans :as plans]
   [app.main.ui.studio.shell-state :as ss]
   [app.util.http :as http]
   [beicon.v2.core :as rx]
   [cljs.test :as t :include-macros true]
   [frontend-tests.helpers.mock :as mock]))

(t/deftest what-a-refresh-leaves
  (let [good {:aiAccess true :connected true :apps []}]
    (t/testing "a new answer replaces the old one"
      (t/is (= good (ss/next-state nil good)))
      (t/is (= good (ss/next-state {} good)))
      (t/is (= {:aiAccess false} (ss/next-state good {:aiAccess false}))))
    (t/testing "the same answer is the same value: nothing renders again"
      (t/is (identical? good (ss/next-state good (into {} good)))))
    (t/testing "a failed request keeps the last good answer"
      (t/is (identical? good (ss/next-state good nil))))
    (t/testing "and is \"cannot say\" when there was none"
      (t/is (= {} (ss/next-state nil nil)))
      (t/is (= {} (ss/next-state {} nil))))))

(t/deftest one-request-at-a-time
  (let [asked   (atom [])
        answer! (fn [n response]
                  (let [subject (nth @asked n)]
                    (rx/push! subject response)
                    (rx/end! subject)))]
    (with-redefs [http/send! (mock/stub (fn [_]
                                          (let [subject (rx/subject)]
                                            (swap! asked conj subject)
                                            subject)))]
      (ss/refresh!)
      (ss/refresh!)
      (ss/refresh!)
      (t/is (= 1 (count @asked)) "calls made meanwhile share the answer")
      (answer! 0 {:status 200 :body #js {:aiAccess true}})
      (t/is (= 1 (count @asked)))

      (ss/refresh!)
      (t/is (= 2 (count @asked)) "answered: the next call asks again")
      (ss/refresh-after-change!)
      (ss/refresh-after-change!)
      (t/is (= 2 (count @asked)))
      (answer! 1 {:status 503 :body nil})
      (t/is (= 3 (count @asked)) "once more after a change, also after a failure")
      (answer! 2 {:status 200 :body #js {:aiAccess true}})
      (t/is (= 3 (count @asked))))))

(t/deftest open-signup-detection
  (t/is (true? (ss/open? {:open true})))
  (t/is (false? (ss/open? {:open false})))
  (t/is (false? (ss/open? {})))
  (t/is (false? (ss/open? nil))))

(t/deftest password-wording
  ;; Open sign-up account without ZakaCoding ID: the plain "this is your password" note.
  (t/is (false? (boolean (ss/backup? {:open true :sso false}))))
  ;; Invited member who also has ZakaCoding ID: backup wording.
  (t/is (true? (boolean (ss/backup? {:open true :sso true}))))
  (t/is (true? (boolean (ss/backup? {:open false :sso false}))))
  ;; The server could not answer ({}): backup wording, as the overlay did.
  (t/is (true? (boolean (ss/backup? {})))))

(t/deftest plan-summary
  (t/is (= [:free :monthly :lifetime] (mapv :id plans/plans)))
  (t/is (= "/studio/craft/plans" plans/plans-uri)))

(t/deftest plan-prices
  (let [usd {:currency "USD"
             :monthly {:priceUsdCents 549 :credits 1000}
             :lifetime {:priceUsdCents 8249 :paused false :credits 1000}}
        idr {:currency "IDR"
             :monthly {:priceIdr 99000 :credits 1000}
             :lifetime {:priceIdr 1490000 :paused true :credits 1000}}]
    (t/is (= "US$5.49" (plans/format-price "USD" {:priceUsdCents 549})))
    (t/is (= "US$82.49" (plans/format-price "USD" {:priceUsdCents 8249})))
    (t/is (= "US$5.00" (plans/format-price "USD" {:priceUsdCents 500})))
    (t/is (= "Rp99.000" (plans/format-price "IDR" {:priceIdr 99000})))
    (t/is (= "Rp1.490.000" (plans/format-price "IDR" {:priceIdr 1490000})))
    (t/is (= "Rp500" (plans/format-price "IDR" {:priceIdr 500})))
    (t/is (nil? (plans/format-price "USD" {})))
    (t/is (= {:amount "US$5.49"} (plans/plan-price usd :monthly)))
    (t/is (= {:amount "US$82.49"} (plans/plan-price usd :lifetime)))
    (t/is (= {:amount "Rp99.000"} (plans/plan-price idr :monthly)))
    ;; Lifetime paused: "Opening soon" instead of a price.
    (t/is (= {:soon true} (plans/plan-price idr :lifetime)))
    (t/is (nil? (plans/plan-price usd :free)))))

(t/deftest plan-prices-unavailable
  ;; Sales off (plans null) or state unavailable ({} / nil): no prices at all.
  (doseq [st [nil {} {:plans nil}]]
    (doseq [id [:free :monthly :lifetime]]
      (t/is (nil? (plans/plan-price (:plans st) id))))))
