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

package com.android.permissioncontroller.permission.ui.wear

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.android.permissioncontroller.R
import com.android.permissioncontroller.permission.utils.StringUtils
import com.android.permissioncontroller.wear.permission.components.ScrollableScreen
import com.android.permissioncontroller.wear.permission.components.material3.WearPermissionButton
import com.android.permissioncontroller.wear.permission.components.material3.WearPermissionIconBuilder

@Composable
fun WearManageStandardPermissionScreen(helper: WearManageStandardPermissionsHelper) {
    WearManageStandardPermissionContent(
        isLoading = helper.isLoading,
        permGroupChipParams = helper.permGroupChipParams,
        numCustomPermGroups = helper.numCustomPermGroups,
        numAutoRevoked = helper.numAutoRevoked,
        onPermGroupClick = helper.onPermGroupClick,
        onCustomPermissionsClick = helper.onCustomPermissionsClick,
        onAutoRevokedClick = helper.onAutoRevokedClick,
    )
}

@Composable
internal fun WearManageStandardPermissionContent(
    isLoading: Boolean,
    permGroupChipParams: List<PermGroupChipParam>,
    numCustomPermGroups: Int,
    numAutoRevoked: Int,
    onPermGroupClick: (String) -> Unit,
    onCustomPermissionsClick: () -> Unit,
    onAutoRevokedClick: () -> Unit,
) {
    ScrollableScreen(
        title = stringResource(R.string.app_permission_manager),
        isLoading = isLoading,
    ) {
        for (params in permGroupChipParams) {
            item {
                WearPermissionButton(
                    label = params.label,
                    labelMaxLines = 3,
                    iconBuilder = params.icon?.let { WearPermissionIconBuilder.builder(it) },
                    secondaryLabel = params.secondaryLabel,
                    secondaryLabelMaxLines = 3,
                    onClick = { onPermGroupClick(params.permGroupName) },
                )
            }
        }

        if (numCustomPermGroups > 0) {
            item {
                WearPermissionButton(
                    label = stringResource(R.string.additional_permissions),
                    labelMaxLines = 3,
                    iconBuilder = WearPermissionIconBuilder.builder(R.drawable.ic_more_horizontal),
                    secondaryLabel =
                        StringUtils.getIcuPluralsString(
                            LocalContext.current,
                            R.string.additional_permissions_more,
                            numCustomPermGroups,
                        ),
                    secondaryLabelMaxLines = 3,
                    onClick = onCustomPermissionsClick,
                )
            }
        }

        if (numAutoRevoked > 0) {
            item {
                WearPermissionButton(
                    label = stringResource(R.string.auto_revoke_permission_notification_title),
                    labelMaxLines = 3,
                    iconBuilder = WearPermissionIconBuilder.builder(R.drawable.ic_info),
                    secondaryLabel = stringResource(R.string.auto_revoke_setting_subtitle),
                    secondaryLabelMaxLines = 3,
                    onClick = onAutoRevokedClick,
                )
            }
        }
    }
}
