/*
 * Copyright (C) 2024 The Android Open Source Project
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

import android.content.Context
import android.graphics.drawable.Drawable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LiveData
import com.android.modules.utils.build.SdkLevel
import com.android.permissioncontroller.R
import com.android.permissioncontroller.permission.model.livedatatypes.PermGroupPackagesUiInfo
import com.android.permissioncontroller.permission.utils.KotlinUtils.getPermGroupIcon
import com.android.permissioncontroller.permission.utils.KotlinUtils.getPermGroupLabel
import com.android.permissioncontroller.permission.utils.Utils
import java.text.Collator

/** Base helper class for managing Wear permission screens. */
abstract class WearManagePermissionsHelper(
    protected val context: Context,
    uiDataLiveData: LiveData<Map<String, PermGroupPackagesUiInfo?>>,
    val onPermGroupClick: (String) -> Unit,
    lifecycleOwner: LifecycleOwner,
) {
    protected var permissionGroups by
        mutableStateOf<Map<String, PermGroupPackagesUiInfo?>?>(uiDataLiveData.value)

    open val isLoading by derivedStateOf {
        val groups = permissionGroups
        groups == null || (groups.isNotEmpty() && !groups.values.any { it != null })
    }

    val permGroupChipParams by derivedStateOf {
        getPermGroupChipParams(permissionGroups ?: emptyMap())
    }

    init {
        uiDataLiveData.observe(lifecycleOwner) { permissionGroups = it }
    }

    private fun getPermGroupChipParams(
        permissionGroups: Map<String, PermGroupPackagesUiInfo?>
    ): List<PermGroupChipParam> {
        val collator = Collator.getInstance(context.resources.configuration.locales.get(0))
        val summary =
            if (context.resources.getBoolean(R.bool.config_useAlternativePermGroupSummary)) {
                R.string.app_permissions_group_summary2
            } else {
                R.string.app_permissions_group_summary
            }
        return permissionGroups
            // Removing Health Connect from the list of permissions to fix b/331260850
            .let {
                if (SdkLevel.isAtLeastB()) {
                    it
                } else {
                    it.filterNot { Utils.isHealthPermissionGroup(it.key) }
                }
            }
            .mapNotNull {
                val uiInfo = it.value ?: return@mapNotNull null
                PermGroupChipParam(
                    permGroupName = it.key,
                    label = getPermGroupLabel(context, it.key).toString(),
                    icon = getPermGroupIcon(context, it.key),
                    secondaryLabel =
                        context.getString(summary, uiInfo.nonSystemGranted, uiInfo.nonSystemTotal),
                )
            }
            .sortedWith { lhs, rhs -> collator.compare(lhs.label, rhs.label) }
            .toList()
    }
}

data class PermGroupChipParam(
    val permGroupName: String,
    val label: String,
    val icon: Drawable?,
    val secondaryLabel: String,
)
