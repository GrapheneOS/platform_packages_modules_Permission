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

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.android.permissioncontroller.R
import com.android.permissioncontroller.role.UserPackage
import com.android.permissioncontroller.wear.permission.components.ScrollableScreen
import com.android.permissioncontroller.wear.permission.components.material3.WearPermissionButton
import com.android.permissioncontroller.wear.permission.components.material3.WearPermissionButtonStyle
import com.android.permissioncontroller.wear.permission.components.material3.WearPermissionIconBuilder
import com.android.permissioncontroller.wear.permission.components.material3.WearPermissionListFooter
import com.android.permissioncontroller.wear.permission.components.material3.WearPermissionTextProvider
import com.android.permissioncontroller.wear.permission.components.material3.WearPermissionToggleControl
import com.android.permissioncontroller.wear.permission.components.material3.WearPermissionToggleControlStyle
import com.android.permissioncontroller.wear.permission.components.material3.WearPermissionToggleControlType
import com.android.permissioncontroller.wear.permission.components.theme.ResourceHelper
import com.android.permissioncontroller.wear.permission.components.theme.WearPermissionMaterialUIVersion

@Composable
fun WearRequestRoleScreen(helper: WearRequestRoleHelper) {
    WearRequestRoleContent(
        materialUIVersion = ResourceHelper.materialUIVersionInApp,
        uiState = helper.uiState,
        onCheckedChanged = helper::onCheckedChanged,
        onDontAskAgainCheckedChanged = helper::onDontAskAgainCheckedChanged,
        onSetAsDefault = helper::onSetAsDefault,
        onCanceled = helper::onCanceled,
        onRestrictionIntentClick = helper::onRestrictionIntentClick,
    )
}

@Composable
private fun WearRequestRoleContent(
    materialUIVersion: WearPermissionMaterialUIVersion,
    uiState: WearRequestRoleHelper.RequestRoleUiState,
    onCheckedChanged: (Boolean, UserPackage?) -> Unit,
    onDontAskAgainCheckedChanged: (Boolean) -> Unit,
    onSetAsDefault: (Boolean) -> Unit,
    onCanceled: () -> Unit,
    onRestrictionIntentClick: (android.content.Intent) -> Unit,
) {
    ScrollableScreen(
        materialUIVersion = materialUIVersion,
        imageBuilder = remember(uiState.icon) { WearPermissionIconBuilder.builder(uiState.icon) },
        title = uiState.title,
        showTimeText = false,
        isLoading = uiState.isLoading,
    ) {
        uiState.nonePreference?.let { pref ->
            item {
                WearPermissionToggleControl(
                    materialUIVersion = materialUIVersion,
                    label = pref.label,
                    iconBuilder =
                        remember(pref.icon) {
                            pref.icon?.let { WearPermissionIconBuilder.builder(it) }
                        },
                    enabled = uiState.enabled && pref.enabled,
                    checked = pref.checked,
                    onCheckedChanged = { checked -> onCheckedChanged(checked, pref.userPackage) },
                    toggleControl = WearPermissionToggleControlType.Radio,
                    labelMaxLines = Integer.MAX_VALUE,
                )
            }
            pref.subTitle?.let { subTitle ->
                item {
                    WearPermissionListFooter(
                        materialUIVersion = materialUIVersion,
                        label = WearPermissionTextProvider.Plain(subTitle),
                    )
                }
            }
        }

        for (pref in uiState.preferences) {
            item {
                WearPermissionToggleControl(
                    materialUIVersion = materialUIVersion,
                    label = pref.label,
                    iconBuilder =
                        remember(pref.icon) {
                            pref.icon?.let { WearPermissionIconBuilder.builder(it) }
                        },
                    enabled = uiState.enabled && pref.enabled,
                    checked = pref.checked,
                    onCheckedChanged = { checked ->
                        if (pref.restrictionIntent != null) {
                            onRestrictionIntentClick(pref.restrictionIntent)
                        } else {
                            onCheckedChanged(checked, pref.userPackage)
                        }
                    },
                    toggleControl = WearPermissionToggleControlType.Radio,
                )
            }
            pref.subTitle?.let { subTitle ->
                item {
                    WearPermissionListFooter(
                        materialUIVersion = materialUIVersion,
                        label = WearPermissionTextProvider.Plain(subTitle),
                    )
                }
            }
        }

        if (uiState.showDontAsk) {
            item {
                WearPermissionToggleControl(
                    materialUIVersion = materialUIVersion,
                    checked = uiState.dontAskAgain,
                    enabled = uiState.enabled,
                    onCheckedChanged = { checked -> run { onDontAskAgainCheckedChanged(checked) } },
                    label = stringResource(R.string.request_role_dont_ask_again),
                    toggleControl = WearPermissionToggleControlType.Checkbox,
                    style = WearPermissionToggleControlStyle.Transparent,
                    modifier =
                        Modifier.testTag("com.android.permissioncontroller:id/dont_ask_again"),
                )
            }
        }

        item { Spacer(modifier = Modifier.height(14.dp)) }

        item {
            WearPermissionButton(
                materialUIVersion = materialUIVersion,
                label = stringResource(R.string.request_role_set_as_default),
                style = WearPermissionButtonStyle.Primary,
                enabled = uiState.isSetAsDefaultEnabled,
                onClick = { onSetAsDefault(uiState.dontAskAgain) },
                modifier = Modifier.testTag("android:id/button1"),
            )
        }
        item {
            WearPermissionButton(
                materialUIVersion = materialUIVersion,
                label = stringResource(R.string.cancel),
                enabled = uiState.enabled,
                onClick = { onCanceled() },
                modifier = Modifier.testTag("android:id/button2"),
            )
        }
    }
}
