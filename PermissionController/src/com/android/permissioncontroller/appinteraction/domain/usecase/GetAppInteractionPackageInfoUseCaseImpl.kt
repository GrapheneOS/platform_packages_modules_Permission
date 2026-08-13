/*
 * Copyright (C) 2026 The Android Open Source Project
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

package com.android.permissioncontroller.appinteraction.domain.usecase

import android.content.Context
import android.os.Build
import android.os.UserHandle
import androidx.annotation.RequiresApi
import com.android.permissioncontroller.R
import com.android.permissioncontroller.appinteraction.data.repository.AppInteractionRepository
import com.android.permissioncontroller.appinteraction.domain.model.v31.AppInteractionPackageInfo
import com.android.permissioncontroller.appinteraction.domain.usecase.v31.GetAppInteractionPackageInfoUseCase
import com.android.permissioncontroller.pm.data.repository.v31.PackageRepository

/**
 * This use case returns a
 * [com.android.permissioncontroller.appinteraction.domain.model.v31.AppInteractionPackageInfo] for
 * the specified package and user
 *
 * @param packageRepository The repository to use to get the package labels and icons.
 */
@RequiresApi(Build.VERSION_CODES_FULL.CINNAMON_BUN)
class GetAppInteractionPackageInfoUseCaseImpl(private val packageRepository: PackageRepository) :
    GetAppInteractionPackageInfoUseCase {
    override operator fun invoke(
        packageName: String,
        context: Context,
        user: UserHandle,
    ): AppInteractionPackageInfo {
        val label =
            if (
                packageName ==
                    AppInteractionRepository.Companion.DEVICE_SETTINGS_TARGET_PACKAGE_NAME
            ) {
                context.getString(R.string.app_interaction_device_settings_target_title)
            } else {
                packageRepository.getPackageLabel(packageName, user)
            }

        val icon =
            if (
                packageName ==
                    AppInteractionRepository.Companion.DEVICE_SETTINGS_TARGET_PACKAGE_NAME
            ) {
                val settingsPackageName = packageRepository.getSettingsPackageName(user)
                settingsPackageName?.let {
                    packageRepository.getBadgedPackageIcon(settingsPackageName, user)
                } ?: context.getDrawable(R.drawable.ic_app_interaction_target_device_settings)
            } else {
                packageRepository.getBadgedPackageIcon(packageName, user)
            }
        return AppInteractionPackageInfo(packageName, label, icon)
    }
}
