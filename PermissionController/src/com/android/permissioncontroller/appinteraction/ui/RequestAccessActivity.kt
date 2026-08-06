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

import android.app.AppInteractionManager
import android.content.Intent
import android.os.Bundle
import android.os.RemoteCallback
import android.util.Log
import androidx.annotation.RequiresFlag
import androidx.fragment.app.FragmentActivity
import com.android.permissioncontroller.appinteraction.AppInteractionUtil

/** Activity to request App Interaction access for an interactor package over target packages. */
@RequiresFlag(android.permission.flags.Flags.FLAG_APP_INTERACTION_ACCESS_CONTROL_ENABLED)
class RequestAccessActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (!AppInteractionUtil.isAppInteractionUiEnabled(this)) {
            Log.w(
                LOG_TAG,
                "App interaction isn't enabled: Either the platform is not supported " +
                    "or the UI flag FLAG_APP_INTERACTION_ACCESS_CONTROL_ENABLED isn't enabled.",
            )
            setResultAndFinish(RESULT_CANCELED)
            return
        }

        val interactorPackageName =
            intent.getStringExtra(AppInteractionManager.EXTRA_INTERACTOR_PACKAGE_NAME)
        val targetPackageNames =
            intent.getStringArrayExtra(AppInteractionManager.EXTRA_TARGET_PACKAGE_NAMES)
        val remoteCallback =
            intent.getParcelableExtra(Intent.EXTRA_REMOTE_CALLBACK, RemoteCallback::class.java)

        if (
            interactorPackageName == null ||
                targetPackageNames.isNullOrEmpty() ||
                remoteCallback == null
        ) {
            Log.e(LOG_TAG, "Null interactor, targets, or remote callback.")
            setResultAndFinish(RESULT_CANCELED)
            return
        }

        if (savedInstanceState == null) {
            val fragment =
                RequestAccessFragment.newInstance(
                    interactorPackageName,
                    targetPackageNames,
                    remoteCallback,
                )
            supportFragmentManager.beginTransaction().add(android.R.id.content, fragment).commit()
        }
    }

    fun setResultAndFinish(resultCode: Int) {
        setResult(resultCode)
        finish()
    }

    companion object {
        private val LOG_TAG = RequestAccessActivity::class.java.simpleName
    }
}
