;; This Source Code Form is subject to the terms of the Mozilla Public
;; License, v. 2.0. If a copy of the MPL was not distributed with this
;; file, You can obtain one at http://mozilla.org/MPL/2.0/.
;;
;; Copyright (c) ZakaCoding

(ns app.main.ui.studio.last-file
  "The design this browser tab had open last, for the way back to it from
  Settings (\"Back to your design\").

  Only its ids are kept, in the storage of the tab, and they are read back
  as uuids or not at all. The workspace writes them once the file has
  loaded, and going back uses them up: a file that was deleted meanwhile
  leads to the \"not found\" page once, never in a circle, and after that
  the way out of Settings is \"Go to your files\"."
  (:require
   [app.common.uuid :as uuid]
   [app.main.data.common :as dcm]
   [app.main.data.team :as dtm]
   [app.main.refs :as refs]
   [app.main.store :as st]
   [app.main.ui.studio.shell-client :as shell]
   [app.util.i18n :refer [tr]]
   [rumext.v2 :as mf]))

(def ^:private storage-key "last-file")

(defn parse
  "`{:team-id :file-id :page-id}` from the stored value, or nil unless the
  team and the file are uuids. The page may be missing: the editor then
  opens the first one."
  [value]
  (when (object? value)
    (let [team-id (uuid/parse* (unchecked-get value "team"))
          file-id (uuid/parse* (unchecked-get value "file"))
          page-id (uuid/parse* (unchecked-get value "page"))]
      (when (and (some? team-id) (some? file-id))
        {:team-id team-id
         :file-id file-id
         :page-id page-id}))))

(defn unparse
  "What is stored for `parse` to read, or nil without a team and a file."
  [{:keys [team-id file-id page-id]}]
  (when (and (uuid? team-id) (uuid? file-id))
    #js {:team (str team-id)
         :file (str file-id)
         :page (when (uuid? page-id) (str page-id))}))

(defn remember!
  "Called by the workspace when a page of a file is on screen."
  [ids]
  (when-let [value (unparse ids)]
    (shell/store-set! :session storage-key value)))

(defn- open!
  [{:keys [team-id file-id page-id]}]
  (shell/store-remove! :session storage-key)
  (st/emit! (dcm/go-to-workspace :team-id team-id
                                 :file-id file-id
                                 :page-id page-id)))

(defn use-back
  "Hook: the way out of Settings, `{:design? :label :on-click}`. To the
  design this tab had open last, else to the member's files."
  []
  (let [target  (mf/with-memo []
                  (parse (shell/store-get :session storage-key)))
        profile (mf/deref refs/profile)
        team-id (or (dtm/get-last-team-id)
                    (:default-team-id profile))

        on-click
        (mf/use-fn
         (mf/deps target team-id)
         (fn [_]
           (if (some? target)
             (open! target)
             (st/emit! (dcm/go-to-dashboard-recent :team-id team-id)))))]

    {:design?  (some? target)
     :label    (if (some? target)
                 (tr "ds.back.design")
                 (tr "ds.back.files"))
     :on-click on-click}))
