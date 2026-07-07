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

package com.android.permissioncontroller.hibernation

import android.annotation.SuppressLint
import android.app.Application
import android.content.pm.PackageInfo
import android.content.pm.PackageManager.FLAG_PERMISSION_AUTO_REVOKED
import android.os.Build
import android.os.UserHandle
import android.util.Log
import com.android.permissioncontroller.DumpableLog
import com.android.permissioncontroller.hibernation.data.repository.HibernationRepository
import com.android.permissioncontroller.hibernation.data.repository.HibernationRepositoryImpl
import com.android.permissioncontroller.permission.data.repository.UsageStatsRepository
import com.android.permissioncontroller.permission.data.repository.v31.PermissionRepository
import com.android.permissioncontroller.permission.utils.PermissionMapping
import com.android.permissioncontroller.pm.data.model.v31.PackageInfoModel
import com.android.permissioncontroller.pm.data.repository.v31.PackageRepository
import com.android.permissioncontroller.user.data.repository.v31.UserRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Implementation of [GetHibernatedOrAutoRevokedPackagesUseCase] that queries repositories and
 * [android.apphibernation.AppHibernationManager] synchronously to find optimized unused apps.
 */
@SuppressLint("NewApi")
class GetHibernatedOrAutoRevokedPackagesUseCaseImpl(
    private val packageRepository: PackageRepository,
    private val permissionRepository: PermissionRepository,
    private val usageStatsRepository: UsageStatsRepository,
    private val userRepository: UserRepository,
    private val hibernationRepository: HibernationRepository,
    private val defaultDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val unusedThresholdMsProvider: () -> Long = { getUnusedThresholdMs() },
    private val isHibernationEnabledProvider: () -> Boolean = { isHibernationEnabled() },
    private val currentTimeProvider: () -> Long = { System.currentTimeMillis() },
) : GetHibernatedOrAutoRevokedPackagesUseCase {

    /** @return Map of <package name, user handle> to the set of auto-revoked permissions it has. */
    override suspend fun invoke(): Map<Pair<String, UserHandle>, Set<String>> =
        withContext(defaultDispatcher) {
            val allUsers =
                userRepository.getUserProfilesIncludingCurrentUser().map { UserHandle.of(it) }
            val exemptUsers = getExemptUsers(userRepository, packageRepository).toSet()
            val users = allUsers - exemptUsers

            val hibernatedOrAutoRevokedApps = mutableMapOf<Pair<String, UserHandle>, Set<String>>()

            val unusedThresholdMs = unusedThresholdMsProvider()
            val now = currentTimeProvider()

            val userStats = fetchUsageStats(users, unusedThresholdMs, usageStatsRepository)

            for (user in users) {
                // 1. Fetch packages with flags = 0 (extremely cheap, no permissions upfront!)
                val installedPackages = packageRepository.getInstalledPackages(user, flags = 0)

                val hibernatingPackages =
                    if (isHibernationEnabledProvider()) {
                        hibernationRepository.getHibernatingPackages(user)
                    } else {
                        emptySet()
                    }

                val statsMap = userStats[user]

                // Apps are considered hibernated/auto-revoked if either:
                // 1) App is hibernated
                // 2) App is unused and has an auto-revoked permission
                for (pkg in installedPackages) {
                    val packageName = pkg.packageName

                    // Check if it is currently hibernating (1 bulk lookup, extremely cheap!)
                    val isHibernating = packageName in hibernatingPackages

                    // Check if it was used recently. If yes, we can only skip it if it is NOT
                    // hibernating!
                    // (Matching legacy logic: hibernating apps are not filtered out by usage stats,
                    // unless they have auto-revoked perms).
                    val lastUsedTime =
                        getLastTimePackageUsed(statsMap?.get(packageName), pkg.firstInstallTime)
                    val isUsedRecently = (now - lastUsedTime) < unusedThresholdMs
                    if (isUsedRecently && !isHibernating) {
                        continue
                    }

                    // To check auto-revocation (or to get the revoked permission list for
                    // hibernating packages), we query its full PackageInfo with permissions ON
                    // DEMAND.
                    if (isHibernating || pkg.targetSdkVersion >= Build.VERSION_CODES.M) {
                        val pkgWithPerms = packageRepository.getPackageInfo(packageName, user)

                        // Package may have been racily removed since the initial installed packages
                        // query
                        if (pkgWithPerms == null) {
                            continue
                        }

                        val autoRevokedGroups = getAutoRevokedGroupsForPackage(pkgWithPerms, user)

                        if (isHibernating || autoRevokedGroups.isNotEmpty()) {
                            hibernatedOrAutoRevokedApps[packageName to user] = autoRevokedGroups
                        }
                    }
                }
            }

            if (Log.isLoggable(LOG_TAG, Log.DEBUG)) {
                DumpableLog.d(
                    LOG_TAG,
                    "Found hibernated or auto-revoked unused apps: $hibernatedOrAutoRevokedApps",
                )
            }

            hibernatedOrAutoRevokedApps
        }

    private suspend fun getAutoRevokedGroupsForPackage(
        pkg: PackageInfoModel,
        user: UserHandle,
    ): Set<String> {
        val autoRevokedGroups = mutableSetOf<String>()
        val packageName = pkg.packageName

        val requestedPermissions = pkg.requestedPermissions
        val requestedPermissionsFlags = pkg.requestedPermissionsFlags

        for (idx in requestedPermissions.indices) {
            val requestedPerm = requestedPermissions[idx]
            val group = PermissionMapping.getGroupOfPlatformPermission(requestedPerm) ?: continue

            if (group in autoRevokedGroups) {
                continue
            }

            val granted =
                (requestedPermissionsFlags[idx] and PackageInfo.REQUESTED_PERMISSION_GRANTED) != 0
            if (pkg.targetSdkVersion < Build.VERSION_CODES.M || !granted) {
                val flags =
                    permissionRepository.getPermissionFlags(requestedPerm, packageName, user)
                if ((flags and FLAG_PERMISSION_AUTO_REVOKED) != 0) {
                    autoRevokedGroups.add(group)
                }
            }
        }

        return autoRevokedGroups
    }

    @SuppressLint("NewApi")
    companion object {
        private const val LOG_TAG = "GetHibOrAutoRevPackages"

        fun create(app: Application): GetHibernatedOrAutoRevokedPackagesUseCaseImpl {
            val permissionRepository = PermissionRepository.getInstance(app)
            return GetHibernatedOrAutoRevokedPackagesUseCaseImpl(
                packageRepository = PackageRepository.getInstance(app),
                permissionRepository = permissionRepository,
                usageStatsRepository = UsageStatsRepository.getInstance(app),
                userRepository = UserRepository.getInstance(app),
                hibernationRepository = HibernationRepositoryImpl.getInstance(app),
            )
        }
    }
}
