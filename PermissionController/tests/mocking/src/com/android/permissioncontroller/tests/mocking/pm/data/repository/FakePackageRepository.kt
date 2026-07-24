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

package com.android.permissioncontroller.tests.mocking.pm.data.repository

import android.graphics.drawable.Drawable
import android.os.UserHandle
import com.android.permissioncontroller.permission.model.livedatatypes.LightPackageInfo
import com.android.permissioncontroller.permission.utils.ContextCompat
import com.android.permissioncontroller.pm.data.model.v31.PackageAttributionModel
import com.android.permissioncontroller.pm.data.model.v31.PackageInfoModel
import com.android.permissioncontroller.pm.data.repository.v31.PackageRepository

open class FakePackageRepository(
    private val packages: Map<String, PackageInfoModel> = emptyMap(),
    private val packageAttributions: Map<String, PackageAttributionModel> = emptyMap(),
    private val packagesAndLabels: Map<String, String> = emptyMap(),
    private val packageIcons: Map<String, Drawable> = emptyMap(),
    private val interactors: List<String> = emptyList(),
    private val settingsPackageName: String? = null,
    private val systemFeatures: Set<String> = emptySet(),
    private val launcherPackages: Set<String>? = null,
) : PackageRepository {
    override fun getPackageUid(packageName: String, user: UserHandle): Int = TEST_UID

    override fun getPackageLabel(packageName: String, user: UserHandle): String =
        packagesAndLabels[packageName] ?: packageName

    override fun getBadgedPackageIcon(packageName: String, user: UserHandle): Drawable? =
        packageIcons[packageName]

    override suspend fun getPackageInfo(
        packageName: String,
        user: UserHandle,
        flags: Int,
    ): PackageInfoModel? = packages[packageName]

    override suspend fun getLightPackageInfo(
        packageName: String,
        user: UserHandle,
        flags: Int,
    ): LightPackageInfo? = packages[packageName]?.toLightPackageInfo()

    override suspend fun getPackageAttributionInfo(
        packageName: String,
        user: UserHandle,
    ): PackageAttributionModel? = packageAttributions[packageName]

    override fun getSettingsPackageName(user: UserHandle): String? = settingsPackageName

    override fun getPackagesHoldingPermissions(
        permissions: List<String>,
        user: UserHandle,
    ): List<String> = interactors

    override suspend fun getInstalledPackages(
        user: UserHandle,
        flags: Int,
    ): List<PackageInfoModel> = packages.values.toList()

    override suspend fun getLauncherPackages(user: UserHandle): Set<String> =
        launcherPackages ?: packages.keys

    override fun hasSystemFeature(featureName: String): Boolean =
        systemFeatures.contains(featureName)

    private fun PackageInfoModel.toLightPackageInfo(): LightPackageInfo {
        return LightPackageInfo(
            packageName = packageName,
            permissions = emptyList(),
            requestedPermissions = requestedPermissions,
            requestedPermissionsFlags = requestedPermissionsFlags,
            uid = uid,
            targetSdkVersion = targetSdkVersion,
            isInstantApp = isInstantApp,
            enabled = enabled,
            appFlags = applicationFlags,
            firstInstallTime = firstInstallTime,
            lastUpdateTime = 0L,
            areAttributionsUserVisible = false,
            attributionTagsToLabels = emptyMap(),
            deviceId = ContextCompat.DEVICE_ID_DEFAULT,
        )
    }

    companion object {
        const val TEST_UID = 100203
    }
}
