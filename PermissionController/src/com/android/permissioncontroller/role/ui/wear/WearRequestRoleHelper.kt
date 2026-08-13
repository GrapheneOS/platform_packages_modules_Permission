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
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.drawable.Drawable
import android.os.Process
import android.os.UserHandle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.LifecycleOwner
import com.android.permissioncontroller.R
import com.android.permissioncontroller.permission.utils.Utils
import com.android.permissioncontroller.role.UserPackage
import com.android.permissioncontroller.role.model.UserDeniedManager
import com.android.permissioncontroller.role.ui.ManageRoleHolderStateLiveData
import com.android.permissioncontroller.role.ui.RequestRoleViewModel
import com.android.permissioncontroller.role.ui.RoleApplicationItem
import com.android.permissioncontroller.role.ui.wear.model.WearRequestRoleViewModel
import com.android.role.controller.model.Role
import java.util.Objects

/** A helper class for [WearRequestRoleScreen]. */
class WearRequestRoleHelper(
    val context: Context,
    val lifecycleOwner: LifecycleOwner,
    val applicationInfo: ApplicationInfo,
    val role: Role,
    val roleName: String,
    val packageName: String,
    val viewModel: RequestRoleViewModel,
    val wearViewModel: WearRequestRoleViewModel,
    private val onSetAsDefaultListener: (Boolean, UserPackage?) -> Unit,
    private val onCanceledListener: () -> Unit,
) {
    private val icon = Utils.getBadgedIcon(context, applicationInfo)
    private val title =
        context.getString(role.requestTitleResource, Utils.getAppLabel(applicationInfo, context))

    private var hasInitializedRoles = false

    var uiState by
        mutableStateOf(
            RequestRoleUiState(
                isLoading = true,
                enabled = false,
                title = title,
                icon = icon,
                nonePreference = null,
                preferences = emptyList(),
                showDontAsk = false,
                isSetAsDefaultEnabled = false,
                dontAskAgain = false,
            )
        )
        private set

    fun onSetAsDefault(dontAskAgain: Boolean) {
        onSetAsDefaultListener(dontAskAgain, wearViewModel.selectedPackage.value)
    }

    fun onCanceled() {
        onCanceledListener()
    }

    fun onRestrictionIntentClick(intent: Intent) {
        context.startActivity(intent)
    }

    init {
        viewModel.liveData.observe(lifecycleOwner) { updateState() }
        viewModel.manageRoleHolderStateLiveData.observe(lifecycleOwner) { updateState() }
        wearViewModel.dontAskAgain.observe(lifecycleOwner) { updateState() }
        wearViewModel.selectedPackage.observe(lifecycleOwner) { updateState() }
    }

    private fun updateState() {
        val roleItems = viewModel.liveData.value ?: emptyList()
        val holderState =
            viewModel.manageRoleHolderStateLiveData.value
                ?: ManageRoleHolderStateLiveData.STATE_WORKING
        val dontAsk = wearViewModel.dontAskAgain.value ?: false
        var selected = wearViewModel.selectedPackage.value

        if (!hasInitializedRoles && roleItems.isNotEmpty()) {
            initializeHolderPackage(roleItems)
            initializeSelectedPackage()
            hasInitializedRoles = true
            selected = wearViewModel.selectedPackage.value
        }

        val enabled = holderState == ManageRoleHolderStateLiveData.STATE_IDLE

        uiState =
            RequestRoleUiState(
                isLoading = !hasInitializedRoles,
                enabled = enabled,
                title = title,
                icon = icon,
                nonePreference = getNonePreference(roleItems, selected),
                preferences = getPreferences(roleItems, selected),
                showDontAsk = showDontAskButton(),
                isSetAsDefaultEnabled = shouldSetAsDefaultEnabled(enabled),
                dontAskAgain = dontAsk,
            )
    }

    fun onCheckedChanged(checked: Boolean, userPackage: UserPackage?) {
        if (checked) {
            wearViewModel.selectedPackage.value = userPackage
        }
    }

    fun onDontAskAgainCheckedChanged(checked: Boolean) {
        wearViewModel.dontAskAgain.value = checked
        if (checked) {
            initializeSelectedPackage()
        }
    }

    // Only show this button when the user denied once
    private fun showDontAskButton() =
        UserDeniedManager.getInstance(context).isDeniedOnce(roleName, packageName)

    private fun getNonePreference(
        applicationItems: List<RoleApplicationItem>,
        selectedPackage: UserPackage?,
    ): RequestRolePreference? =
        if (role.shouldShowNone()) {
            val hasHolderApplication = hasHolderApplication(applicationItems)
            RequestRolePreference(
                userPackage = null,
                label = context.getString(R.string.default_app_none),
                subTitle =
                    if (!hasHolderApplication) {
                        context.getString(R.string.request_role_current_default)
                    } else {
                        null
                    },
                icon = context.getDrawable(R.drawable.ic_remove_circle),
                checked = selectedPackage == null,
                enabled =
                    if (!wearViewModel.dontAskAgain()) {
                        true
                    } else {
                        !hasHolderApplication
                    },
            )
        } else {
            null
        }

    private fun getPreferences(
        applicationItems: List<RoleApplicationItem>,
        selectedPackage: UserPackage?,
    ): List<RequestRolePreference> {
        return applicationItems
            .map { applicationItem ->
                val userPackage = UserPackage.from(applicationItem.applicationInfo)
                val user = UserHandle.getUserHandleForUid(applicationItem.applicationInfo.uid)
                val restrictionIntent =
                    role.getApplicationRestrictionIntentAsUser(
                        applicationItem.applicationInfo,
                        user,
                        context,
                    )
                RequestRolePreference(
                    userPackage = userPackage,
                    label = Utils.getAppLabel(applicationItem.applicationInfo, context),
                    subTitle =
                        if (applicationItem.isHolderApplication) {
                            context.getString(R.string.request_role_current_default)
                        } else {
                            context.getString(role.requestDescriptionResource)
                        },
                    icon = Utils.getBadgedIcon(context, applicationItem.applicationInfo),
                    checked = Objects.equals(userPackage, selectedPackage),
                    enabled =
                        if (!wearViewModel.dontAskAgain()) {
                            true
                        } else {
                            applicationItem.isHolderApplication
                        },
                    restrictionIntent = restrictionIntent,
                )
            }
            .toList()
    }

    private fun hasHolderApplication(applicationItems: List<RoleApplicationItem>): Boolean =
        applicationItems.map { it.isHolderApplication }.contains(true)

    private fun isHolderChecked(): Boolean =
        Objects.equals(wearViewModel.selectedPackage.value, wearViewModel.holderPackage)

    private fun shouldSetAsDefaultEnabled(enabled: Boolean): Boolean {
        return enabled && (wearViewModel.dontAskAgain() || !isHolderChecked())
    }

    private fun initializeHolderPackage(applicationItems: List<RoleApplicationItem>) {
        wearViewModel.holderPackage =
            applicationItems
                .find { it.isHolderApplication }
                ?.applicationInfo
                ?.let { appInfo -> UserPackage.from(appInfo) }
    }

    private fun initializeSelectedPackage() {
        if (wearViewModel.holderPackage == null) {
            wearViewModel.selectedPackage.value = null
        } else {
            wearViewModel.selectedPackage.value =
                UserPackage.of(Process.myUserHandle(), packageName)
        }
    }

    data class RequestRolePreference(
        val label: String,
        val subTitle: String?,
        val icon: Drawable?,
        val checked: Boolean,
        val enabled: Boolean,
        val userPackage: UserPackage?,
        val restrictionIntent: Intent? = null,
    )

    data class RequestRoleUiState(
        val isLoading: Boolean,
        val enabled: Boolean,
        val title: String,
        val icon: Drawable,
        val nonePreference: RequestRolePreference?,
        val preferences: List<RequestRolePreference>,
        val showDontAsk: Boolean,
        val isSetAsDefaultEnabled: Boolean,
        val dontAskAgain: Boolean,
    )
}
