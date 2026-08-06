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

import android.app.Activity
import android.app.AppInteractionManager
import android.os.Bundle
import android.os.RemoteCallback
import androidx.annotation.RequiresFlag
import androidx.fragment.app.Fragment
import com.android.permissioncontroller.appinteraction.util.AppInteractionManagerCompat

/** Headless fragment to manage multi-target access request dialogs. */
@RequiresFlag(android.permission.flags.Flags.FLAG_APP_INTERACTION_ACCESS_CONTROL_ENABLED)
class RequestAccessFragment : Fragment() {
    private lateinit var interactorPackageName: String
    private lateinit var targetPackageNames: Array<String>
    private lateinit var remoteCallback: RemoteCallback
    private lateinit var results: IntArray
    private var currentTargetIndex = 0
    private var remoteCallbackSent = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val arguments = requireArguments()
        interactorPackageName = arguments.getString(EXTRA_INTERACTOR_PACKAGE_NAME)!!
        targetPackageNames = arguments.getStringArray(EXTRA_TARGET_PACKAGE_NAMES)!!
        remoteCallback =
            arguments.getParcelable(EXTRA_REMOTE_CALLBACK, RemoteCallback::class.java)!!
        results =
            savedInstanceState?.getIntArray(KEY_ACCESS_RESULTS)
                ?: IntArray(targetPackageNames.size) {
                    AppInteractionManagerCompat.REQUEST_ACCESS_RESULT_SKIPPED
                }
        currentTargetIndex = savedInstanceState?.getInt(KEY_CURRENT_TARGET_INDEX) ?: 0

        if (savedInstanceState == null) {
            showNextDialog()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)

        outState.putIntArray(KEY_ACCESS_RESULTS, results)
        outState.putInt(KEY_CURRENT_TARGET_INDEX, currentTargetIndex)
    }

    fun onTargetConsentResult(targetAccessResult: Int) {
        results[currentTargetIndex] = targetAccessResult
        currentTargetIndex++
        val isCanceled =
            targetAccessResult == AppInteractionManager.REQUEST_ACCESS_RESULT_DENIED ||
                targetAccessResult == AppInteractionManagerCompat.REQUEST_ACCESS_RESULT_SKIPPED
        when {
            isCanceled -> finishFlow(Activity.RESULT_CANCELED)
            currentTargetIndex >= targetPackageNames.size -> finishFlow(Activity.RESULT_OK)
            else -> showNextDialog()
        }
    }

    private fun showNextDialog() {
        if (currentTargetIndex < targetPackageNames.size) {
            val targetPackageName = targetPackageNames[currentTargetIndex]
            val dialogFragment =
                RequestAccessDialogFragment.newInstance(interactorPackageName, targetPackageName)
            dialogFragment.show(childFragmentManager, null)
        }
    }

    private fun finishFlow(resultCode: Int) {
        sendRemoteCallbackResult()
        (requireActivity() as RequestAccessActivity).setResultAndFinish(resultCode)
    }

    private fun sendRemoteCallbackResult() {
        if (!::remoteCallback.isInitialized || remoteCallbackSent) {
            return
        }
        remoteCallbackSent = true
        val bundle =
            Bundle().apply {
                putIntArray(
                    AppInteractionManager.EXTRA_REQUEST_APP_INTERACTION_ACCESS_RESULT,
                    results,
                )
            }
        remoteCallback.sendResult(bundle)
    }

    companion object {
        private val EXTRA_INTERACTOR_PACKAGE_NAME =
            "${RequestAccessFragment::class.java.name}.extra.INTERACTOR_PACKAGE_NAME"
        private val EXTRA_TARGET_PACKAGE_NAMES =
            "${RequestAccessFragment::class.java.name}.extra.TARGET_PACKAGE_NAMES"
        private val EXTRA_REMOTE_CALLBACK =
            "${RequestAccessFragment::class.java.name}.extra.REMOTE_CALLBACK"
        private val KEY_ACCESS_RESULTS =
            "${RequestAccessFragment::class.java.name}.key.ACCESS_RESULTS"
        private val KEY_CURRENT_TARGET_INDEX =
            "${RequestAccessFragment::class.java.name}.key.CURRENT_TARGET_INDEX"

        fun newInstance(
            interactorPackageName: String,
            targetPackageNames: Array<String>,
            remoteCallback: RemoteCallback,
        ): RequestAccessFragment =
            RequestAccessFragment().apply {
                arguments =
                    Bundle().apply {
                        putString(EXTRA_INTERACTOR_PACKAGE_NAME, interactorPackageName)
                        putStringArray(EXTRA_TARGET_PACKAGE_NAMES, targetPackageNames)
                        putParcelable(EXTRA_REMOTE_CALLBACK, remoteCallback)
                    }
            }
    }
}
