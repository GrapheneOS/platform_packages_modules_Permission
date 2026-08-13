/*
 * Copyright (C) 2025 The Android Open Source Project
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
package com.android.permissioncontroller.appinteraction.ui

import android.R
import android.app.AppInteractionManager
import android.os.Bundle
import android.os.Process
import android.util.Log
import com.android.permissioncontroller.appinteraction.AppInteractionUtil
import com.android.permissioncontroller.appinteraction.ui.handheld.TargetAccessFragment
import com.android.permissioncontroller.common.ui.SettingsActivity

/** Activity to manage app function target access. */
class TargetAccessActivity : SettingsActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (!AppInteractionUtil.isAppInteractionUiEnabled(this)) {
            Log.w(
                LOG_TAG,
                "App Function isn't enabled: Either the platform is not supported " +
                    "or the UI flag FLAG_APP_INTERACTION_ACCESS_CONTROL_ENABLED isn't enabled.",
            )
            finish()
            return
        }

        val targetPackageName: String? =
            intent.getStringExtra(AppInteractionManager.EXTRA_TARGET_PACKAGE_NAME)
        if (
            targetPackageName.isNullOrEmpty() ||
                !AppInteractionUtil.isValidTarget(targetPackageName, this)
        ) {
            Log.e(LOG_TAG, "Unknown/Invalid package: $targetPackageName")
            finish()
            return
        }

        val user = Process.myUserHandle()

        if (savedInstanceState == null) {
            val fragment = TargetAccessFragment.newInstance(targetPackageName, user)
            supportFragmentManager.beginTransaction().add(R.id.content, fragment).commit()
        }
    }

    companion object {
        private val LOG_TAG = TargetAccessActivity::class.java.simpleName
    }
}
