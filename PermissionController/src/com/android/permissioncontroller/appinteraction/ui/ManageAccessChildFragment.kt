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
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.os.Process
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
import com.android.permissioncontroller.appinteraction.domain.usecase.GetAccessStateUseCase.Companion.ACCESS_STATE_NOT_ALLOWED
import com.android.permissioncontroller.appinteraction.domain.usecase.GetAppInteractionPackageInfoUseCaseImpl
import com.android.permissioncontroller.appinteraction.domain.usecase.v31.GetAppInteractionPackageInfoUseCase
import com.android.permissioncontroller.appinteraction.ui.viewmodel.ManageAccessViewModel
import com.android.permissioncontroller.appinteraction.ui.viewmodel.ManageAccessViewModelFactory
import com.android.permissioncontroller.common.model.Stateful
import com.android.permissioncontroller.pm.data.repository.v31.PackageRepository
import com.android.permissioncontroller.role.ui.DefaultAppActivity
import com.android.settingslib.widget.BannerMessagePreference
import com.android.settingslib.widget.FooterPreference
import com.android.settingslib.widget.LayoutPreference
import com.android.settingslib.widget.SectionButtonPreference
import com.android.settingslib.widget.SelectorWithWidgetPreference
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
class ManageAccessChildFragment<PF> : Fragment()
    where PF : PreferenceFragmentCompat, PF : ManageAccessChildFragment.Parent {
    private lateinit var interactorPackageName: String
    private lateinit var targetPackageName: String

    private lateinit var viewModel: ManageAccessViewModel
    private lateinit var getAppFunctionPackageInfoUseCase: GetAppInteractionPackageInfoUseCase

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val arguments = arguments!!
        interactorPackageName =
            arguments.getString(ManageAccessActivity.EXTRA_INTERACTOR_PACKAGE_NAME)!!
        targetPackageName = arguments.getString(ManageAccessActivity.EXTRA_TARGET_PACKAGE_NAME)!!

        val application = requireActivity().application
        val factory =
            ManageAccessViewModelFactory(
                application,
                interactorPackageName,
                targetPackageName,
                Process.myUserHandle(),
            )
        viewModel = ViewModelProvider(this, factory).get(ManageAccessViewModel::class.java)
        val appInteractionRepository = AppInteractionRepository.getInstance(application)
        val packageRepository = PackageRepository.createInstance(application)
        getAppFunctionPackageInfoUseCase =
            GetAppInteractionPackageInfoUseCaseImpl(appInteractionRepository, packageRepository)

        val preferenceFragment = requirePreferenceFragment()
        preferenceFragment.lifecycleScope.launch {
            preferenceFragment.lifecycle.repeatOnLifecycle(State.STARTED) {
                viewModel.uiStateFlow
                    .map { uiState ->
                        when (uiState) {
                            is Stateful.Failure -> Stateful.Failure(throwable = uiState.throwable)
                            is Stateful.Loading -> Stateful.Loading()
                            is Stateful.Success -> {
                                val interactorPackageInfo =
                                    getAppFunctionPackageInfoUseCase(
                                        uiState.value.interactorPackageName,
                                        requireActivity(),
                                        Process.myUserHandle(),
                                    )!!
                                val targetPackageInfo =
                                    getAppFunctionPackageInfoUseCase(
                                        uiState.value.targetPackageName,
                                        requireActivity(),
                                        Process.myUserHandle(),
                                    )!!
                                Stateful.Success(
                                    ManageAccessRichUiState(
                                        interactorPackageInfo,
                                        targetPackageInfo,
                                        uiState.value.accessState,
                                        uiState.value.isAppFunctionSupported,
                                        uiState.value.isComputerControlSupported,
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

    private fun onUiStateChanged(uiState: Stateful<ManageAccessRichUiState>) {
        when (uiState) {
            // Do nothing
            is Stateful.Loading -> {}
            is Stateful.Failure ->
                Log.e(LOG_TAG, "Failed to manage access settings", uiState.throwable)
            is Stateful.Success -> {
                val preferenceFragment = requirePreferenceFragment()

                val interactorLabel = uiState.value.interactorPackageInfo.label
                val targetLabel = uiState.value.targetPackageInfo.label
                val interactorIcon = uiState.value.interactorPackageInfo.icon
                val targetIcon = uiState.value.targetPackageInfo.icon
                val accessState = uiState.value.accessState
                preferenceFragment.setTitle(getString(R.string.app_interaction_manage_access_title))

                val preferenceManager = preferenceFragment.preferenceManager
                var preferenceScreen = preferenceFragment.preferenceScreen
                val oldPreferences = mutableMapOf<String, Preference>()
                var oldAccessStateCategory: PreferenceCategory? = null

                if (preferenceScreen == null) {
                    preferenceScreen = preferenceManager.createPreferenceScreen(requireContext())
                    preferenceFragment.preferenceScreen = preferenceScreen
                } else {
                    oldAccessStateCategory =
                        preferenceScreen.findPreference(PREFERENCE_KEY_ACCESS_STATE_CATEGORY)
                    clearPreferenceCategory(oldAccessStateCategory, oldPreferences)

                    clearPreferences(preferenceScreen, oldPreferences)
                }

                addHeaderPreference(
                    preferenceScreen,
                    interactorLabel,
                    targetLabel,
                    interactorIcon,
                    targetIcon,
                    oldPreferences,
                )
                addTopIntroPreference(
                    preferenceScreen,
                    interactorLabel,
                    targetLabel,
                    oldPreferences,
                )
                addDefaultAssistantBannerPreference(
                    preferenceScreen,
                    interactorLabel,
                    uiState.value.isVisibleForAssistant,
                    uiState.value.isDefaultAssistant,
                    oldPreferences,
                )
                addAccessStateCategory(
                    oldAccessStateCategory,
                    preferenceScreen,
                    accessState,
                    oldPreferences,
                )
                addHowItWorks(
                    preferenceScreen,
                    interactorLabel,
                    targetLabel,
                    uiState.value.isAppFunctionSupported,
                    uiState.value.isComputerControlSupported,
                    oldPreferences,
                )
                addFooterPreference(preferenceScreen, interactorLabel, targetLabel, oldPreferences)

                preferenceFragment.onPreferenceScreenChanged()
            }
        }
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
        preferenceScreen: PreferenceScreen,
        interactorLabel: String,
        targetLabel: String,
        interactorIcon: Drawable?,
        targetIcon: Drawable?,
        oldPreferences: Map<String, Preference>,
    ) {
        // TODO: It's the best to use IntroPreference from SettingsLib. However, that preference has
        // icon size fixed and hardcoded in Kotlin code. Furthermore, Settings team made that class
        // final so that we cannot create a custom preference class extending it. We should discuss
        // with Settings team on making the class open for extension
        val preference =
            (oldPreferences[PREFERENCE_KEY_INTRO] as? LayoutPreference)
                ?: LayoutPreference(
                        requireContext(),
                        R.layout.app_interaction_double_icon_intro_preference,
                    )
                    .apply {
                        key = PREFERENCE_KEY_INTRO
                        isSelectable = false
                    }
        preference.apply {
            findViewById<ImageView>(R.id.interactor_icon)?.setImageDrawable(interactorIcon)
            findViewById<ImageView>(R.id.target_icon)?.setImageDrawable(targetIcon)
            findViewById<TextView>(android.R.id.title)?.text = interactorLabel
            findViewById<TextView>(R.id.summary)?.text =
                getString(R.string.app_interaction_manage_access_header_summary, targetLabel)
        }
        preferenceScreen.addPreference(preference)
    }

    private fun addTopIntroPreference(
        preferenceScreen: PreferenceScreen,
        interactorLabel: String,
        targetLabel: String,
        oldPreferences: Map<String, Preference>,
    ) {
        val preference =
            oldPreferences[PREFERENCE_KEY_TOP_INTRO] as? TopIntroPreference
                ?: TopIntroPreference(requireContext()).apply { key = PREFERENCE_KEY_TOP_INTRO }
        preference.apply {
            title =
                getString(
                    R.string.app_interaction_manage_access_top_intro,
                    interactorLabel,
                    targetLabel,
                )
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
                            R.string.app_interaction_manage_access_non_default_assistant_title,
                            interactorLabel,
                        )
                    summary =
                        getString(
                            R.string.app_interaction_manage_access_non_default_assistant_summary,
                            interactorLabel,
                        )
                    setAttentionLevel(BannerMessagePreference.AttentionLevel.NORMAL)
                    setPositiveButtonText(
                        R.string.app_interaction_manage_access_non_default_assistant_button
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

    private fun addAccessStateCategory(
        oldAccessStateCategory: PreferenceCategory?,
        preferenceScreen: PreferenceScreen,
        accessState: Int,
        oldPreferences: Map<String, Preference>,
    ) {
        val accessStateCategory =
            oldAccessStateCategory
                ?: PreferenceCategory(requireContext()).apply {
                    key = PREFERENCE_KEY_ACCESS_STATE_CATEGORY
                }
        preferenceScreen.addPreference(accessStateCategory)

        val allowPreference =
            oldPreferences[PREFERENCE_KEY_ALLOW] as? SelectorWithWidgetPreference
                ?: SelectorWithWidgetPreference(requireContext()).apply {
                    key = PREFERENCE_KEY_ALLOW
                    setTitle(R.string.app_interaction_manage_access_allow)
                    setOnClickListener { viewModel.updateAccessState(ACCESS_STATE_ALLOWED) }
                    isPersistent = false
                }
        allowPreference.isChecked = accessState == ACCESS_STATE_ALLOWED
        accessStateCategory.addPreference(allowPreference)

        val askEveryTimePreference =
            oldPreferences[PREFERENCE_KEY_ASK_EVERY_TIME] as? SelectorWithWidgetPreference
                ?: SelectorWithWidgetPreference(requireContext()).apply {
                    key = PREFERENCE_KEY_ASK_EVERY_TIME
                    setTitle(R.string.app_interaction_manage_access_ask_every_time)
                    setOnClickListener { viewModel.updateAccessState(ACCESS_STATE_ASK_EVERY_TIME) }
                    isPersistent = false
                }
        askEveryTimePreference.isChecked = accessState == ACCESS_STATE_ASK_EVERY_TIME
        accessStateCategory.addPreference(askEveryTimePreference)

        val dontAllowPreference =
            oldPreferences[PREFERENCE_KEY_DONT_ALLOW] as? SelectorWithWidgetPreference
                ?: SelectorWithWidgetPreference(requireContext()).apply {
                    key = PREFERENCE_KEY_DONT_ALLOW
                    setTitle(R.string.app_interaction_manage_access_dont_allow)
                    setOnClickListener { viewModel.updateAccessState(ACCESS_STATE_NOT_ALLOWED) }
                    isPersistent = false
                }
        dontAllowPreference.isChecked = accessState == ACCESS_STATE_NOT_ALLOWED
        accessStateCategory.addPreference(dontAllowPreference)
    }

    private fun addHowItWorks(
        preferenceScreen: PreferenceScreen,
        interactorLabel: String,
        targetLabel: String,
        isAppFunctionSupported: Boolean,
        isComputerControlSupported: Boolean,
        oldPreferences: Map<String, Preference>,
    ) {
        val isHowItWorksExpanded = viewModel.isHowItWorkExpanded()
        val howItWorksButton =
            oldPreferences[PREFERENCE_KEY_HOW_IT_WORKS_BUTTON] as? SectionButtonPreference
                ?: SectionButtonPreference(requireContext()).apply {
                    key = PREFERENCE_KEY_HOW_IT_WORKS_BUTTON
                }
        howItWorksButton.apply {
            setTitle(R.string.app_interaction_manage_access_how_it_works)
            setOnClickListener { viewModel.setHowItWorksExpanded(!isHowItWorksExpanded) }
            setIcon(
                if (isHowItWorksExpanded) {
                    R.drawable.ic_arrow_up
                } else {
                    R.drawable.ic_arrow_down
                }
            )
        }
        preferenceScreen.addPreference(howItWorksButton)

        val howItWorksTopIntroPreference =
            oldPreferences[PREFERENCE_KEY_HOW_IT_WORKS_TOP_INTRO] as? TopIntroPreference
                ?: TopIntroPreference(requireContext()).apply {
                    key = PREFERENCE_KEY_HOW_IT_WORKS_TOP_INTRO
                }
        howItWorksTopIntroPreference.apply {
            title =
                getString(
                    R.string.app_interaction_manage_access_how_it_works_category,
                    interactorLabel,
                    targetLabel,
                )
            isVisible = isHowItWorksExpanded
        }
        preferenceScreen.addPreference(howItWorksTopIntroPreference)

        if (isComputerControlSupported) {
            val computerControlPreference =
                oldPreferences[PREFERENCE_KEY_COMPUTER_CONTROL]
                    ?: Preference(requireContext()).apply {
                        key = PREFERENCE_KEY_COMPUTER_CONTROL
                        setTitle(R.string.app_interaction_manage_access_computer_control_title)
                        setSummary(
                            getString(
                                R.string.app_interaction_manage_access_computer_control_summary,
                                interactorLabel,
                                targetLabel,
                            )
                        )
                        isSelectable = false
                    }
            computerControlPreference.isVisible = isHowItWorksExpanded
            preferenceScreen.addPreference(computerControlPreference)
        }

        if (isAppFunctionSupported) {
            val appFunctionPreference =
                oldPreferences[PREFERENCE_KEY_APP_FUNCTION]
                    ?: Preference(requireContext()).apply {
                        key = PREFERENCE_KEY_APP_FUNCTION
                        setTitle(R.string.app_interaction_manage_access_app_function_title)
                        setSummary(
                            getString(
                                R.string.app_interaction_manage_access_app_function_summary,
                                interactorLabel,
                                targetLabel,
                            )
                        )
                        isSelectable = false
                    }
            appFunctionPreference.isVisible = isHowItWorksExpanded
            preferenceScreen.addPreference(appFunctionPreference)
        }
    }

    fun addFooterPreference(
        preferenceScreen: PreferenceScreen,
        interactorLabel: String,
        targetLabel: String,
        oldPreferences: Map<String, Preference>,
    ) {
        val preference =
            oldPreferences[PREFERENCE_KEY_FOOTER]
                ?: FooterPreference(requireContext()).apply {
                    key = PREFERENCE_KEY_FOOTER
                    icon = requireContext().getDrawable(R.drawable.ic_info_outline)
                    title =
                        getString(
                            R.string.app_interaction_manage_access_footer,
                            interactorLabel,
                            targetLabel,
                        )
                }
        preferenceScreen.addPreference(preference)
    }

    @Suppress("UNCHECKED_CAST")
    private fun requirePreferenceFragment(): PF = requireParentFragment() as PF

    /** The data class for UI state of ManageAccess screen that includes drawables and labels. */
    data class ManageAccessRichUiState(
        val interactorPackageInfo: AppInteractionPackageInfo,
        val targetPackageInfo: AppInteractionPackageInfo,
        val accessState: Int,
        val isAppFunctionSupported: Boolean,
        val isComputerControlSupported: Boolean,
        val isVisibleForAssistant: Boolean,
        val isDefaultAssistant: Boolean,
    )

    /** Interface that the parent fragment must implement. */
    interface Parent {
        /**
         * Set the title of the current settings page.
         *
         * @param title the title of the current settings page
         */
        fun setTitle(title: CharSequence)

        /**
         * Callback when changes have been made to the {@link PreferenceScreen} of the parent {@link
         * PreferenceFragmentCompat}.
         */
        fun onPreferenceScreenChanged()
    }

    companion object {
        private val LOG_TAG = ManageAccessChildFragment::class.java.simpleName

        private val PREFERENCE_KEY_INTRO =
            ManageAccessChildFragment::class.java.name + ".preference.INTRO"
        private val PREFERENCE_KEY_TOP_INTRO =
            ManageAccessChildFragment::class.java.name + ".preference.TOP_INTRO"
        private val PREFERENCE_KEY_ACCESS_STATE_CATEGORY =
            ManageAccessChildFragment::class.java.name + ".preference.ACCESS_STATE_CATEGORY"
        private val PREFERENCE_KEY_BANNER =
            ManageAccessChildFragment::class.java.name + ".preference.BANNER"
        private val PREFERENCE_KEY_ALLOW =
            ManageAccessChildFragment::class.java.name + ".preference.ALLOW"
        private val PREFERENCE_KEY_ASK_EVERY_TIME =
            ManageAccessChildFragment::class.java.name + ".preference.ASK_EVERY_TIME"
        private val PREFERENCE_KEY_DONT_ALLOW =
            ManageAccessChildFragment::class.java.name + ".preference.DONT_ALLOW"
        private val PREFERENCE_KEY_HOW_IT_WORKS_BUTTON =
            ManageAccessChildFragment::class.java.name + ".preference.HOW_IT_WORKS_BUTTON"
        private val PREFERENCE_KEY_HOW_IT_WORKS_TOP_INTRO =
            ManageAccessChildFragment::class.java.name + ".preference.HOW_IT_WORKS_TOP_INTRO"
        private val PREFERENCE_KEY_APP_FUNCTION =
            ManageAccessChildFragment::class.java.name + ".preference.APP_FUNCTION"
        private val PREFERENCE_KEY_COMPUTER_CONTROL =
            ManageAccessChildFragment::class.java.name + ".preference.COMPUTER_CONTROL"
        private val PREFERENCE_KEY_FOOTER =
            ManageAccessChildFragment::class.java.name + ".preference.FOOTER"

        /**
         * Create a new instance of ManageAccessChildFragment
         *
         * @param interactorPackageName interactor package to modify access for
         * @param targetPackageName target package to modify access for
         * @return a new instance of ManageAccessChildFragment
         */
        fun newInstance(
            interactorPackageName: String,
            targetPackageName: String,
        ): ManageAccessChildFragment<*> {
            val arguments =
                Bundle().apply {
                    putString(
                        ManageAccessActivity.EXTRA_INTERACTOR_PACKAGE_NAME,
                        interactorPackageName,
                    )
                    putString(ManageAccessActivity.EXTRA_TARGET_PACKAGE_NAME, targetPackageName)
                }
            return ManageAccessChildFragment<Nothing>().apply { setArguments(arguments) }
        }
    }
}
