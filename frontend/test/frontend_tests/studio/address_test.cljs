;; This Source Code Form is subject to the terms of the Mozilla Public
;; License, v. 2.0. If a copy of the MPL was not distributed with this
;; file, You can obtain one at http://mozilla.org/MPL/2.0/.
;;
;; Copyright (c) ZakaCoding

(ns frontend-tests.studio.address-test
  (:require
   [app.common.uuid :as uuid]
   [app.main.data.team :as dtm]
   [app.main.repo :as rp]
   [app.main.router :as rt]
   [app.main.store :as st]
   [app.main.ui.routes :as routes]
   [app.main.ui.studio.address :as address]
   [beicon.v2.core :as rx]
   [cljs.test :as t :include-macros true]
   [frontend-tests.helpers.mock :as mock]))

(t/deftest unknown-legacy-hash
  (t/testing "a hash of the old form that names a page"
    (t/is (address/unknown-legacy-hash? "#/nope"))
    (t/is (address/unknown-legacy-hash? "#/dashboard/nope?team-id=4947ad8d-2927-8038-8008-f34a7fc54c49"))
    (t/is (address/unknown-legacy-hash? "#/debug/playground")))
  (t/testing "the root, root links with parameters, and addresses without a hash"
    (t/is (not (address/unknown-legacy-hash? "#/")))
    (t/is (not (address/unknown-legacy-hash? "#/?template=https://example.com/a.penpot")))
    (t/is (not (address/unknown-legacy-hash? "#?template=https://example.com/a.penpot")))
    (t/is (not (address/unknown-legacy-hash? "#")))
    (t/is (not (address/unknown-legacy-hash? "#section")))
    (t/is (not (address/unknown-legacy-hash? "")))
    (t/is (not (address/unknown-legacy-hash? nil)))))

(defn- signed-in
  [team-id]
  (mock/stub
   (fn [command _]
     (case command
       :get-profile (rx/of {:id (uuid/next) :default-team-id team-id})
       :get-teams   (rx/of [{:id team-id}])))))

(t/deftest unknown-legacy-address-is-not-found-for-a-member
  (t/async done
    (let [team-id (uuid/next)
          events  (atom [])]
      (mock/with-mocks
        {rp/cmd!                         (signed-in team-id)
         dtm/get-last-team-id            (mock/stub (fn [] nil))
         address/unknown-legacy-address? (mock/stub (fn [] true))
         rt/assign-exception             (mock/stub (fn [error] [::exception error]))
         st/emit!                        (mock/stub (fn [& emitted] (swap! events into emitted)))}
        (fn [done']
          ;; `/#/nope`: no query, so no `screen`.
          (#'routes/on-query-navigate #{:dashboard-recent} "" false)
          (t/is (= [[::exception {:type :not-found}]] @events))
          (done'))
        done))))

(t/deftest unknown-legacy-address-still-sends-a-visitor-to-sign-in
  (t/async done
    (let [events (atom [])]
      (mock/with-mocks
        {rp/cmd!                         (mock/stub (fn [_ _] (rx/of {:id uuid/zero})))
         address/unknown-legacy-address? (mock/stub (fn [] true))
         st/emit!                        (mock/stub (fn [& emitted] (swap! events into emitted)))}
        (fn [done']
          (#'routes/on-query-navigate #{:auth-login} "" false)
          (t/is (= :auth-login (:id (some-> (first @events) deref))))
          (done'))
        done))))

(t/deftest the-root-still-opens-the-home-page
  (t/async done
    (let [team-id (uuid/next)
          events  (atom [])]
      (mock/with-mocks
        {rp/cmd!                         (signed-in team-id)
         dtm/get-last-team-id            (mock/stub (fn [] nil))
         address/unknown-legacy-address? (mock/stub (fn [] false))
         st/emit!                        (mock/stub (fn [& emitted] (swap! events into emitted)))}
        (fn [done']
          (#'routes/on-query-navigate #{:dashboard-recent} "" false)
          (let [{:keys [id params]} (some-> (first @events) deref)]
            (t/is (= :dashboard-recent id))
            (t/is (= team-id (:team-id params))))
          (done'))
        done))))
