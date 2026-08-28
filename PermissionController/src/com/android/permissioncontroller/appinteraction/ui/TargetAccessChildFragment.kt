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
import android.os.UserHandle
import android.util.Log
import android.widget.ImageView
import android.widget.TextView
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
import com.android.permissioncontroller.appinteraction.data.repository.AppInteractionRepository
import com.android.permissioncontroller.appinteraction.domain.model.v31.AppInteractionPackageInfo
import com.android.permissioncontroller.appinteraction.domain.usecase.GetAccessStateUseCase.Companion.ACCESS_STATE_ALLOWED
import com.android.permissioncontroller.appinteraction.domain.usecase.GetAccessStateUseCase.Companion.ACCESS_STATE_ASK_EVERY_TIME
import com.android.permissioncontroller.appinteraction.domain.usecase.GetAppInteractionPackageInfoUseCaseImpl
import com.android.permissioncontroller.appinteraction.domain.usecase.v31.GetAppInteractionPackageInfoUseCase
import com.android.permissioncontroller.appinteraction.ui.viewmodel.TargetAccessViewModel
import com.android.permissioncontroller.appinteraction.ui.viewmodel.TargetAccessViewModelFactory
import com.android.permissioncontroller.common.model.Stateful
import com.android.permissioncontroller.pm.data.repository.v31.PackageRepository
import com.android.settingslib.widget.LayoutPreference
import com.android.settingslib.widget.TopIntroPreference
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
    private lateinit var user: UserHandle

    private lateinit var viewModel: TargetAccessViewModel
    private lateinit var getAppInteractionPackageInfoUseCase: GetAppInteractionPackageInfoUseCase

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        targetPackageName = arguments!!.getString(Intent.EXTRA_PACKAGE_NAME)!!
        user = arguments!!.getParcelable(Intent.EXTRA_USER, UserHandle::class.java)!!

        val application = requireActivity().application
        val factory = TargetAccessViewModelFactory(application, targetPackageName, user)
        viewModel = ViewModelProvider(this, factory).get(TargetAccessViewModel::class.java)

        val appInteractionRepository = AppInteractionRepository.getInstance(application)
        val packageRepository = PackageRepository.createInstance(application)
        getAppInteractionPackageInfoUseCase =
            GetAppInteractionPackageInfoUseCaseImpl(appInteractionRepository, packageRepository)

        val collator = Collator.getInstance(resources.configuration.getLocales().get(0))
        fun getSortedPackageInfos(context: Context, interactorPackageNames: Map<String, Int>) =
            interactorPackageNames
                .mapNotNull { (packageName, accessState) ->
                    getAppInteractionPackageInfoUseCase(packageName, context, user)?.let {
                        packageInfo ->
                        packageInfo to accessState
                    }
                }
                .sortedWith(compareBy(collator) { (packageInfo, _) -> packageInfo.label })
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
                                val targetPackageInfo =
                                    getAppInteractionPackageInfoUseCase(
                                        uiState.value.targetPackageName,
                                        context,
                                        user,
                                    )!!
                                val defaultInteractors =
                                    getSortedPackageInfos(
                                        context,
                                        uiState.value.defaultInteractorPackageNames,
                                    )
                                val nonDefaultInteractors =
                                    getSortedPackageInfos(
                                        context,
                                        uiState.value.nonDefaultInteractorPackageNames,
                                    )
                                Stateful.Success(
                                    TargetAccessRichUiState(
                                        targetPackageInfo,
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

        val targetLabel = uiState.value?.targetPackageInfo?.label ?: targetPackageName
        val targetIcon = uiState.value?.targetPackageInfo?.icon
        val defaultInteractors = uiState.value?.defaultInteractors ?: emptyMap()
        val nonDefaultInteractors = uiState.value?.nonDefaultInteractors ?: emptyMap()

        addHeaderPreference(preferenceScreen, targetLabel, targetIcon, oldPreferences)
        addTopIntroPreference(preferenceScreen, targetLabel, oldPreferences)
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
        addFooterPreference(preferenceScreen, oldPreferences)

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
            (oldPreferences[PREFERENCE_KEY_INTRO]
                ?: requirePreferenceFragment().createHeaderPreference().apply {
                    key = PREFERENCE_KEY_INTRO
                })
                as LayoutPreference
        preference.apply {
            findViewById<ImageView>(android.R.id.icon)?.setImageDrawable(targetIcon)
            findViewById<TextView>(android.R.id.title)?.text = targetLabel
        }
        preferenceGroup.addPreference(preference)
    }

    private fun addTopIntroPreference(
        preferenceScreen: PreferenceScreen,
        targetLabel: String,
        oldPreferences: Map<String, Preference>,
    ) {
        val preference =
            oldPreferences[PREFERENCE_KEY_TOP_INTRO] as? TopIntroPreference
                ?: TopIntroPreference(requireContext()).apply { key = PREFERENCE_KEY_TOP_INTRO }
        preference.apply {
            title = getString(R.string.app_interaction_target_access_top_intro, targetLabel)
        }
        preferenceScreen.addPreference(preference)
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
                    setTitle(categoryTitleResId)
                }
        preferenceScreen.addPreference(preferenceCategory)

        if (interactors.isEmpty()) {
            val preference =
                oldPreferences[PREFERENCE_KEY_ZERO_STATE]
                    ?: requirePreferenceFragment().createPreference().apply {
                        key = PREFERENCE_KEY_ZERO_STATE
                        setTitle(R.string.app_interaction_no_apps_allowed_title)
                        isSelectable = false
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
            val interactorPackageName = interactor.key.packageName
            val preference =
                oldPreferences[interactorPackageName]
                    ?: preferenceFragment.createPreference().apply {
                        key = interactorPackageName
                        onPreferenceClickListener = this@TargetAccessChildFragment
                    }
            preference.apply {
                icon = interactor.key.icon
                title = interactor.key.label
                summary =
                    when (interactor.value) {
                        ACCESS_STATE_ALLOWED ->
                            getString(R.string.app_interaction_access_allowed_header)
                        ACCESS_STATE_ASK_EVERY_TIME ->
                            getString(R.string.app_interaction_access_ask_every_time_header)
                        else -> getString(R.string.app_interaction_access_not_allowed_header)
                    }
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

    fun addFooterPreference(
        preferenceScreen: PreferenceScreen,
        oldPreferences: Map<String, Preference>,
    ) {
        val preference =
            oldPreferences[PREFERENCE_KEY_FOOTER]
                ?: requirePreferenceFragment().createFooterPreference().apply {
                    key = PREFERENCE_KEY_FOOTER
                    icon = requireContext().getDrawable(R.drawable.ic_info_outline)
                    title = resources.getString(R.string.app_interaction_target_access_footer_title)
                }
        preferenceScreen.addPreference(preference)
    }

    @Suppress("UNCHECKED_CAST")
    private fun requirePreferenceFragment(): PF = requireParentFragment() as PF

    /** The data class for UI state of ManageAccess screen that includes drawables and labels. */
    data class TargetAccessRichUiState(
        val targetPackageInfo: AppInteractionPackageInfo,
        val defaultInteractors: Map<AppInteractionPackageInfo, Int> = emptyMap(),
        val nonDefaultInteractors: Map<AppInteractionPackageInfo, Int> = emptyMap(),
    )

    /** Interface that the parent fragment must implement. */
    interface Parent {
        /** Creates a new header preference for the screen */
        fun createHeaderPreference(): Preference

        /** Creates a new preference for a target app. */
        fun createPreference(): Preference

        /** Creates a new footer preference for a target app. */
        fun createFooterPreference(): Preference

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
        private val PREFERENCE_KEY_TOP_INTRO =
            TargetAccessChildFragment::class.java.name + ".preference.TOP_INTRO"
        private val PREFERENCE_KEY_DEFAULT_INTERACTOR_CATEGORY =
            TargetAccessChildFragment::class.java.name + ".preference.DEFAULT_INTERACTOR_CATEGORY"
        private val PREFERENCE_KEY_NON_DEFAULT_INTERACTOR_CATEGORY =
            TargetAccessChildFragment::class.java.name +
                ".preference.NON_DEFAULT_INTERACTOR_CATEGORY"
        private val PREFERENCE_KEY_ZERO_STATE =
            TargetAccessChildFragment::class.java.name + ".preference.ZERO_STATE"
        private val PREFERENCE_KEY_FOOTER =
            TargetAccessChildFragment::class.java.name + ".preference.FOOTER"

        /**
         * Create a new instance of TargetAccessChildFragment
         *
         * @param targetPackageName target package to modify access for
         * @return a new instance of TargetAccessChildFragment
         */
        fun newInstance(targetPackageName: String, user: UserHandle): TargetAccessChildFragment<*> {
            val arguments =
                Bundle().apply {
                    putString(Intent.EXTRA_PACKAGE_NAME, targetPackageName)
                    putParcelable(Intent.EXTRA_USER, user)
                }
            return TargetAccessChildFragment<Nothing>().apply { setArguments(arguments) }
        }
    }
}
