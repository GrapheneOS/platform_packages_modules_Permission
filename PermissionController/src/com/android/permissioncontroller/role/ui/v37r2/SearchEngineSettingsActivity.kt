/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.permissioncontroller.role.ui.v37r2

import android.app.Activity
import android.app.role.RoleManager
import android.content.Intent
import android.os.Bundle
import android.os.Process
import com.android.permissioncontroller.role.ui.DefaultAppActivity
import com.android.permissioncontroller.role.utils.RoleUiBehaviorUtils
import com.android.role.controller.model.Roles

/** A trampoline activity to open the default app settings screen for search engine role */
class SearchEngineSettingsActivity : Activity() {
    protected override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (android.permission.flags.Flags.searchEngineRoleEnabled()) {
            val user = Process.myUserHandle()
            val role = Roles.get(this)[RoleManager.ROLE_SEARCH_ENGINE]!!
            // Honor the role's manage intent so that this entry point behaves like the default
            // apps list, in particular for the choice screen blocking experience.
            val manageIntent = RoleUiBehaviorUtils.getManageIntentAsUser(role, user, this)

            val intent =
                manageIntent
                    ?: DefaultAppActivity.createIntent(RoleManager.ROLE_SEARCH_ENGINE, user, this)
            intent.addFlags(Intent.FLAG_ACTIVITY_FORWARD_RESULT)
            startActivity(intent)
        }

        finish()
    }
}
