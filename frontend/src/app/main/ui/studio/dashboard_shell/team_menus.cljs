;; This Source Code Form is subject to the terms of the Mozilla Public
;; License, v. 2.0. If a copy of the MPL was not distributed with this
;; file, You can obtain one at http://mozilla.org/MPL/2.0/.
;;
;; Copyright (c) KALEIDOS INC Sucursal en España SL
;; Copyright (c) ZakaCoding

(ns app.main.ui.studio.dashboard-shell.team-menus
  "The two team menus of Penpot 2.18.7's dashboard sidebar: the team list
  (`teams-selector-dropdown*`) and a team's actions
  (`team-options-dropdown*`).

  Penpot 2.19 replaced them with one two-column organization and team
  switcher. The Design Studio team switcher (P2, approved 18 Nov 2026) is
  built on these two lists, so they live on here, taken as they were in
  `app.main.ui.dashboard.sidebar` at 2.18.7 (with the Design Studio seams
  they already had). Changes upstream makes to team actions from 2.19 on
  have to be carried over by hand."
  (:require-macros [app.main.style :as stl])
  (:require
   [app.common.uuid :as uuid]
   [app.config :as cf]
   [app.main.data.common :as dcm]
   [app.main.data.modal :as modal]
   [app.main.data.notifications :as ntf]
   [app.main.data.team :as dtm]
   [app.main.store :as st]
   [app.main.ui.components.dropdown-menu :refer [dropdown-menu*
                                                 dropdown-menu-item*]]
   [app.main.ui.dashboard.subscription :refer [get-subscription-type
                                               menu-team-icon*]]
   [app.main.ui.dashboard.team-form]
   [app.main.ui.icons :as deprecated-icon]
   [app.util.dom :as dom]
   [app.util.i18n :refer [tr]]
   [beicon.v2.core :as rx]
   [rumext.v2 :as mf]))

(def ^:private tick-icon
  (deprecated-icon/icon-xref :tick (stl/css :tick-icon)))

(def ^:private add-icon
  (deprecated-icon/icon-xref :add (stl/css :add-icon)))

(mf/defc teams-selector-dropdown*
  [{:keys [team profile teams] :rest props}]
  (let [default-team-id (or (->> teams
                                 vals
                                 (filter :is-default)
                                 first
                                 :id)
                            (:default-team-id profile))

        teams (dissoc teams default-team-id)
        on-create-team-click
        (mf/use-fn
         (mf/deps team)
         (fn []
           (if (contains? cf/flags :admin-console)
             (st/emit! (dtm/check-and-create-team (:id team)))
             (st/emit! (modal/show :team-form {})))))

        on-team-click
        (mf/use-fn
         (fn [event]
           (let [team-id (-> (dom/get-current-target event)
                             (dom/get-data "value")
                             (uuid/parse))]
             (st/emit! (dcm/go-to-dashboard-recent :team-id team-id)))))]

    [:> dropdown-menu* props
     [:> dropdown-menu-item* {:on-click    on-team-click
                              :data-value  default-team-id
                              :class       (stl/css-case :team-dropdown-item true
                                                         :team-dropdown-item-no-logo (contains? cf/flags :admin-console))}
      (when-not (contains? cf/flags :admin-console)
        [:span {:class (stl/css :penpot-icon)} deprecated-icon/logo-icon])

      [:span {:class (stl/css :team-text)} (tr "dashboard.personal-projects")]
      (when (= default-team-id (:id team))
        tick-icon)]

     (when (and (contains? cf/flags :admin-console)
                (seq (remove :is-default (vals teams))))
       [:*
        [:hr {:role "separator" :class (stl/css :team-separator)}]
        [:li {:role "presentation" :class (stl/css :organization-section-label)}
         (tr "dashboard.section.teams")]])

     (for [team-item (remove :is-default (vals teams))]
       [:> dropdown-menu-item* {:on-click    on-team-click
                                :data-value  (:id team-item)
                                :class       (stl/css :team-dropdown-item)
                                :key         (str (:id team-item))}
        [:img {:src (cf/resolve-team-photo-url team-item)
               :class (stl/css :team-picture)
               :alt (:name team-item)}]

        (if (and (contains? cf/flags :subscriptions)
                 (#{"unlimited" "enterprise"} (get-subscription-type (:subscription team-item))))
          [:div  {:class (stl/css :team-text-with-icon)}
           [:span {:class (stl/css :team-text) :title (:name team-item)} (:name team-item)]
           [:> menu-team-icon* {:subscription-type (get-subscription-type (:subscription team-item))}]]
          [:span {:class (stl/css :team-text)
                  :title (:name team-item)} (:name team-item)])
        (when (= (:id team-item) (:id team))
          tick-icon)])


     [:hr {:role "separator" :class (stl/css :team-separator)}]
     [:> dropdown-menu-item* {:on-click    on-create-team-click
                              :class       (stl/css :team-dropdown-item :action)}
      [:span {:class (stl/css :icon-wrapper)} add-icon]
      [:span {:class (stl/css :team-text)} (tr "dashboard.create-new-team")]]]))

;; Design Studio seam (STUDIO-SEAMS.md): public, the Design Studio team
;; switcher (`studio.dashboard-shell.team-switch`) shows it in its menu.
(mf/defc team-options-dropdown*
  [{:keys [team profile] :rest props}]
  (let [go-members     #(st/emit! (dcm/go-to-dashboard-members))
        go-invitations #(st/emit! (dcm/go-to-dashboard-invitations))
        go-webhooks    #(st/emit! (dcm/go-to-dashboard-webhooks))
        go-settings    #(st/emit! (dcm/go-to-dashboard-settings))

        members        (get team :members)
        permissions    (get team :permissions)
        can-rename?    (or (:is-owner permissions)
                           (:is-admin permissions))

        on-success
        (fn []
          ;; FIXME: this should be handled in the event, not here
          (let [team-id (:default-team-id profile)]
            (rx/of (dcm/go-to-dashboard-recent :team-id team-id)
                   (modal/hide))))

        on-error
        (fn [error]
          (let [code (-> error ex-data :code)]
            (condp = code
              :only-owner-can-delete-team
              (rx/of (ntf/error (tr "errors.team-leave.only-owner-can-delete")))

              :no-enough-members-for-leave
              (rx/of (ntf/error (tr "errors.team-leave.insufficient-members")))

              :member-does-not-exist
              (rx/of (ntf/error (tr "errors.team-leave.member-does-not-exists")))

              :owner-cant-leave-team
              (rx/of (ntf/error (tr "errors.team-leave.owner-cant-leave")))

              (rx/throw error))))

        leave-fn
        (mf/use-fn
         (mf/deps on-success on-error)
         (fn [member-id]
           (let [params (cond-> {} (uuid? member-id) (assoc :reassign-to member-id))]
             (st/emit! (dtm/leave-current-team (with-meta params
                                                 {:on-success on-success
                                                  :on-error on-error}))))))
        delete-fn
        (mf/use-fn
         (mf/deps team on-success on-error)
         (fn []
           (st/emit! (dtm/delete-team (with-meta team {:on-success on-success
                                                       :on-error on-error})))))
        on-rename-clicked
        (mf/use-fn
         (mf/deps team)
         (fn []
           (st/emit! (modal/show :team-form {:team team}))))

        on-leave-clicked
        (mf/use-fn
         (mf/deps leave-fn)
         #(st/emit! (modal/show
                     {:type :confirm
                      :title (tr "modals.leave-confirm.title")
                      :message (tr "modals.leave-confirm.message")
                      :accept-label (tr "modals.leave-confirm.accept")
                      :on-accept leave-fn})))

        on-leave-as-owner-clicked
        (mf/use-fn
         (mf/deps team profile leave-fn)
         (fn []
           (st/emit! (dtm/fetch-members)
                     (modal/show
                      {:type :leave-and-reassign
                       :profile profile
                       :team team
                       :accept leave-fn}))))

        leave-and-close
        (mf/use-fn
         (mf/deps team delete-fn)
         #(st/emit! (modal/show
                     {:type :confirm
                      :title (tr "modals.leave-confirm.title")
                      :message  (tr "modals.leave-and-close-confirm.message" (:name team))
                      :scd-message (tr "modals.leave-and-close-confirm.hint")
                      :accept-label (tr "modals.leave-confirm.accept")
                      :on-accept delete-fn})))

        on-delete-clicked
        (mf/use-fn
         (mf/deps team delete-fn)
         (fn []
           ;; Fetch fresh team data to check current permission, then show appropriate modal
           (st/emit! (dtm/check-and-delete-team {:team-id (:id team)
                                                 :delete-fn delete-fn}))))]
    [:> dropdown-menu* props

     [:> dropdown-menu-item* {:on-click    go-members
                              :class       (stl/css :team-options-item)
                              :data-testid "team-members"}
      (tr "labels.members")]
     [:> dropdown-menu-item* {:on-click    go-invitations
                              :class       (stl/css :team-options-item)
                              :data-testid "team-invitations"}
      (tr "labels.invitations")]

     (when (contains? cf/flags :webhooks)
       [:> dropdown-menu-item* {:on-click go-webhooks
                                :class    (stl/css :team-options-item)}
        (tr "labels.webhooks")])

     [:> dropdown-menu-item* {:on-click    go-settings
                              :class       (stl/css :team-options-item)
                              :data-testid "team-settings"}
      (tr "labels.settings")]

     [:hr {:class (stl/css :team-option-separator)}]
     (when can-rename?
       [:> dropdown-menu-item* {:on-click    on-rename-clicked
                                :class       (stl/css :team-options-item)
                                :data-testid "rename-team"}
        (tr "labels.rename")])

     (cond
       (= (count members) 1)
       [:> dropdown-menu-item* {:on-click leave-and-close
                                :class    (stl/css :team-options-item)}
        (tr "dashboard.leave-team")]


       (get-in team [:permissions :is-owner])
       [:> dropdown-menu-item* {:on-click    on-leave-as-owner-clicked
                                :class       (stl/css :team-options-item)
                                :data-testid  "leave-team"}
        (tr "dashboard.leave-team")]

       (> (count members) 1)
       [:> dropdown-menu-item* {:on-click on-leave-clicked
                                :class    (stl/css :team-options-item)}
        (tr "dashboard.leave-team")])

     (when (get-in team [:permissions :is-owner])
       [:> dropdown-menu-item* {:on-click    on-delete-clicked
                                :class       (stl/css :team-options-item :warning)
                                :data-testid "delete-team"}
        (tr "dashboard.delete-team")])]))
