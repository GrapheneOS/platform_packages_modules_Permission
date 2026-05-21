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

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.wear.compose.material.Text
import com.android.permission.flags.Flags
import com.android.permissioncontroller.role.ui.wear.model.ConfirmDialogArgs
import com.android.permissioncontroller.wear.permission.components.ScrollableScreen
import com.android.permissioncontroller.wear.permission.components.material3.DialogButtonContent
import com.android.permissioncontroller.wear.permission.components.material3.WearPermissionConfirmationDialog
import com.android.permissioncontroller.wear.permission.components.material3.WearPermissionIconBuilder
import com.android.permissioncontroller.wear.permission.components.material3.WearPermissionListFooter
import com.android.permissioncontroller.wear.permission.components.material3.WearPermissionListSubHeader
import com.android.permissioncontroller.wear.permission.components.material3.WearPermissionTextProvider
import com.android.permissioncontroller.wear.permission.components.material3.WearPermissionToggleControl
import com.android.permissioncontroller.wear.permission.components.material3.WearPermissionToggleControlStyle
import com.android.permissioncontroller.wear.permission.components.material3.WearPermissionToggleControlType
import com.android.permissioncontroller.wear.permission.components.theme.ResourceHelper
import com.android.permissioncontroller.wear.permission.components.theme.WearPermissionMaterialUIVersion

@Composable
fun WearDefaultAppScreen(helper: WearDefaultAppHelper) {
    val recommendedItems by helper.recommendedAppsLiveData.observeAsState(emptyList())
    val otherItems by helper.otherAppsLiveData.observeAsState(emptyList())
    val noneEntry by helper.noneEntryLiveData.observeAsState(null)
    val isLoading by helper.isLoadingLiveData.observeAsState(true)

    val showConfirmDialog by
        helper.confirmDialogViewModel.showConfirmDialogLiveData.observeAsState(false)
    val materialUIVersion = ResourceHelper.materialUIVersionInSettings
    Box {
        WearDefaultAppContent(isLoading, recommendedItems, otherItems, noneEntry, helper)
        ConfirmDialog(
            materialUIVersion = materialUIVersion,
            showDialog = showConfirmDialog,
            args = helper.confirmDialogViewModel.confirmDialogArgs,
        )
    }
}

@Composable
private fun WearDefaultAppContent(
    isLoading: Boolean,
    recommendedItems: List<WearRoleAppEntryInfo>,
    otherItems: List<WearRoleAppEntryInfo>,
    noneEntry: WearRoleAppEntryInfo?,
    helper: WearDefaultAppHelper,
) {
    ScrollableScreen(title = helper.getTitle(), isLoading = isLoading) {
        if (Flags.defaultAppsRecommendationEnabled() && recommendedItems.isNotEmpty()) {
            helper.recommendedItemTitle()?.let {
                item { WearPermissionListSubHeader(isFirstItemInAList = true) { Text(text = it) } }
            }
            for (itemInfo in recommendedItems) {
                item { RoleApplicationEntryToggle(itemInfo) }
            }
            helper.recommendedItemDescription()?.let {
                item { WearPermissionListFooter(label = WearPermissionTextProvider.Plain(it)) }
            }
            // Add other items title if other items is not empty.
            if (noneEntry != null || otherItems.isNotEmpty()) {
                helper.otherItemsTitle()?.let {
                    item {
                        WearPermissionListSubHeader(isFirstItemInAList = false) { Text(text = it) }
                    }
                }
            }
        }
        noneEntry?.run { item { RoleApplicationEntryToggle(this) } }
        for (itemInfo in otherItems) {
            item { RoleApplicationEntryToggle(itemInfo) }
        }
        item {
            WearPermissionListFooter(
                label = WearPermissionTextProvider.Plain(helper.getDescription())
            )
        }
    }
}

@Composable
private fun RoleApplicationEntryToggle(itemInfo: WearRoleAppEntryInfo) =
    WearPermissionToggleControl(
        label = itemInfo.title,
        iconBuilder = itemInfo.icon?.let { WearPermissionIconBuilder.builder(it) },
        style =
            if (itemInfo.isEnabled) {
                WearPermissionToggleControlStyle.Default
            } else {
                WearPermissionToggleControlStyle.DisabledLike
            },
        secondaryLabel = itemInfo.summary,
        checked = itemInfo.checked,
        onCheckedChanged = { _ -> itemInfo.onClick() },
        toggleControl = WearPermissionToggleControlType.Radio,
        labelMaxLines = Integer.MAX_VALUE,
        secondaryLabelMaxLines = Integer.MAX_VALUE,
    )

@Composable
private fun ConfirmDialog(
    materialUIVersion: WearPermissionMaterialUIVersion,
    showDialog: Boolean,
    args: ConfirmDialogArgs?,
) {
    args?.run {
        WearPermissionConfirmationDialog(
            materialUIVersion = materialUIVersion,
            show = showDialog,
            title = info.title?.toString(),
            message = info.message.toString(),
            positiveButtonContent = DialogButtonContent(onClick = onOkButtonClick),
            negativeButtonContent = DialogButtonContent(onClick = onCancelButtonClick),
        )
    }
}
