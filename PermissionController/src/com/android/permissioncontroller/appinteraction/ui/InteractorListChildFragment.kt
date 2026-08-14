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
import android.icu.text.Collator
import android.os.Bundle
import android.os.UserHandle
import android.util.Log
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle.State
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.preference.Preference
import androidx.preference.Preference.OnPreferenceClickListener
import androidx.preference.PreferenceCategory
import androidx.preference.PreferenceFragmentCompat
import androidx.preference.PreferenceGroup
import androidx.preference.PreferenceScreen
import com.android.permissioncontroller.R
import com.android.permissioncontroller.appinteraction.domain.model.v31.AppInteractionPackageInfo
import com.android.permissioncontroller.appinteraction.domain.usecase.GetAppInteractionPackageInfoUseCaseImpl
import com.android.permissioncontroller.appinteraction.domain.usecase.v31.GetAppInteractionPackageInfoUseCase
import com.android.permissioncontroller.appinteraction.ui.viewmodel.InteractorListViewModel
import com.android.permissioncontroller.appinteraction.ui.viewmodel.InteractorListViewModelFactory
import com.android.permissioncontroller.common.model.Stateful
import com.android.permissioncontroller.permission.utils.StringUtils
import com.android.permissioncontroller.pm.data.repository.v31.PackageRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Child fragment for the list of app function interactors.
 *
 * <p>
 * Must be added as a child fragment and its parent fragment must be a {@link
 * PreferenceFragmentCompat} that implements {@link Parent}.
 *
 * @param <PF> type of the parent fragment
 */
class InteractorListChildFragment<PF> : Fragment(), OnPreferenceClickListener
    where PF : PreferenceFragmentCompat, PF : InteractorListChildFragment.Parent {
    private lateinit var user: UserHandle
    private lateinit var viewModel: InteractorListViewModel
    private lateinit var getAppFunctionPackageInfoUseCase: GetAppInteractionPackageInfoUseCase

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        user = arguments!!.getParcelable(Intent.EXTRA_USER, UserHandle::class.java)!!

        val factory = InteractorListViewModelFactory(requireActivity().application, user)
        viewModel = ViewModelProvider(this, factory).get(InteractorListViewModel::class.java)

        val packageRepository = PackageRepository.createInstance(requireContext())
        getAppFunctionPackageInfoUseCase =
            GetAppInteractionPackageInfoUseCaseImpl(packageRepository)

        val collator =
            Collator.getInstance(
                requireActivity().application.resources.configuration.getLocales().get(0)
            )
        fun getSortedPackageInfos(context: Context, interactorPackageNames: Map<String, Int>) =
            interactorPackageNames
                .mapNotNull { (packageName, allowedCount) ->
                    getAppFunctionPackageInfoUseCase(packageName, context, user)?.let { packageInfo
                        ->
                        packageInfo to allowedCount
                    }
                }
                .sortedWith(
                    compareByDescending<Pair<AppInteractionPackageInfo, Int>> { (_, allowedCount) ->
                            allowedCount
                        }
                        .thenBy(collator) { (packageInfo, _) -> packageInfo.label }
                )
                .toMap()

        val preferenceFragment = requirePreferenceFragment()
        preferenceFragment.lifecycleScope.launch {
            preferenceFragment.lifecycle.repeatOnLifecycle(State.STARTED) {
                viewModel.uiStateFlow
                    .map { uiState ->
                        when (uiState) {
                            is Stateful.Failure -> Stateful.Failure(throwable = uiState.throwable)
                            is Stateful.Loading -> Stateful.Loading()
                            is Stateful.Success -> {
                                val context = requireContext()
                                val defaultInteractors =
                                    getSortedPackageInfos(
                                        context,
                                        uiState.value.defaultInteractorsAllowedTargetCount,
                                    )
                                val nonDefaultInteractors =
                                    getSortedPackageInfos(
                                        context,
                                        uiState.value.nonDefaultInteractorsAllowedTargetCount,
                                    )
                                Stateful.Success(
                                    InteractorListRichUiState(
                                        defaultInteractors,
                                        nonDefaultInteractors,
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

    private fun onUiStateChanged(uiState: Stateful<InteractorListRichUiState>) {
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
        val oldInteractorsPreferences = mutableMapOf<String, Preference>()
        var oldDefaultInteractorsCategory: PreferenceCategory? = null
        var oldNonDefaultInteractorsCategory: PreferenceCategory? = null

        if (preferenceScreen == null) {
            preferenceScreen = preferenceManager.createPreferenceScreen(context)
            preferenceFragment.preferenceScreen = preferenceScreen
        } else {
            oldDefaultInteractorsCategory =
                preferenceScreen.findPreference(PREFERENCE_KEY_DEFAULT_INTERACTOR_CATEGORY)
            clearPreferenceCategory(oldDefaultInteractorsCategory, oldInteractorsPreferences)

            oldNonDefaultInteractorsCategory =
                preferenceScreen.findPreference(PREFERENCE_KEY_NON_DEFAULT_INTERACTOR_CATEGORY)
            clearPreferenceCategory(oldNonDefaultInteractorsCategory, oldInteractorsPreferences)

            clearPreferences(preferenceScreen, oldPreferences)
        }

        val defaultInteractors = uiState.value?.defaultInteractors ?: emptyMap()
        val nonDefaultInteractors = uiState.value?.nonDefaultInteractors ?: emptyMap()

        addHeaderPreference(preferenceScreen, oldPreferences)
        addInteractorsPreferenceCategory(
            oldDefaultInteractorsCategory,
            PREFERENCE_KEY_DEFAULT_INTERACTOR_CATEGORY,
            R.string.app_interaction_access_default_interactors_header,
            preferenceScreen,
            defaultInteractors,
            false,
            oldInteractorsPreferences,
            context,
        )
        addInteractorsPreferenceCategory(
            oldNonDefaultInteractorsCategory,
            PREFERENCE_KEY_NON_DEFAULT_INTERACTOR_CATEGORY,
            if (defaultInteractors.isEmpty()) {
                R.string.app_interaction_access_interactors_header
            } else {
                R.string.app_interaction_access_non_default_interactors_header
            },
            preferenceScreen,
            nonDefaultInteractors,
            defaultInteractors.isEmpty(),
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
        oldPreferences: Map<String, Preference>,
    ) {
        val preferenceFragment = requirePreferenceFragment()
        val preference =
            oldPreferences[PREFERENCE_KEY_INTRO]
                ?: preferenceFragment.createHeaderPreference().apply {
                    key = PREFERENCE_KEY_INTRO
                    title = getString(R.string.app_interaction_interactor_list_summary)
                }
        preferenceGroup.addPreference(preference)
    }

    private fun addInteractorsPreferenceCategory(
        oldPreferenceCategory: PreferenceCategory?,
        categoryKey: String,
        categoryTitleResId: Int,
        preferenceScreen: PreferenceScreen,
        interactors: Map<AppInteractionPackageInfo, Int>,
        hasZeroState: Boolean,
        oldPreferences: Map<String, Preference>,
        context: Context,
    ) {
        if (interactors.isEmpty() && !hasZeroState) {
            return
        }

        val preferenceCategory =
            oldPreferenceCategory
                ?: PreferenceCategory(context).apply {
                    key = categoryKey
                    if (!interactors.isEmpty()) {
                        setTitle(categoryTitleResId)
                    }
                }
        preferenceScreen.addPreference(preferenceCategory)
        if (interactors.isEmpty()) {
            val preference =
                oldPreferences[PREFERENCE_KEY_ZERO_STATE]
                    ?: requirePreferenceFragment().createPreference().apply {
                        key = PREFERENCE_KEY_ZERO_STATE
                        setTitle(R.string.app_interaction_no_apps_allowed_title)
                    }
            preferenceCategory.addPreference(preference)
        } else {
            addInteractorsPreference(preferenceCategory, interactors, oldPreferences)
        }
    }

    private fun addInteractorsPreference(
        preferenceGroup: PreferenceGroup,
        interactors: Map<AppInteractionPackageInfo, Int>,
        oldPreferences: Map<String, Preference>,
    ) {
        val preferenceFragment = requirePreferenceFragment()
        for (interactor in interactors) {
            val preference =
                oldPreferences[interactor.key.packageName]
                    ?: preferenceFragment.createPreference().apply {
                        key = interactor.key.packageName
                        onPreferenceClickListener = this@InteractorListChildFragment
                        summary =
                            StringUtils.getIcuPluralsString(
                                requireContext(),
                                R.string.app_interaction_interactor_list_interactor_summary,
                                interactor.value,
                            )
                    }
            preference.apply {
                title = interactor.key.label
                icon = interactor.key.icon
            }
            preferenceGroup.addPreference(preference)
        }
    }

    override fun onPreferenceClick(preference: Preference): Boolean {
        val interactorPackageName = preference.key
        val context = requireContext()
        val intent = InteractorAccessActivity.createIntent(context, interactorPackageName)
        startActivity(intent)
        return true
    }

    private fun requirePreferenceFragment(): PF {
        @Suppress("UNCHECKED_CAST")
        return requireParentFragment() as PF
    }

    data class InteractorListRichUiState(
        val defaultInteractors: Map<AppInteractionPackageInfo, Int> = emptyMap(),
        val nonDefaultInteractors: Map<AppInteractionPackageInfo, Int> = emptyMap(),
    )

    /** Interface that the parent fragment must implement. */
    interface Parent {
        /** Creates a new header preference for the screen */
        fun createHeaderPreference(): Preference

        /** Creates a new empty state preference for the screen */
        fun createEmptyStatePreference(): Preference

        /** Creates a new preference for an interactor. */
        fun createPreference(): Preference

        /**
         * Callback when changes have been made to the {@link PreferenceScreen} of the parent {@link
         * PreferenceFragmentCompat}.
         */
        fun onPreferenceScreenChanged()
    }

    companion object {
        private val LOG_TAG = InteractorListChildFragment::class.java.simpleName
        private val PREFERENCE_KEY_INTRO =
            InteractorListChildFragment::class.java.name + ".preference.INTRO"
        private val PREFERENCE_KEY_DEFAULT_INTERACTOR_CATEGORY =
            InteractorListChildFragment::class.java.name + ".preference.DEFAULT_INTERACTOR_CATEGORY"
        private val PREFERENCE_KEY_NON_DEFAULT_INTERACTOR_CATEGORY =
            InteractorListChildFragment::class.java.name +
                ".preference.NON_DEFAULT_INTERACTOR_CATEGORY"
        private val PREFERENCE_KEY_ZERO_STATE =
            InteractorListChildFragment::class.java.name + ".preference.ZERO_STATE"

        /**
         * Create a new instance of InteractorListChildFragment
         *
         * @return a new instance of InteractorListChildFragment
         */
        fun newInstance(user: UserHandle): InteractorListChildFragment<*> {
            val arguments = Bundle().apply { putParcelable(Intent.EXTRA_USER, user) }
            return InteractorListChildFragment<Nothing>().apply { setArguments(arguments) }
        }
    }
}
