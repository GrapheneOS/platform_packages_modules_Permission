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
import android.app.Dialog
import android.content.DialogInterface
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.os.Process
import android.view.LayoutInflater
import android.widget.Button
import android.widget.ImageView
import android.widget.TextView
import androidx.fragment.app.DialogFragment
import androidx.lifecycle.Lifecycle.State
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.android.permissioncontroller.R
import com.android.permissioncontroller.appinteraction.domain.usecase.GetAppInteractionPackageInfoUseCaseImpl
import com.android.permissioncontroller.appinteraction.domain.usecase.v31.GetAppInteractionPackageInfoUseCase
import com.android.permissioncontroller.appinteraction.ui.viewmodel.RequestAccessViewModel
import com.android.permissioncontroller.appinteraction.ui.viewmodel.RequestAppFunctionAccessViewModelFactory
import com.android.permissioncontroller.common.model.Stateful
import com.android.permissioncontroller.pm.data.repository.v31.PackageRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class RequestAccessFragment : DialogFragment() {
    private lateinit var interactorPackageName: String
    private lateinit var targetPackageName: String

    private lateinit var viewModel: RequestAccessViewModel
    private lateinit var getAppFunctionPackageInfoUseCase: GetAppInteractionPackageInfoUseCase

    private lateinit var interactorIconView: ImageView
    private lateinit var targetIconView: ImageView
    private lateinit var titleTextView: TextView
    private lateinit var messageTextView: TextView
    private lateinit var positiveButton: Button
    private lateinit var negativeButton: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val arguments = arguments!!
        interactorPackageName = arguments.getString(INTERACTOR_PACKAGE_NAME)!!
        targetPackageName = arguments.getString(TARGET_PACKAGE_NAME)!!
    }

    override fun onStart() {
        super.onStart()

        val factory =
            RequestAppFunctionAccessViewModelFactory(
                requireActivity().getApplication(),
                interactorPackageName,
                targetPackageName,
            )

        viewModel = ViewModelProvider(this, factory).get(RequestAccessViewModel::class.java)

        val packageRepository = PackageRepository.createInstance(requireContext())
        getAppFunctionPackageInfoUseCase =
            GetAppInteractionPackageInfoUseCaseImpl(packageRepository)

        lifecycleScope.launch {
            lifecycle.repeatOnLifecycle(State.STARTED) {
                viewModel.uiStateFlow
                    .map { uiState ->
                        when (uiState) {
                            is Stateful.Failure -> Stateful.Failure(throwable = uiState.throwable)
                            is Stateful.Loading -> Stateful.Loading()
                            is Stateful.Success -> {
                                val interactorPackageInfo =
                                    getAppFunctionPackageInfoUseCase(
                                        uiState.value.interactorPackageName,
                                        requireContext(),
                                        Process.myUserHandle(),
                                    )!!
                                val targetPackageInfo =
                                    getAppFunctionPackageInfoUseCase(
                                        uiState.value.targetPackageName,
                                        requireContext(),
                                        Process.myUserHandle(),
                                    )!!
                                Stateful.Success(
                                    RequestAccessRichUiState(
                                        interactorPackageInfo.label,
                                        targetPackageInfo.label,
                                        interactorPackageInfo.icon,
                                        targetPackageInfo.icon,
                                        uiState.value.isRequestable,
                                    )
                                )
                            }
                        }
                    }
                    .flowOn(Dispatchers.Default)
                    .collect(::onUiStateChanged)
            }
        }
    }

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val activity = requireActivity()
        val view =
            LayoutInflater.from(activity)
                .inflate(R.layout.request_app_interaction_access_dialog, null)
                .apply {
                    interactorIconView = requireViewById<ImageView>(R.id.agent_icon)
                    targetIconView = requireViewById<ImageView>(R.id.target_icon)
                    titleTextView = requireViewById<TextView>(R.id.title)
                    messageTextView = requireViewById<TextView>(R.id.description)
                    positiveButton = requireViewById<Button>(R.id.allow_button)
                    negativeButton = requireViewById<Button>(R.id.dont_allow_button)
                }
        positiveButton.apply { setOnClickListener { onAppFunctionGrant() } }
        negativeButton.apply { setOnClickListener { dialog!!.cancel() } }
        return Dialog(activity).apply { setContentView(view) }
    }

    private fun onUiStateChanged(uiState: Stateful<RequestAccessRichUiState>) {
        if (uiState is Stateful.Loading || uiState is Stateful.Failure) {
            // TODO: We should show a loading indicator in the dialog when in loading state
            return
        }

        val uiData = uiState.value!!
        val title =
            getString(
                R.string.request_app_interaction_access_dialog_title,
                uiData.interactorLabel,
                uiData.targetLabel,
            )
        val message =
            getString(
                R.string.request_app_interaction_access_dialog_description,
                uiData.interactorLabel,
                uiData.targetLabel,
            )

        interactorIconView.setImageDrawable(uiData.interactorIcon)
        targetIconView.setImageDrawable(uiData.targetIcon)
        titleTextView.text = title
        messageTextView.text = message
    }

    fun onAppFunctionGrant() {
        viewModel.grantAccess()
        setResultAndFinish(Activity.RESULT_OK)
    }

    override fun onCancel(dialog: DialogInterface) {
        super.onCancel(dialog)
        setResultAndFinish(Activity.RESULT_CANCELED)
    }

    private fun setResultAndFinish(resultCode: Int) {
        val activity = requireActivity()
        activity.setResult(resultCode)
        activity.finish()
    }

    /** The data class for UI state of RequestAppFunctionAccess dialog. */
    data class RequestAccessRichUiState(
        val interactorLabel: String,
        val targetLabel: String,
        val interactorIcon: Drawable?,
        val targetIcon: Drawable?,
        val isRequestable: Boolean,
    )

    companion object {
        private const val INTERACTOR_PACKAGE_NAME = "INTERACTOR_PACKAGE_NAME"
        private const val TARGET_PACKAGE_NAME = "TARGET_PACKAGE_NAME"

        fun newInstance(
            interactorPackageName: String,
            targetPackageName: String,
        ): RequestAccessFragment {
            val fragment =
                RequestAccessFragment().apply {
                    arguments =
                        Bundle().apply {
                            putString(INTERACTOR_PACKAGE_NAME, interactorPackageName)
                            putString(TARGET_PACKAGE_NAME, targetPackageName)
                        }
                }
            return fragment
        }
    }
}
