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

import android.content.Context
import android.content.Intent
import android.graphics.drawable.Drawable
import android.icu.text.Collator
import android.os.Bundle
import android.os.Process
import android.util.Log
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle.State
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.preference.Preference
import androidx.preference.PreferenceCategory
import androidx.preference.PreferenceFragmentCompat
import androidx.preference.PreferenceGroup
import androidx.preference.PreferenceScreen
import com.android.permissioncontroller.R
import com.android.permissioncontroller.appinteraction.domain.model.v31.AppInteractionPackageInfo
import com.android.permissioncontroller.appinteraction.domain.usecase.GetAppInteractionPackageInfoUseCaseImpl
import com.android.permissioncontroller.appinteraction.domain.usecase.v31.GetAppInteractionPackageInfoUseCase
import com.android.permissioncontroller.appinteraction.ui.viewmodel.TargetAccessViewModel
import com.android.permissioncontroller.appinteraction.ui.viewmodel.TargetAccessViewModelFactory
import com.android.permissioncontroller.common.model.Stateful
import com.android.permissioncontroller.pm.data.repository.v31.PackageRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Child fragment for modifying interactor access of target apps.
 *
 * <p>
 * Must be added as a child fragment and its parent fragment must be a {@link
 * PreferenceFragmentCompat} that implements {@link Parent}.
 *
 * @param <PF> type of the parent fragment
 */
class TargetAccessChildFragment<PF>() : Fragment(), Preference.OnPreferenceClickListener
    where PF : PreferenceFragmentCompat, PF : TargetAccessChildFragment.Parent {
    private lateinit var targetPackageName: String

    private lateinit var viewModel: TargetAccessViewModel
    private lateinit var getAppFunctionPackageInfoUseCase: GetAppInteractionPackageInfoUseCase
    private lateinit var interactorListComparator: Comparator<AppInteractionPackageInfo>

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        targetPackageName = arguments!!.getString(Intent.EXTRA_PACKAGE_NAME)!!

        val factory = TargetAccessViewModelFactory(requireActivity().application, targetPackageName)
        viewModel = ViewModelProvider(this, factory).get(TargetAccessViewModel::class.java)

        val packageRepository = PackageRepository.createInstance(requireContext())
        getAppFunctionPackageInfoUseCase =
            GetAppInteractionPackageInfoUseCaseImpl(packageRepository)

        val collator =
            Collator.getInstance(
                requireActivity().application.resources.configuration.getLocales().get(0)
            )
        interactorListComparator = compareBy(collator) { it.label }

        val preferenceFragment = requirePreferenceFragment()
        preferenceFragment.lifecycleScope.launch {
            preferenceFragment.lifecycle.repeatOnLifecycle(State.STARTED) {
                viewModel.uiStateFlow
                    .map { uiState ->
                        when (uiState) {
                            is Stateful.Failure -> Stateful.Failure(throwable = uiState.throwable)
                            is Stateful.Loading -> Stateful.Loading()
                            is Stateful.Success -> {
                                val targetPackageInfo =
                                    getAppFunctionPackageInfoUseCase(
                                        uiState.value.targetPackageName,
                                        requireContext(),
                                        Process.myUserHandle(),
                                    )!!
                                val allowedInteractorPackageInfos =
                                    uiState.value.allowedInteractorPackageNames
                                        .map {
                                            getAppFunctionPackageInfoUseCase(
                                                it,
                                                requireContext(),
                                                Process.myUserHandle(),
                                            )!!
                                        }
                                        .sortedWith(interactorListComparator)
                                val notAllowedInteractorPackageInfos =
                                    uiState.value.notAllowedInteractorPackageNames
                                        .map {
                                            getAppFunctionPackageInfoUseCase(
                                                it,
                                                requireContext(),
                                                Process.myUserHandle(),
                                            )!!
                                        }
                                        .sortedWith(interactorListComparator)
                                Stateful.Success(
                                    TargetAccessRichUiState(
                                        targetPackageInfo,
                                        allowedInteractorPackageInfos,
                                        notAllowedInteractorPackageInfos,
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

    private fun onUiStateChanged(uiState: Stateful<TargetAccessRichUiState>) {
        if (uiState is Stateful.Loading) {
            // do nothing
            return
        } else if (uiState is Stateful.Failure) {
            Log.e(LOG_TAG, "Failed to load interactor list", uiState.throwable)
        }

        val preferenceFragment = requirePreferenceFragment()
        val preferenceManager = preferenceFragment.preferenceManager
        var preferenceScreen = preferenceFragment.preferenceScreen
        val context = preferenceManager.context
        val oldPreferences = mutableMapOf<String, Preference>()

        var oldAllowedInteractorsPreferenceCategory: PreferenceCategory? = null
        var oldNotAllowedInteractorsPreferenceCategory: PreferenceCategory? = null
        val oldInteractorsPreferences = mutableMapOf<String, Preference>()

        if (preferenceScreen == null) {
            preferenceScreen = preferenceManager.createPreferenceScreen(context)
            preferenceFragment.preferenceScreen = preferenceScreen
        } else {
            oldAllowedInteractorsPreferenceCategory =
                preferenceScreen.findPreference(PREFERENCE_KEY_ALLOWED_CATEGORY)
            clearPreferenceCategory(
                oldAllowedInteractorsPreferenceCategory,
                oldInteractorsPreferences,
            )

            oldNotAllowedInteractorsPreferenceCategory =
                preferenceScreen.findPreference(PREFERENCE_KEY_NOT_ALLOWED_CATEGORY)
            clearPreferenceCategory(
                oldNotAllowedInteractorsPreferenceCategory,
                oldInteractorsPreferences,
            )

            clearPreferences(preferenceScreen, oldPreferences)
        }

        val targetLabel = uiState.value?.targetPackageInfo?.label ?: targetPackageName
        val targetIcon = uiState.value?.targetPackageInfo?.icon
        val allowedInteractors = uiState.value?.allowedInteractorPackageInfos ?: emptyList()
        val notAllowedInteractors = uiState.value?.notAllowedInteractorPackageInfos ?: emptyList()

        addHeaderPreference(preferenceScreen, targetLabel, targetIcon, oldPreferences)
        addAllowedInteractorsPreferenceCategory(
            oldAllowedInteractorsPreferenceCategory,
            preferenceScreen,
            allowedInteractors,
            oldInteractorsPreferences,
            context,
        )
        addNotAllowedInteractorsPreferenceCategory(
            oldNotAllowedInteractorsPreferenceCategory,
            preferenceScreen,
            notAllowedInteractors,
            oldInteractorsPreferences,
            context,
        )

        preferenceFragment.onPreferenceScreenChanged()
    }

    private fun clearPreferenceCategory(
        preferenceCategory: PreferenceCategory?,
        oldPreferences: MutableMap<String, Preference>,
    ) {
        if (preferenceCategory == null) {
            return
        }
        clearPreferences(preferenceCategory, oldPreferences)
        preferenceCategory.parent?.removePreference(preferenceCategory)
        preferenceCategory.order = Preference.DEFAULT_ORDER
    }

    private fun clearPreferences(
        preferenceGroup: PreferenceGroup,
        oldPreferences: MutableMap<String, Preference>,
    ) {
        for (i in preferenceGroup.preferenceCount - 1 downTo 0) {
            val preference = preferenceGroup.getPreference(i)
            preferenceGroup.removePreference(preference)
            preference.order = Preference.DEFAULT_ORDER
            oldPreferences[preference.key] = preference
        }
    }

    private fun addHeaderPreference(
        preferenceGroup: PreferenceGroup,
        targetLabel: String,
        targetIcon: Drawable?,
        oldPreferences: Map<String, Preference>,
    ) {
        val preference =
            oldPreferences[PREFERENCE_KEY_INTRO]
                ?: requirePreferenceFragment().createHeaderPreference().apply {
                    key = PREFERENCE_KEY_INTRO
                    setSummary(R.string.app_interaction_target_access_summary)
                }
        // Old preference might need to be updated
        preference.apply {
            icon = targetIcon
            title = targetLabel
        }
        preferenceGroup.addPreference(preference)
    }

    private fun addAllowedInteractorsPreferenceCategory(
        oldPreferenceCategory: PreferenceCategory?,
        preferenceScreen: PreferenceScreen,
        interactors: List<AppInteractionPackageInfo>,
        oldPreferences: Map<String, Preference>,
        context: Context,
    ) {
        val preferenceCategory =
            oldPreferenceCategory
                ?: PreferenceCategory(context).apply {
                    key = PREFERENCE_KEY_ALLOWED_CATEGORY
                    setTitle(R.string.app_interaction_access_allowed_header)
                }
        preferenceScreen.addPreference(preferenceCategory)

        if (interactors.isEmpty()) {
            addEmptyStatePreference(
                preferenceCategory,
                PREFERENCE_KEY_ZERO_STATE_ALLOWED,
                R.string.app_interaction_agent_access_none_allowed_title,
                oldPreferences,
            )
        } else {
            addInteractorsPreference(preferenceCategory, interactors, oldPreferences)
        }
    }

    private fun addNotAllowedInteractorsPreferenceCategory(
        oldPreferenceCategory: PreferenceCategory?,
        preferenceScreen: PreferenceScreen,
        interactors: List<AppInteractionPackageInfo>,
        oldPreferences: Map<String, Preference>,
        context: Context,
    ) {
        val preferenceCategory =
            oldPreferenceCategory
                ?: PreferenceCategory(context).apply {
                    key = PREFERENCE_KEY_NOT_ALLOWED_CATEGORY
                    setTitle(R.string.app_interaction_access_not_allowed_header)
                }
        preferenceScreen.addPreference(preferenceCategory)

        if (interactors.isEmpty()) {
            addEmptyStatePreference(
                preferenceCategory,
                PREFERENCE_KEY_ZERO_STATE_NOT_ALLOWED,
                R.string.app_interaction_agent_access_none_denied_title,
                oldPreferences,
            )
        } else {
            addInteractorsPreference(preferenceCategory, interactors, oldPreferences)
        }
    }

    private fun addEmptyStatePreference(
        preferenceGroup: PreferenceGroup,
        preferenceKey: String,
        titleResId: Int,
        oldPreferences: Map<String, Preference>,
    ) {
        val preference =
            oldPreferences[preferenceKey]
                ?: requirePreferenceFragment().createPreference().apply {
                    key = preferenceKey
                    setTitle(titleResId)
                }
        preferenceGroup.addPreference(preference)
    }

    private fun addInteractorsPreference(
        preferenceGroup: PreferenceGroup,
        interactors: List<AppInteractionPackageInfo>,
        oldPreferences: Map<String, Preference>,
    ) {
        val preferenceFragment = requirePreferenceFragment()
        for (interactor in interactors) {
            val interactorPackageName = interactor.packageName
            val preference =
                oldPreferences[interactorPackageName]
                    ?: preferenceFragment.createPreference().apply {
                        key = interactorPackageName
                        onPreferenceClickListener = this@TargetAccessChildFragment
                    }
            // Ensure current ux state reflects the data state
            preference.apply {
                title = interactor.label
                icon = interactor.icon
            }
            preferenceGroup.addPreference(preference)
        }
    }

    override fun onPreferenceClick(preference: Preference): Boolean {
        val interactorPackageName = preference.key
        val intent =
            ManageAccessActivity.createIntent(
                requireContext(),
                interactorPackageName,
                targetPackageName,
            )
        startActivity(intent)
        return true
    }

    @Suppress("UNCHECKED_CAST")
    private fun requirePreferenceFragment(): PF = requireParentFragment() as PF

    /** The data class for UI state of ManageAccess screen that includes drawables and labels. */
    data class TargetAccessRichUiState(
        val targetPackageInfo: AppInteractionPackageInfo,
        val allowedInteractorPackageInfos: List<AppInteractionPackageInfo> = emptyList(),
        val notAllowedInteractorPackageInfos: List<AppInteractionPackageInfo> = emptyList(),
    )

    /** Interface that the parent fragment must implement. */
    interface Parent {
        /** Creates a new header preference for the screen */
        fun createHeaderPreference(): Preference

        /** Creates a new preference for a target app. */
        fun createPreference(): Preference

        /**
         * Callback when changes have been made to the {@link PreferenceScreen} of the parent {@link
         * PreferenceFragmentCompat}.
         */
        fun onPreferenceScreenChanged()
    }

    companion object {
        private val LOG_TAG = TargetAccessChildFragment::class.java.simpleName
        private val PREFERENCE_KEY_INTRO =
            TargetAccessChildFragment::class.java.name + ".preference.INTRO"
        private val PREFERENCE_KEY_ALLOWED_CATEGORY =
            TargetAccessChildFragment::class.java.name + ".preference.ALLOWED_CATEGORY"
        private val PREFERENCE_KEY_NOT_ALLOWED_CATEGORY =
            TargetAccessChildFragment::class.java.name + ".preference.NOT_ALLOWED_CATEGORY"
        private val PREFERENCE_KEY_ZERO_STATE_ALLOWED =
            TargetAccessChildFragment::class.java.name + ".preference.ZERO_STATE_ALLOWED"
        private val PREFERENCE_KEY_ZERO_STATE_NOT_ALLOWED =
            TargetAccessChildFragment::class.java.name + ".preference.ZERO_STATE_NOT_ALLOWED"

        /**
         * Create a new instance of TargetAccessChildFragment
         *
         * @param targetPackageName target package to modify access for
         * @return a new instance of TargetAccessChildFragment
         */
        fun newInstance(targetPackageName: String): TargetAccessChildFragment<*> {
            val arguments =
                Bundle().apply { putString(Intent.EXTRA_PACKAGE_NAME, targetPackageName) }
            return TargetAccessChildFragment<Nothing>().apply { setArguments(arguments) }
        }
    }
}
