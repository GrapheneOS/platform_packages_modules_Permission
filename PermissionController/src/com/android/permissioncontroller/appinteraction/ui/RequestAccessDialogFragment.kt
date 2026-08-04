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

package com.android.permissioncontroller.appinteraction.ui

import android.app.AppInteractionManager
import android.app.Dialog
import android.content.DialogInterface
import android.os.Bundle
import android.text.Html
import android.view.LayoutInflater
import android.widget.Button
import android.widget.ImageView
import android.widget.TextView
import androidx.annotation.RequiresFlag
import androidx.fragment.app.DialogFragment
import androidx.lifecycle.ViewModelProvider
import com.android.permissioncontroller.R
import com.android.permissioncontroller.appinteraction.ui.viewmodel.RequestAccessViewModel
import com.android.permissioncontroller.appinteraction.ui.viewmodel.RequestAccessViewModelFactory
import com.android.permissioncontroller.appinteraction.util.AppInteractionManagerCompat

/** Dialog fragment that presents consent UI for a single target package. */
@RequiresFlag(android.permission.flags.Flags.FLAG_APP_INTERACTION_ACCESS_CONTROL_ENABLED)
class RequestAccessDialogFragment : DialogFragment() {
    private lateinit var viewModel: RequestAccessViewModel

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val arguments = requireArguments()
        val interactorPackageName = arguments.getString(EXTRA_INTERACTOR_PACKAGE_NAME)!!
        val targetPackageName = arguments.getString(EXTRA_TARGET_PACKAGE_NAME)!!

        val factory =
            RequestAccessViewModelFactory(
                requireActivity().application,
                interactorPackageName,
                targetPackageName,
            )
        viewModel = ViewModelProvider(this, factory)[RequestAccessViewModel::class.java]

        if (viewModel.uiState == null) {
            showsDialog = false
            onConsentResult(AppInteractionManager.REQUEST_ACCESS_RESULT_DENIED)
        }
    }

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val activity = requireActivity()
        val view =
            LayoutInflater.from(activity)
                .inflate(R.layout.request_app_interaction_access_dialog, null)

        val interactorIconView = view.requireViewById<ImageView>(R.id.interactor_icon)
        val targetIconView = view.requireViewById<ImageView>(R.id.target_icon)
        val titleView = view.requireViewById<TextView>(R.id.title)
        val descriptionView = view.requireViewById<TextView>(R.id.description)
        val alwaysAllowButton = view.requireViewById<Button>(R.id.always_allow_button)
        val onlyThisTimeButton = view.requireViewById<Button>(R.id.only_this_time_button)
        val dontAllowButton = view.requireViewById<Button>(R.id.dont_allow_button)

        val uiState = viewModel.uiState!!
        val interactorPackageInfo = uiState.interactorPackageInfo
        val targetPackageInfo = uiState.targetPackageInfo

        val interactorLabel = Html.escapeHtml(interactorPackageInfo.label)
        val targetLabel = Html.escapeHtml(targetPackageInfo.label)
        val title =
            getString(
                R.string.request_app_interaction_access_dialog_title,
                interactorLabel,
                targetLabel,
            )
        val message =
            getString(
                R.string.request_app_interaction_access_dialog_description,
                interactorLabel,
                targetLabel,
            )

        interactorIconView.setImageDrawable(interactorPackageInfo.icon)
        targetIconView.setImageDrawable(targetPackageInfo.icon)
        titleView.text = Html.fromHtml(title, Html.FROM_HTML_MODE_LEGACY)
        descriptionView.text = Html.fromHtml(message, Html.FROM_HTML_MODE_LEGACY)

        alwaysAllowButton.setOnClickListener {
            onConsentResult(AppInteractionManager.REQUEST_ACCESS_RESULT_ALLOWED)
        }
        onlyThisTimeButton.setOnClickListener {
            onConsentResult(AppInteractionManager.REQUEST_ACCESS_RESULT_ONE_TIME)
        }
        dontAllowButton.setOnClickListener {
            onConsentResult(AppInteractionManager.REQUEST_ACCESS_RESULT_DENIED)
        }

        return Dialog(activity).apply { setContentView(view) }
    }

    private fun onConsentResult(targetAccessResult: Int) {
        dismiss()
        (requireParentFragment() as RequestAccessFragment).onTargetConsentResult(targetAccessResult)
    }

    override fun onCancel(dialog: DialogInterface) {
        super.onCancel(dialog)

        (requireParentFragment() as RequestAccessFragment).onTargetConsentResult(
            AppInteractionManagerCompat.REQUEST_ACCESS_RESULT_SKIPPED
        )
    }

    companion object {
        private val EXTRA_INTERACTOR_PACKAGE_NAME =
            "${RequestAccessDialogFragment::class.java.name}.extra.INTERACTOR_PACKAGE_NAME"
        private val EXTRA_TARGET_PACKAGE_NAME =
            "${RequestAccessDialogFragment::class.java.name}.extra.TARGET_PACKAGE_NAME"

        fun newInstance(
            interactorPackageName: String,
            targetPackageName: String,
        ): RequestAccessDialogFragment =
            RequestAccessDialogFragment().apply {
                arguments =
                    Bundle().apply {
                        putString(EXTRA_INTERACTOR_PACKAGE_NAME, interactorPackageName)
                        putString(EXTRA_TARGET_PACKAGE_NAME, targetPackageName)
                    }
            }
    }
}
