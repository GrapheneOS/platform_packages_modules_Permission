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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.LifecycleOwner
import com.android.permissioncontroller.permission.ui.model.ManageStandardPermissionsViewModel

/**
 * Helper class for WearManageStandardPermissionsFragment and WearManageStandardPermissionScreen.
 */
class WearManageStandardPermissionsHelper(
    context: Context,
    viewModel: ManageStandardPermissionsViewModel,
    onPermGroupClick: (String) -> Unit,
    val onCustomPermissionsClick: () -> Unit,
    val onAutoRevokedClick: () -> Unit,
    lifecycleOwner: LifecycleOwner,
) :
    WearManagePermissionsHelper(
        context = context,
        uiDataLiveData = viewModel.uiDataLiveData,
        onPermGroupClick = onPermGroupClick,
        lifecycleOwner = lifecycleOwner,
    ) {

    var numCustomPermGroups by mutableStateOf(viewModel.numCustomPermGroups.value ?: 0)
        private set

    var numAutoRevoked by mutableStateOf(viewModel.numAutoRevoked.value ?: 0)
        private set

    init {
        viewModel.numCustomPermGroups.observe(lifecycleOwner) { numCustomPermGroups = it ?: 0 }
        viewModel.numAutoRevoked.observe(lifecycleOwner) { numAutoRevoked = it ?: 0 }
    }
}
