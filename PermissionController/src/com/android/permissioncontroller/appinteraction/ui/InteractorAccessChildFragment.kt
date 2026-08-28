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

import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Drawable
import android.icu.text.Collator
import android.os.Bundle
import android.os.Process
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
import com.android.permissioncontroller.appinteraction.domain.usecase.GetAppInteractionPackageInfoUseCaseImpl
import com.android.permissioncontroller.appinteraction.domain.usecase.v31.GetAppInteractionPackageInfoUseCase
import com.android.permissioncontroller.appinteraction.ui.viewmodel.InteractorAccessViewModel
import com.android.permissioncontroller.appinteraction.ui.viewmodel.InteractorAccessViewModelFactory
import com.android.permissioncontroller.common.model.Stateful
import com.android.permissioncontroller.pm.data.repository.v31.PackageRepository
import com.android.permissioncontroller.role.ui.DefaultAppActivity
import com.android.settingslib.widget.BannerMessagePreference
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
class InteractorAccessChildFragment<PF> : Fragment(), Preference.OnPreferenceClickListener
    where PF : PreferenceFragmentCompat, PF : InteractorAccessChildFragment.Parent {
    private lateinit var interactorPackageName: String

    private lateinit var viewModel: InteractorAccessViewModel
    private lateinit var getAppInteractionPackageInfoUseCase: GetAppInteractionPackageInfoUseCase

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        interactorPackageName = arguments!!.getString(Intent.EXTRA_PACKAGE_NAME)!!

        val application = requireActivity().application
        val factory =
            InteractorAccessViewModelFactory(
                application,
                interactorPackageName,
                Process.myUserHandle(),
            )
        viewModel = ViewModelProvider(this, factory).get(InteractorAccessViewModel::class.java)

        val appInteractionRepository = AppInteractionRepository.getInstance(application)
        val packageRepository = PackageRepository.createInstance(application)
        getAppInteractionPackageInfoUseCase =
            GetAppInteractionPackageInfoUseCaseImpl(appInteractionRepository, packageRepository)

        val collator = Collator.getInstance(resources.configuration.getLocales().get(0))
        fun getSortedPackageInfos(
            context: Context,
            userHandle: UserHandle,
            targetPackageNames: List<String>,
        ): List<AppInteractionPackageInfo> =
            targetPackageNames
                .mapNotNull { getAppInteractionPackageInfoUseCase(it, context, userHandle) }
                .distinctBy {
                    if (it.isDeviceAssistancePackage) {
                        AppInteractionRepository.DEVICE_ASSISTANCE_PACKAGE_NAME
                    } else {
                        it.packageName
                    }
                }
                .sortedWith(compareBy(collator) { it.label })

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
                                val userHandle = Process.myUserHandle()

                                val interactorPackageInfo =
                                    getAppInteractionPackageInfoUseCase(
                                        uiState.value.interactorPackageName,
                                        context,
                                        userHandle,
                                    )!!
                                val allowedTargets =
                                    getSortedPackageInfos(
                                        context,
                                        userHandle,
                                        uiState.value.allowedTargetPackageNames,
                                    )
                                val askEveryTimeTargets =
                                    getSortedPackageInfos(
                                        context,
                                        userHandle,
                                        uiState.value.askEveryTimeTargetPackageNames,
                                    )
                                val notAllowedTargets =
                                    getSortedPackageInfos(
                                        context,
                                        userHandle,
                                        uiState.value.notAllowedTargetPackageNames,
                                    )
                                Stateful.Success(
                                    InteractorAccessRichUiState(
                                        interactorPackageInfo,
                                        allowedTargets,
                                        askEveryTimeTargets,
                                        notAllowedTargets,
                                        uiState.value.isVisibleForAssistant,
                                        uiState.value.isDefaultAssistant,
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

    private fun onUiStateChanged(uiState: Stateful<InteractorAccessRichUiState>) {
        if (uiState is Stateful.Loading) {
            // do nothing
            return
        } else if (uiState is Stateful.Failure) {
            Log.e(LOG_TAG, "Failed to load target list", uiState.throwable)
        }

        val preferenceFragment = requirePreferenceFragment()
        val preferenceManager = preferenceFragment.preferenceManager
        var preferenceScreen = preferenceFragment.preferenceScreen
        val context = preferenceManager.context
        val oldPreferences = mutableMapOf<String, Preference>()
        val oldTargetPreferences = mutableMapOf<String, Preference>()
        var oldAllowedTargetCategory: PreferenceCategory? = null
        var oldAskEveryTimeTargetCategory: PreferenceCategory? = null
        var oldNotAllowedTargetCategory: PreferenceCategory? = null

        if (preferenceScreen == null) {
            preferenceScreen = preferenceManager.createPreferenceScreen(context)
            preferenceFragment.preferenceScreen = preferenceScreen
        } else {
            oldAllowedTargetCategory =
                preferenceScreen.findPreference(PREFERENCE_KEY_ALLOWED_CATEGORY)
            clearPreferenceCategory(oldAllowedTargetCategory, oldTargetPreferences)

            oldAskEveryTimeTargetCategory =
                preferenceScreen.findPreference(PREFERENCE_KEY_ASK_EVERY_TIME_CATEGORY)
            clearPreferenceCategory(oldAskEveryTimeTargetCategory, oldTargetPreferences)

            oldNotAllowedTargetCategory =
                preferenceScreen.findPreference(PREFERENCE_KEY_NOT_ALLOWED_CATEGORY)
            clearPreferenceCategory(oldNotAllowedTargetCategory, oldTargetPreferences)

            clearPreferences(preferenceScreen, oldPreferences)
        }

        val interactorLabel = uiState.value?.interactor?.label ?: interactorPackageName
        val interactorIcon = uiState.value?.interactor?.icon
        val allowedTargets = uiState.value?.allowedTargets ?: emptyList()
        val askEveryTimeTargets = uiState.value?.askEveryTimeTargets ?: emptyList()
        val notAllowedTargets = uiState.value?.notAllowedTargets ?: emptyList()
        val isVisibleForAssistant = uiState.value?.isVisibleForAssistant ?: false
        val isDefaultAssistant = uiState.value?.isDefaultAssistant ?: false

        addHeaderPreference(preferenceScreen, interactorLabel, interactorIcon, oldPreferences)
        addTopIntroPreference(preferenceScreen, interactorLabel, oldPreferences)
        addDefaultAssistantBannerPreference(
            preferenceScreen,
            interactorLabel,
            isVisibleForAssistant,
            isDefaultAssistant,
            oldPreferences,
        )
        addTargetPreferenceCategory(
            context,
            allowedTargets,
            preferenceScreen,
            oldAllowedTargetCategory,
            PREFERENCE_KEY_ALLOWED_CATEGORY,
            R.string.app_interaction_access_allowed_header,
            oldTargetPreferences,
            true,
        )
        addTargetPreferenceCategory(
            context,
            askEveryTimeTargets,
            preferenceScreen,
            oldAskEveryTimeTargetCategory,
            PREFERENCE_KEY_ASK_EVERY_TIME_CATEGORY,
            R.string.app_interaction_access_ask_every_time_header,
            oldTargetPreferences,
            false,
        )
        addTargetPreferenceCategory(
            context,
            notAllowedTargets,
            preferenceScreen,
            oldNotAllowedTargetCategory,
            PREFERENCE_KEY_NOT_ALLOWED_CATEGORY,
            R.string.app_interaction_access_not_allowed_header,
            oldTargetPreferences,
            false,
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
        interactorLabel: String,
        interactorIcon: Drawable?,
        oldPreferences: Map<String, Preference>,
    ) {
        val preference =
            (oldPreferences[PREFERENCE_KEY_INTRO]
                ?: requirePreferenceFragment().createHeaderPreference().apply {
                    key = PREFERENCE_KEY_INTRO
                })
                as LayoutPreference
        preference.apply {
            findViewById<ImageView>(android.R.id.icon)?.setImageDrawable(interactorIcon)
            findViewById<TextView>(android.R.id.title)?.text = interactorLabel
        }
        preferenceGroup.addPreference(preference)
    }

    private fun addTopIntroPreference(
        preferenceScreen: PreferenceScreen,
        interactorLabel: String,
        oldPreferences: Map<String, Preference>,
    ) {
        val preference =
            oldPreferences[PREFERENCE_KEY_TOP_INTRO] as? TopIntroPreference
                ?: TopIntroPreference(requireContext()).apply { key = PREFERENCE_KEY_TOP_INTRO }
        preference.apply {
            title = getString(R.string.app_interaction_interactor_access_top_intro, interactorLabel)
        }
        preferenceScreen.addPreference(preference)
    }

    private fun addDefaultAssistantBannerPreference(
        preferenceScreen: PreferenceScreen,
        interactorLabel: String,
        isVisibleForAssistant: Boolean,
        isDefaultAssistant: Boolean,
        oldPreferences: Map<String, Preference>,
    ) {
        if (
            !isVisibleForAssistant ||
                isDefaultAssistant ||
                viewModel.isDefaultAssistantBannerDismissed()
        ) {
            return
        }

        val preference =
            oldPreferences[PREFERENCE_KEY_BANNER] as? BannerMessagePreference
                ?: BannerMessagePreference(requireContext()).apply {
                    key = PREFERENCE_KEY_BANNER
                    icon = requireContext().getDrawable(R.drawable.ic_info_outline)
                    title =
                        getString(
                            R.string.app_interaction_interactor_access_non_default_assistant_title,
                            interactorLabel,
                        )
                    summary =
                        getString(
                            R.string.app_interaction_interactor_access_non_default_assistant_summary
                        )
                    setAttentionLevel(BannerMessagePreference.AttentionLevel.NORMAL)
                    setPositiveButtonText(
                        R.string.app_interaction_interactor_access_non_default_assistant_button
                    )
                    setPositiveButtonOnClickListener {
                        val intent =
                            DefaultAppActivity.createIntent(
                                RoleManager.ROLE_ASSISTANT,
                                Process.myUserHandle(),
                                requireContext(),
                            )
                        startActivity(intent)
                    }
                    setDismissButtonOnClickListener { viewModel.dismissDefaultAssistantBanner() }
                }
        preferenceScreen.addPreference(preference)
    }

    private fun addTargetPreferenceCategory(
        context: Context,
        targets: List<AppInteractionPackageInfo>,
        preferenceScreen: PreferenceScreen,
        oldPreferenceCategory: PreferenceCategory?,
        categoryKey: String,
        categoryTitleResId: Int,
        oldPreferences: Map<String, Preference>,
        hasZeroState: Boolean,
    ) {
        if (targets.isEmpty() && !hasZeroState) {
            return
        }

        val preferenceCategory =
            oldPreferenceCategory
                ?: PreferenceCategory(context).apply {
                    key = categoryKey
                    setTitle(categoryTitleResId)
                }
        preferenceScreen.addPreference(preferenceCategory)
        if (targets.isEmpty()) {
            val preference =
                oldPreferences[PREFERENCE_KEY_ZERO_STATE]
                    ?: requirePreferenceFragment().createPreference().apply {
                        key = PREFERENCE_KEY_ZERO_STATE
                        setTitle(R.string.app_interaction_no_apps_allowed_title)
                        isSelectable = false
                    }
            preferenceCategory.addPreference(preference)
        } else {
            addTargetPreferences(preferenceCategory, targets, oldPreferences)
        }
    }

    private fun addTargetPreferences(
        preferenceGroup: PreferenceGroup,
        targets: List<AppInteractionPackageInfo>,
        oldPreferences: Map<String, Preference>,
    ) {
        val preferenceFragment = requirePreferenceFragment()
        for (target in targets) {
            val targetPackageName = target.packageName
            val preference =
                oldPreferences[targetPackageName]
                    ?: preferenceFragment.createPreference().apply {
                        key = targetPackageName
                        onPreferenceClickListener = this@InteractorAccessChildFragment
                    }
            // Ensure current ux state reflects the data state
            preference.apply {
                icon = target.icon
                title = target.label
            }
            preferenceGroup.addPreference(preference)
        }
    }

    override fun onPreferenceClick(preference: Preference): Boolean {
        val targetPackageName = preference.key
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

    /**
     * The data class for UI state of InteractorAccess screen that includes drawables and labels.
     */
    data class InteractorAccessRichUiState(
        val interactor: AppInteractionPackageInfo,
        val allowedTargets: List<AppInteractionPackageInfo> = emptyList(),
        val askEveryTimeTargets: List<AppInteractionPackageInfo> = emptyList(),
        val notAllowedTargets: List<AppInteractionPackageInfo> = emptyList(),
        val isVisibleForAssistant: Boolean,
        val isDefaultAssistant: Boolean,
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
        private val LOG_TAG = InteractorAccessChildFragment::class.java.simpleName
        private val PREFERENCE_KEY_INTRO =
            InteractorAccessChildFragment::class.java.name + ".preference.INTRO"
        private val PREFERENCE_KEY_TOP_INTRO =
            InteractorAccessChildFragment::class.java.name + ".preference.TOP_INTRO"
        private val PREFERENCE_KEY_BANNER =
            InteractorAccessChildFragment::class.java.name + ".preference.BANNER"
        private val PREFERENCE_KEY_ALLOWED_CATEGORY =
            InteractorAccessChildFragment::class.java.name + ".preference.ALLOWED_CATEGORY"
        private val PREFERENCE_KEY_ASK_EVERY_TIME_CATEGORY =
            InteractorAccessChildFragment::class.java.name + ".preference.ASK_EVERY_TIME_CATEGORY"
        private val PREFERENCE_KEY_NOT_ALLOWED_CATEGORY =
            InteractorAccessChildFragment::class.java.name + ".preference.NOT_ALLOWED_CATEGORY"
        private val PREFERENCE_KEY_ZERO_STATE =
            InteractorAccessChildFragment::class.java.name + ".preference.ZERO_STATE"

        /**
         * Create a new instance of InteractorAccessChildFragment
         *
         * @param interactorPackageName interactor package to modify access for
         * @return a new instance of InteractorAccessChildFragment
         */
        fun newInstance(interactorPackageName: String): InteractorAccessChildFragment<*> {
            val arguments =
                Bundle().apply { putString(Intent.EXTRA_PACKAGE_NAME, interactorPackageName) }
            return InteractorAccessChildFragment<Nothing>().apply { setArguments(arguments) }
        }
    }
}
