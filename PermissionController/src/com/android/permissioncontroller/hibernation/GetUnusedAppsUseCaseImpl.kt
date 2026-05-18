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

@file:Suppress("DEPRECATION")

package com.android.permissioncontroller.hibernation

import android.Manifest
import android.annotation.SuppressLint
import android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_CANT_SAVE_STATE
import android.app.AppOpsManager
import android.app.role.RoleManager
import android.app.usage.UsageStats
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import android.os.UserHandle
import android.telephony.TelephonyManager
import android.util.Log
import androidx.preference.PreferenceManager
import com.android.modules.utils.build.SdkLevel
import com.android.permissioncontroller.DumpableLog
import com.android.permissioncontroller.PermissionControllerApplication
import com.android.permissioncontroller.appops.data.repository.v31.AppOpRepository
import com.android.permissioncontroller.device.data.repository.v31.DevicePolicyRepository
import com.android.permissioncontroller.permission.data.repository.UsageStatsRepository
import com.android.permissioncontroller.permission.data.repository.v31.ActivityRepository
import com.android.permissioncontroller.permission.data.repository.v31.EnabledSystemServicesRepository
import com.android.permissioncontroller.permission.data.repository.v31.PermissionRepository
import com.android.permissioncontroller.permission.data.repository.v31.TelephonyRepository
import com.android.permissioncontroller.permission.model.livedatatypes.LightPackageInfo
import com.android.permissioncontroller.permission.utils.Utils
import com.android.permissioncontroller.pm.data.model.v31.PackageInfoModel
import com.android.permissioncontroller.pm.data.repository.v31.PackageRepository
import com.android.permissioncontroller.role.data.repository.v31.RoleRepository
import com.android.permissioncontroller.user.data.repository.v31.UserRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield

/**
 * Modern, synchronous implementation of the unused app discovery logic. This class replaces the
 * heavy LiveData-based dependency graph with surgical system queries to avoid Binder transaction
 * overflows and improve testability.
 */
@SuppressLint("MissingPermission", "NewApi")
class GetUnusedAppsUseCaseImpl(
    private val packageRepository: PackageRepository,
    private val usageStatsRepository: UsageStatsRepository,
    private val userRepository: UserRepository,
    private val devicePolicyRepository: DevicePolicyRepository,
    private val appOpRepository: AppOpRepository,
    private val roleRepository: RoleRepository,
    private val telephonyRepository: TelephonyRepository,
    private val enabledSystemServicesRepository: EnabledSystemServicesRepository,
    private val activityRepository: ActivityRepository,
    private val defaultDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : GetUnusedAppsUseCase {

    override suspend fun invoke(context: Context): Map<UserHandle, List<LightPackageInfo>> =
        withContext(defaultDispatcher) {
            if (
                devicePolicyRepository.isDeviceManaged() &&
                    !devicePolicyRepository.isFinancedDevice()
            ) {
                DumpableLog.i(LOG_TAG, "Skipping hibernation & auto revoke - device is managed")
                return@withContext emptyMap()
            }

            val isTelevision = packageRepository.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
            val isAutomotive = packageRepository.hasSystemFeature(PackageManager.FEATURE_AUTOMOTIVE)
            val users =
                userRepository
                    .getUserProfilesIncludingCurrentUser()
                    .map { UserHandle.of(it) }
                    .filterNot { isUserExempted(it, isTelevision) }

            val unusedThresholdMs = getUnusedThresholdMs()
            val sharedPrefs = PreferenceManager.getDefaultSharedPreferences(context)
            val trackingStartTime = getStartTimeOfUnusedAppTracking(sharedPrefs)

            val unusedApps = findUnusedApps(context, users, trackingStartTime, unusedThresholdMs)

            val isSystemExemptEnabled = isSystemExemptFromHibernationEnabled()

            // Filter unused apps for system or user exemptions.
            val filteredUnusedApps = mutableMapOf<UserHandle, List<LightPackageInfo>>()
            for ((user, userApps) in unusedApps) {
                val exemptedPackages =
                    getHibernationExemptions(user, userApps, isAutomotive, isSystemExemptEnabled)

                val filteredUserApps =
                    userApps
                        .filterNot { it.packageName in exemptedPackages }
                        .mapNotNull { pkg ->
                            val importance =
                                activityRepository.getPackageImportance(pkg.packageName, user)
                            if (importance <= IMPORTANCE_CANT_SAVE_STATE) {
                                DumpableLog.i(
                                    LOG_TAG,
                                    "Skipping hibernation - ${pkg.packageName} running with importance $importance",
                                )
                                return@mapNotNull null
                            }
                            val lightPkgInfo =
                                packageRepository.getLightPackageInfo(pkg.packageName, user)
                            if (lightPkgInfo == null) {
                                DumpableLog.w(
                                    LOG_TAG,
                                    "Unused ${pkg.packageName} package not found.",
                                )
                            }
                            lightPkgInfo
                        }
                filteredUnusedApps[user] = filteredUserApps
                yield()
            }

            if (Log.isLoggable(LOG_TAG, Log.DEBUG)) {
                for ((user, userApps) in filteredUnusedApps) {
                    DumpableLog.d(
                        LOG_TAG,
                        "Filtered unused apps for $user: ${userApps.map { it.packageName }}",
                    )
                }
            }

            filteredUnusedApps
        }

    private suspend fun isUserExempted(user: UserHandle, isTelevision: Boolean): Boolean {
        if (!userRepository.isUserUnlocked(user)) {
            if (Log.isLoggable(LOG_TAG, Log.DEBUG)) {
                DumpableLog.d(LOG_TAG, "Skipping user $user - user is locked")
            }
            return true
        }
        if (!userRepository.isUserEnabled(user)) {
            if (Log.isLoggable(LOG_TAG, Log.DEBUG)) {
                DumpableLog.d(LOG_TAG, "Skipping user $user - user profile is disabled")
            }
            return true
        }
        if (userRepository.isManagedProfile(user) && !isTelevision) {
            if (Log.isLoggable(LOG_TAG, Log.DEBUG)) {
                DumpableLog.d(LOG_TAG, "Skipping user $user - user is a managed profile")
            }
            return true
        }
        if (Utils.isHsuAppManagementEnabled() && Utils.isHeadlessSystemUser(user)) {
            if (Log.isLoggable(LOG_TAG, Log.DEBUG)) {
                DumpableLog.d(LOG_TAG, "Skipping user $user - user is a headless system user")
            }
            return true
        }
        return false
    }

    private suspend fun fetchUsageStats(
        users: List<UserHandle>,
        thresholdMs: Long,
    ): Map<UserHandle, Map<String, UsageStats>> {
        return users
            .mapNotNull { user ->
                val stats = usageStatsRepository.getUsageStats(user, thresholdMs)
                if (stats == null) {
                    DumpableLog.w(LOG_TAG, "No usage stats found for $user")
                    return@mapNotNull null
                }
                user to stats.aggregateByMostRecentUsage()
            }
            .toMap()
    }

    // different from legacy impl, it ensures we choose recent usage for a package.
    private fun List<UsageStats>.aggregateByMostRecentUsage(): Map<String, UsageStats> {
        return this.groupingBy { it.packageName }
            .reduce { _, accumulator, element ->
                if (element.lastTimePackageUsed() > accumulator.lastTimePackageUsed()) {
                    element
                } else {
                    accumulator
                }
            }
    }

    private suspend fun findUnusedApps(
        context: Context,
        users: List<UserHandle>,
        trackingStartTime: Long,
        unusedThresholdMs: Long,
    ): Map<UserHandle, List<PackageInfoModel>> {
        val now = System.currentTimeMillis()
        val unusedApps = mutableMapOf<UserHandle, List<PackageInfoModel>>()
        val allPackagesByUser =
            users.associateWith { user -> packageRepository.getInstalledPackages(user, flags = 0) }
        val allPackagesByUserByUid =
            allPackagesByUser.mapValues { (_, pkgs) -> pkgs.groupBy { it.uid } }
        val userStats = fetchUsageStats(users, unusedThresholdMs)

        for ((user, statsMap) in userStats) {
            val installedUserApps = allPackagesByUser[user] ?: continue
            val unusedUserApps =
                installedUserApps.filter { packageInfo ->
                    val uidPackages =
                        allPackagesByUserByUid[user]!![packageInfo.uid]?.map { it.packageName }
                            ?: emptyList()

                    var lastTimePkgUsed = 0L
                    for (pkgName in uidPackages) {
                        statsMap[pkgName]?.let {
                            lastTimePkgUsed = maxOf(lastTimePkgUsed, it.lastTimePackageUsed())
                        }
                    }

                    lastTimePkgUsed =
                        maxOf(lastTimePkgUsed, packageInfo.firstInstallTime, trackingStartTime)

                    if (isPackageCrossProfile(context, packageInfo.uid)) {
                        for ((otherUser, otherStatsMap) in userStats) {
                            if (otherUser == user) {
                                continue
                            }
                            otherStatsMap[packageInfo.packageName]?.let {
                                lastTimePkgUsed = maxOf(lastTimePkgUsed, it.lastTimePackageUsed())
                            }
                        }
                    }
                    now - lastTimePkgUsed > unusedThresholdMs
                }
            unusedApps[user] = unusedUserApps
        }

        if (Log.isLoggable(LOG_TAG, Log.DEBUG)) {
            for ((user, userApps) in unusedApps) {
                DumpableLog.d(
                    LOG_TAG,
                    "Unused apps by usage stats for $user: ${userApps.map { it.packageName }}",
                )
            }
        }

        return unusedApps
    }

    private fun UsageStats.lastTimePackageUsed(): Long {
        var lastTimePkgUsed = this.lastTimeVisible
        if (SdkLevel.isAtLeastS()) {
            lastTimePkgUsed = maxOf(lastTimePkgUsed, this.lastTimeAnyComponentUsed)
        }
        return lastTimePkgUsed
    }

    private fun isPackageCrossProfile(context: Context, uid: Int): Boolean {
        return context.checkPermission(Manifest.permission.INTERACT_ACROSS_PROFILES, -1, uid) ==
            PackageManager.PERMISSION_GRANTED ||
            context.checkPermission(Manifest.permission.INTERACT_ACROSS_USERS, -1, uid) ==
                PackageManager.PERMISSION_GRANTED ||
            context.checkPermission(Manifest.permission.INTERACT_ACROSS_USERS_FULL, -1, uid) ==
                PackageManager.PERMISSION_GRANTED
    }

    private suspend fun getHibernationExemptions(
        user: UserHandle,
        candidateApps: List<PackageInfoModel>,
        isAutomotive: Boolean,
        isSystemExemptEnabled: Boolean,
    ): Set<String> =
        withContext(defaultDispatcher) {
            val userContext = Utils.getUserContext(PermissionControllerApplication.get(), user)

            val exemptRoleHolders =
                HIBERNATION_EXEMPT_ROLES.flatMap { role ->
                        roleRepository.getRoleHolders(role, user)
                    }
                    .toSet()
            val launcherPkgs = packageRepository.getLauncherPackages(user)
            val activeDeviceAdmins =
                devicePolicyRepository.getActiveDeviceAdmins(user).map { it.packageName }.toSet()
            val enabledDeviceAdminPkgs =
                enabledSystemServicesRepository.getEnabledDeviceAdmins(user, activeDeviceAdmins)
            val activeServicesPkgs =
                enabledSystemServicesRepository.getActiveServicesPackages(user) +
                    enabledDeviceAdminPkgs
            val phoneAccountPkgs = telephonyRepository.getSelfManagedPhoneAccounts()

            val exemptedPackages = mutableSetOf<String>()

            for (pkg in candidateApps) {
                val packageName = pkg.packageName

                if (
                    isPackageHibernationExemptBySystem(
                        pkg,
                        launcherPkgs,
                        activeServicesPkgs,
                        exemptRoleHolders,
                        phoneAccountPkgs,
                        isSystemExemptEnabled,
                        userContext,
                        user,
                    )
                ) {
                    exemptedPackages.add(packageName)
                    continue
                }

                if (isPackageHibernationExemptByUser(pkg, isAutomotive)) {
                    exemptedPackages.add(packageName)
                    continue
                }
            }

            exemptedPackages
        }

    private fun hasCallRelatedPermissions(uid: Int, userContext: Context): Boolean {
        return userContext.checkPermission(Manifest.permission.MANAGE_OWN_CALLS, -1, uid) ==
            PackageManager.PERMISSION_GRANTED &&
            userContext.checkPermission(Manifest.permission.RECORD_AUDIO, -1, uid) ==
                PackageManager.PERMISSION_GRANTED &&
            userContext.checkPermission(Manifest.permission.WRITE_CALL_LOG, -1, uid) ==
                PackageManager.PERMISSION_GRANTED
    }

    private suspend fun isPackageHibernationExemptBySystem(
        pkg: PackageInfoModel,
        launcherPkgs: Set<String>,
        activeServicesPkgs: Set<String>,
        exemptRoleHolders: Set<String>,
        phoneAccountPkgs: Set<String>,
        isSystemExemptEnabled: Boolean,
        userContext: Context,
        user: UserHandle,
    ): Boolean {
        val packageName = pkg.packageName

        if (
            hasCallRelatedPermissions(pkg.uid, userContext) &&
                phoneAccountPkgs.contains(packageName)
        ) {
            if (Log.isLoggable(LOG_TAG, Log.DEBUG)) {
                DumpableLog.d(LOG_TAG, "Exempted $packageName - caller app")
            }
            return true
        }

        if (!launcherPkgs.contains(packageName)) {
            if (Log.isLoggable(LOG_TAG, Log.DEBUG)) {
                DumpableLog.d(LOG_TAG, "Exempted $packageName - Package is not on launcher")
            }
            return true
        }
        if (activeServicesPkgs.contains(packageName)) {
            if (Log.isLoggable(LOG_TAG, Log.DEBUG)) {
                DumpableLog.d(LOG_TAG, "Exempted $packageName - Has exempt components")
            }
            return true
        }
        if (UserHandle.getAppId(pkg.uid) == Process.SYSTEM_UID) {
            if (Log.isLoggable(LOG_TAG, Log.DEBUG)) {
                DumpableLog.d(LOG_TAG, "Exempted $packageName - Package shares system uid")
            }
            return true
        }
        if (
            telephonyRepository.checkCarrierPrivileges(packageName, user) ==
                TelephonyManager.CARRIER_PRIVILEGE_STATUS_HAS_ACCESS
        ) {
            if (Log.isLoggable(LOG_TAG, Log.DEBUG)) {
                DumpableLog.d(LOG_TAG, "Exempted $packageName - carrier privileged")
            }
            return true
        }
        if (
            userContext.checkPermission(
                Manifest.permission.READ_PRIVILEGED_PHONE_STATE,
                -1,
                pkg.uid,
            ) == PackageManager.PERMISSION_GRANTED
        ) {
            if (Log.isLoggable(LOG_TAG, Log.DEBUG)) {
                DumpableLog.d(
                    LOG_TAG,
                    "Exempted $packageName - holder of READ_PRIVILEGED_PHONE_STATE",
                )
            }
            return true
        }
        if (exemptRoleHolders.contains(packageName)) {
            if (Log.isLoggable(LOG_TAG, Log.DEBUG)) {
                DumpableLog.d(LOG_TAG, "Exempted $packageName - emergency app")
            }
            return true
        }

        if (SdkLevel.isAtLeastS()) {
            val hasInstallOrUpdate =
                userContext.checkPermission(Manifest.permission.INSTALL_PACKAGES, -1, pkg.uid) ==
                    PackageManager.PERMISSION_GRANTED ||
                    userContext.checkPermission(
                        Manifest.permission.INSTALL_PACKAGE_UPDATES,
                        -1,
                        pkg.uid,
                    ) == PackageManager.PERMISSION_GRANTED
            val opMode =
                appOpRepository.checkOpRawNoThrow(
                    AppOpsManager.OPSTR_REQUEST_INSTALL_PACKAGES,
                    pkg.uid,
                    packageName,
                )
            // Different from legacy impl to improve performance.
            if (hasInstallOrUpdate && opMode == AppOpsManager.MODE_ALLOWED) {
                if (Log.isLoggable(LOG_TAG, Log.DEBUG)) {
                    DumpableLog.d(LOG_TAG, "Exempted $packageName - installer app")
                }
                return true
            }
        }

        if (isSystemExemptEnabled) {
            val opMode =
                appOpRepository.checkOpRawNoThrow(
                    AppOpsManager.OPSTR_SYSTEM_EXEMPT_FROM_HIBERNATION,
                    pkg.uid,
                    packageName,
                )
            if (opMode == AppOpsManager.MODE_ALLOWED) {
                if (Log.isLoggable(LOG_TAG, Log.DEBUG)) {
                    DumpableLog.d(
                        LOG_TAG,
                        "Exempted $packageName - has OP_SYSTEM_EXEMPT_FROM_HIBERNATION",
                    )
                }
                return true
            }
        }

        return false
    }

    /** Whether User has disabled hibernation/auto-revoke for the package on App info page. */
    private fun isPackageHibernationExemptByUser(
        pkg: PackageInfoModel,
        isAutomotive: Boolean,
    ): Boolean {
        val mode =
            appOpRepository.checkOpRawNoThrow(
                AppOpsManager.OPSTR_AUTO_REVOKE_PERMISSIONS_IF_UNUSED,
                pkg.uid,
                pkg.packageName,
            )

        if (mode == AppOpsManager.MODE_DEFAULT) {
            if (hibernationTargetsPreSApps()) {
                return false
            }
            val maxTargetSdk =
                if (isAutomotive) {
                    android.os.Build.VERSION_CODES.R
                } else {
                    android.os.Build.VERSION_CODES.Q
                }
            return pkg.targetSdkVersion <= maxTargetSdk
        }

        return mode != AppOpsManager.MODE_ALLOWED
    }

    companion object {
        private const val LOG_TAG = "GetUnusedAppsUseCase"

        private val HIBERNATION_EXEMPT_ROLES = buildList {
            add(RoleManager.ROLE_EMERGENCY)
            if (SdkLevel.isAtLeastS()) {
                add(RoleManager.ROLE_SYSTEM_WELLBEING)
            }
            if (SdkLevel.isAtLeastT()) {
                add(RoleManager.ROLE_DEVICE_POLICY_MANAGEMENT)
            }
        }

        fun create(): GetUnusedAppsUseCaseImpl {
            val app = PermissionControllerApplication.get()
            return GetUnusedAppsUseCaseImpl(
                packageRepository = PackageRepository.getInstance(app),
                usageStatsRepository = UsageStatsRepository.getInstance(app),
                userRepository = UserRepository.getInstance(app),
                devicePolicyRepository = DevicePolicyRepository.getInstance(app),
                appOpRepository =
                    AppOpRepository.getInstance(app, PermissionRepository.getInstance(app)),
                roleRepository = RoleRepository.getInstance(app),
                telephonyRepository = TelephonyRepository.getInstance(app),
                enabledSystemServicesRepository = EnabledSystemServicesRepository.getInstance(app),
                activityRepository = ActivityRepository.getInstance(app),
            )
        }
    }
}
