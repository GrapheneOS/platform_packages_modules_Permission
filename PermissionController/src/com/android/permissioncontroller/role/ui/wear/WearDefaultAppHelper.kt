/*
 * Copyright (C) 2023 The Android Open Source Project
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

package com.android.permissioncontroller.role.ui.wear

import android.content.Context
import android.os.UserHandle
import androidx.compose.runtime.Immutable
import androidx.lifecycle.LiveData
import androidx.lifecycle.MediatorLiveData
import androidx.lifecycle.asFlow
import androidx.lifecycle.asLiveData
import com.android.permissioncontroller.R
import com.android.permissioncontroller.permission.utils.Utils
import com.android.permissioncontroller.role.ui.DefaultAppViewModel
import com.android.permissioncontroller.role.ui.RoleApplicationItem
import com.android.permissioncontroller.role.ui.behavior.ConfirmationDialogInfo
import com.android.permissioncontroller.role.ui.wear.model.ConfirmDialogArgs
import com.android.permissioncontroller.role.ui.wear.model.DefaultAppConfirmDialogViewModel
import com.android.permissioncontroller.role.utils.RoleUiBehaviorUtils
import com.android.role.controller.model.Role
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

/** A helper class to retrieve default apps to [WearDefaultAppScreen]. */
class WearDefaultAppHelper(
    val context: Context,
    val user: UserHandle,
    val role: Role,
    val viewModel: DefaultAppViewModel,
    val confirmDialogViewModel: DefaultAppConfirmDialogViewModel,
) {
    @OptIn(FlowPreview::class)
    val recommendedAppsLiveData: LiveData<List<WearRoleAppEntryInfo>> =
        viewModel.recommendedLiveData
            .asFlow()
            .debounce(100)
            .map { convertToEntryInfos(it) }
            .flowOn(Dispatchers.IO)
            .asLiveData()

    @OptIn(FlowPreview::class)
    val otherAppsLiveData: LiveData<List<WearRoleAppEntryInfo>> =
        viewModel.liveData
            .asFlow()
            .debounce(100)
            .map { convertToEntryInfos(it) }
            .flowOn(Dispatchers.IO)
            .asLiveData()

    @OptIn(FlowPreview::class)
    val noneEntryLiveData: LiveData<WearRoleAppEntryInfo?> =
        combine(viewModel.recommendedLiveData.asFlow(), viewModel.liveData.asFlow()) {
                recommended,
                other ->
                getNoneEntry(recommended, other)
            }
            .debounce(100)
            .flowOn(Dispatchers.IO)
            .asLiveData()

    val isLoadingLiveData: LiveData<Boolean> =
        MediatorLiveData<Boolean>().apply {
            value = true
            fun update() {
                val rec = recommendedAppsLiveData.value
                val other = otherAppsLiveData.value
                if (rec != null && other != null) {
                    value = false
                }
            }
            addSource(recommendedAppsLiveData) { update() }
            addSource(otherAppsLiveData) { update() }
        }

    fun getTitle() = context.getString(role.labelResource)

    fun getNoneEntry(
        recommendedItems: List<RoleApplicationItem>,
        otherItems: List<RoleApplicationItem>,
    ): WearRoleAppEntryInfo? =
        if (role.shouldShowNone()) {
            val isChecked =
                !(hasHolderApplication(recommendedItems) || hasHolderApplication(otherItems))
            WearRoleAppEntryInfo(
                packageName = "",
                title = context.getString(R.string.default_app_none),
                summary = null,
                icon = context.getDrawable(R.drawable.ic_remove_circle),
                checked = isChecked,
                isEnabled = true,
                onClick = { viewModel.setNoneDefaultApp() },
            )
        } else {
            null
        }

    fun recommendedItemTitle(): String? =
        RoleUiBehaviorUtils.getRecommendedApplicationsTitle(role, context)

    fun recommendedItemDescription(): String? =
        RoleUiBehaviorUtils.getRecommendedApplicationsDescription(role, context)

    fun otherItemsTitle(): String? = context.resources.getString(R.string.default_app_others)

    private fun showConfirmDialog(
        packageName: String,
        userHandle: UserHandle,
        info: ConfirmationDialogInfo,
    ) {
        confirmDialogViewModel.confirmDialogArgs =
            ConfirmDialogArgs(
                info = info,
                onOkButtonClick = {
                    setDefaultApp(packageName, userHandle)
                    dismissConfirmDialog()
                },
                onCancelButtonClick = { dismissConfirmDialog() },
            )
        confirmDialogViewModel.showConfirmDialogLiveData.value = true
    }

    private fun dismissConfirmDialog() {
        confirmDialogViewModel.confirmDialogArgs = null
        confirmDialogViewModel.showConfirmDialogLiveData.value = false
    }

    private fun setDefaultApp(packageName: String, user: UserHandle) {
        viewModel.setDefaultApp(packageName, user)
    }

    fun getDescription() = context.getString(role.descriptionResource)

    private fun hasHolderApplication(applicationItems: List<RoleApplicationItem>): Boolean =
        applicationItems.map { it.isHolderApplication }.contains(true)

    private fun convertToEntryInfos(
        applicationItems: List<RoleApplicationItem>
    ): List<WearRoleAppEntryInfo> {
        return applicationItems.map { applicationItem ->
            val appInfo = applicationItem.applicationInfo
            val selected = applicationItem.isHolderApplication
            val user = UserHandle.getUserHandleForUid(appInfo.uid)
            val packageName = appInfo.packageName
            val restrictionIntent =
                role.getApplicationRestrictionIntentAsUser(appInfo, user, context)

            val onDefaultCheckChanged: (Boolean) -> Unit = { _ ->
                val confirmationDialogInfo =
                    RoleUiBehaviorUtils.getConfirmationDialogInfo(role, packageName, user, context)
                if (confirmationDialogInfo != null) {
                    showConfirmDialog(packageName, user, confirmationDialogInfo)
                } else {
                    setDefaultApp(packageName, user)
                }
            }

            val tempPref =
                WearRoleApplicationPreference(
                        context = context,
                        defaultLabel = Utils.getFullAppLabel(appInfo, context).toString(),
                        checked = selected,
                        onDefaultCheckChanged = onDefaultCheckChanged,
                    )
                    .apply {
                        icon = appInfo.loadIcon(context.packageManager)
                        setRestrictionIntent(restrictionIntent)
                        RoleUiBehaviorUtils.prepareApplicationPreferenceAsUser(
                            role,
                            this,
                            appInfo,
                            user,
                            context,
                        )
                    }

            WearRoleAppEntryInfo(
                packageName = packageName,
                title = tempPref.title.toString(),
                summary = tempPref.summary?.toString(),
                icon = tempPref.icon,
                checked = tempPref.checked,
                isEnabled = tempPref.isEnabled,
                onClick = { tempPref.getOnCheckChanged()(true) },
            )
        }
    }
}

@Immutable
data class WearRoleAppEntryInfo(
    val packageName: String,
    val title: String,
    val summary: String?,
    val icon: android.graphics.drawable.Drawable?,
    val checked: Boolean,
    val isEnabled: Boolean,
    val onClick: () -> Unit,
)
