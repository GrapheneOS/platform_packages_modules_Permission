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
import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.app.ActivityManager
import android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_CANT_SAVE_STATE
import android.app.AppOpsManager
import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.app.role.RoleManager
import android.app.usage.UsageStats
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import android.printservice.PrintService
import android.provider.Settings
import android.service.autofill.AutofillService
import android.service.dreams.DreamService
import android.service.notification.NotificationListenerService
import android.service.voice.VoiceInteractionService
import android.service.wallpaper.WallpaperService
import android.telecom.TelecomManager
import android.telephony.TelephonyManager
import android.util.Log
import android.view.inputmethod.InputMethod
import androidx.preference.PreferenceManager
import com.android.modules.utils.build.SdkLevel
import com.android.permissioncontroller.DumpableLog
import com.android.permissioncontroller.PermissionControllerApplication
import com.android.permissioncontroller.permission.data.repository.UsageStatsRepository
import com.android.permissioncontroller.permission.model.livedatatypes.LightPackageInfo
import com.android.permissioncontroller.permission.utils.EnabledServicesUtils
import com.android.permissioncontroller.permission.utils.Utils
import com.android.permissioncontroller.pm.data.model.v31.PackageInfoModel
import com.android.permissioncontroller.pm.data.repository.v31.PackageRepository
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
    private val packageRepository: PackageRepository =
        PackageRepository.getInstance(PermissionControllerApplication.get()),
    private val usageStatsRepository: UsageStatsRepository =
        UsageStatsRepository.getInstance(PermissionControllerApplication.get()),
) : GetUnusedAppsUseCase {
    private val LOG_TAG = "GetUnusedAppsUseCase"

    override suspend fun invoke(context: Context): Map<UserHandle, List<LightPackageInfo>> =
        withContext(Dispatchers.Default) {
            if (isDeviceManagedAndNotFinanced(context)) {
                DumpableLog.i(LOG_TAG, "Skipping hibernation & auto revoke - device is managed")
                return@withContext emptyMap()
            }

            val userManager =
                context.getSystemService(UserManager::class.java) ?: return@withContext emptyMap()
            val users =
                userManager.userProfiles.filter { user ->
                    userManager.isUserUnlocked(user) && !Utils.isUserDisabledOrWorkProfile(user)
                }

            val unusedThresholdMs = getUnusedThresholdMs()
            val sharedPrefs = PreferenceManager.getDefaultSharedPreferences(context)
            val trackingStartTime = getStartTimeOfUnusedAppTracking(sharedPrefs)

            val unusedApps = findUnusedApps(context, users, trackingStartTime, unusedThresholdMs)

            val isAutomotive =
                context.packageManager.hasSystemFeature(PackageManager.FEATURE_AUTOMOTIVE)
            val isSystemExemptEnabled = isSystemExemptFromHibernationEnabled()

            val telecomManager = context.getSystemService(TelecomManager::class.java)
            val phoneAccountPkgs =
                telecomManager
                    ?.selfManagedPhoneAccounts
                    ?.map { it.componentName.packageName }
                    ?.toSet() ?: emptySet()

            // Filter unused apps for system or user exemptions.
            val filteredUnusedApps = mutableMapOf<UserHandle, List<LightPackageInfo>>()
            for ((user, userApps) in unusedApps) {
                val exemptRoleHolders = getExemptRoleHolders(context, user)
                val filteredUserApps =
                    filterUnusedUserApps(
                        context,
                        user,
                        userApps,
                        exemptRoleHolders,
                        phoneAccountPkgs,
                        isAutomotive,
                        isSystemExemptEnabled,
                    )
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

    private fun isDeviceManagedAndNotFinanced(context: Context): Boolean {
        val dpm = context.getSystemService(DevicePolicyManager::class.java)
        if (dpm != null && dpm.isDeviceManaged) {
            val isFinancedDevice =
                Settings.Global.getInt(context.contentResolver, "device_owner_type", 0) == 1
            return !isFinancedDevice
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

    private suspend fun filterUnusedUserApps(
        context: Context,
        user: UserHandle,
        unusedUserApps: List<PackageInfoModel>,
        exemptRoleHolders: Set<String>,
        phoneAccountPkgs: Set<String>,
        isAutomotive: Boolean,
        isSystemExemptEnabled: Boolean,
    ): List<LightPackageInfo> {
        val filteredUserApps = mutableListOf<LightPackageInfo>()
        val userContext = Utils.getUserContext(context, user)
        val launcherPkgs = packageRepository.getLauncherPackages(user)
        val activeServicesPkgs = getActiveServicesPkgs(userContext)

        val appOpsManager = userContext.getSystemService(AppOpsManager::class.java)
        val activityManager = context.getSystemService(ActivityManager::class.java)
        val telephonyManager = userContext.getSystemService(TelephonyManager::class.java)

        for (pkg in unusedUserApps) {
            val packageName = pkg.packageName
            if (
                hasCallRelatedPermissions(userContext, pkg.uid) &&
                    phoneAccountPkgs.contains(packageName)
            ) {
                if (Log.isLoggable(LOG_TAG, Log.DEBUG)) {
                    DumpableLog.d(LOG_TAG, "Exempted $packageName - caller app")
                }
                continue
            }

            if (
                isPackageHibernationExemptBySystem(
                    userContext,
                    pkg,
                    launcherPkgs,
                    activeServicesPkgs,
                    exemptRoleHolders,
                    isSystemExemptEnabled,
                    appOpsManager,
                    telephonyManager,
                )
            ) {
                continue
            }

            if (isPackageHibernationExemptByUser(appOpsManager, pkg, isAutomotive)) {
                continue
            }

            val importance = activityManager.getPackageImportance(packageName)
            if (importance <= IMPORTANCE_CANT_SAVE_STATE) {
                DumpableLog.i(
                    LOG_TAG,
                    "Skipping hibernation - $packageName running with importance $importance",
                )
                continue
            }

            try {
                val fullPkgInfo =
                    userContext.packageManager.getPackageInfo(
                        packageName,
                        PackageManager.GET_PERMISSIONS,
                    )
                filteredUserApps.add(LightPackageInfo(fullPkgInfo))
            } catch (_: PackageManager.NameNotFoundException) {
                DumpableLog.w(LOG_TAG, "Unused $packageName package not found.")
            }
        }
        return filteredUserApps
    }

    private fun getExemptRoleHolders(context: Context, user: UserHandle): Set<String> {
        val userContext = Utils.getUserContext(context, user)
        val exemptRoleHolders = mutableSetOf<String>()
        val roleManager =
            userContext.getSystemService(RoleManager::class.java) ?: return exemptRoleHolders

        exemptRoleHolders.addAll(roleManager.getRoleHolders(RoleManager.ROLE_EMERGENCY))
        if (SdkLevel.isAtLeastS()) {
            exemptRoleHolders.addAll(roleManager.getRoleHolders(RoleManager.ROLE_SYSTEM_WELLBEING))
        }
        if (SdkLevel.isAtLeastT()) {
            exemptRoleHolders.addAll(
                roleManager.getRoleHolders(RoleManager.ROLE_DEVICE_POLICY_MANAGEMENT)
            )
        }
        return exemptRoleHolders
    }

    private fun UsageStats.lastTimePackageUsed(): Long {
        var lastTimePkgUsed = this.lastTimeVisible
        if (SdkLevel.isAtLeastS()) {
            lastTimePkgUsed = maxOf(lastTimePkgUsed, this.lastTimeAnyComponentUsed)
        }
        return lastTimePkgUsed
    }

    private fun hasCallRelatedPermissions(userContext: Context, uid: Int): Boolean {
        return userContext.checkPermission(Manifest.permission.MANAGE_OWN_CALLS, -1, uid) ==
            PERMISSION_GRANTED &&
            userContext.checkPermission(Manifest.permission.RECORD_AUDIO, -1, uid) ==
                PERMISSION_GRANTED &&
            userContext.checkPermission(Manifest.permission.WRITE_CALL_LOG, -1, uid) ==
                PERMISSION_GRANTED
    }

    private fun isPackageCrossProfile(context: Context, uid: Int): Boolean {
        return context.checkPermission(Manifest.permission.INTERACT_ACROSS_PROFILES, -1, uid) ==
            PERMISSION_GRANTED ||
            context.checkPermission(Manifest.permission.INTERACT_ACROSS_USERS, -1, uid) ==
                PERMISSION_GRANTED ||
            context.checkPermission(Manifest.permission.INTERACT_ACROSS_USERS_FULL, -1, uid) ==
                PERMISSION_GRANTED
    }

    private fun getActiveServicesPkgs(userContext: Context): Set<String> {
        val activePkgs = mutableSetOf<String>()

        // 1. Accessibility Services
        val enabledAccessibilityPkgs =
            EnabledServicesUtils.getEnabledAccessibilityServices(userContext)
        activePkgs.addAll(
            queryAndFilterServices(
                userContext,
                AccessibilityService.SERVICE_INTERFACE,
                Manifest.permission.BIND_ACCESSIBILITY_SERVICE,
                enabledAccessibilityPkgs,
            )
        )

        // 2. Input Methods
        val enabledImePkgs = EnabledServicesUtils.getEnabledInputMethods(userContext)
        activePkgs.addAll(
            queryAndFilterServices(
                userContext,
                InputMethod.SERVICE_INTERFACE,
                Manifest.permission.BIND_INPUT_METHOD,
                enabledImePkgs,
            )
        )

        // 3. Notification Listeners
        val enabledNotificationPkgs =
            EnabledServicesUtils.getEnabledNotificationListeners(userContext)
        activePkgs.addAll(
            queryAndFilterServices(
                userContext,
                NotificationListenerService.SERVICE_INTERFACE,
                Manifest.permission.BIND_NOTIFICATION_LISTENER_SERVICE,
                enabledNotificationPkgs,
            )
        )

        // 4. Wallpaper
        val enabledWallpaperPkg = EnabledServicesUtils.getSelectedWallpaperService(userContext)
        if (enabledWallpaperPkg != null) {
            activePkgs.addAll(
                queryAndFilterServices(
                    userContext,
                    WallpaperService.SERVICE_INTERFACE,
                    Manifest.permission.BIND_WALLPAPER,
                    setOf(enabledWallpaperPkg),
                )
            )
        }

        // 5. Voice Interaction
        val enabledVoicePkg = EnabledServicesUtils.getSelectedVoiceInteractionService(userContext)
        if (enabledVoicePkg != null) {
            activePkgs.addAll(
                queryAndFilterServices(
                    userContext,
                    VoiceInteractionService.SERVICE_INTERFACE,
                    Manifest.permission.BIND_VOICE_INTERACTION,
                    setOf(enabledVoicePkg),
                )
            )
        }

        // 6. Autofill
        val enabledAutofillPkg = EnabledServicesUtils.getSelectedAutofillService(userContext)
        if (enabledAutofillPkg != null) {
            activePkgs.addAll(
                queryAndFilterServices(
                    userContext,
                    AutofillService.SERVICE_INTERFACE,
                    Manifest.permission.BIND_AUTOFILL_SERVICE,
                    setOf(enabledAutofillPkg),
                )
            )
        }

        // 7. Dream Services
        // Note: The legacy LiveData incorrectly queried "enabled_notification_listeners" for
        // Dreams.
        // We use the correct "screensaver_components" setting here.
        val enabledDreamPkgs = EnabledServicesUtils.getEnabledDreamServices(userContext)
        activePkgs.addAll(
            queryAndFilterServices(
                userContext,
                DreamService.SERVICE_INTERFACE,
                Manifest.permission.BIND_DREAM_SERVICE,
                enabledDreamPkgs,
            )
        )

        // 8. Device Admins (Broadcast Receivers)
        val enabledAdminPkgs = EnabledServicesUtils.getEnabledDeviceAdmins(userContext)
        userContext.packageManager
            .queryBroadcastReceivers(
                Intent(DeviceAdminReceiver.ACTION_DEVICE_ADMIN_ENABLED),
                PackageManager.GET_RECEIVERS or
                    PackageManager.MATCH_DIRECT_BOOT_AWARE or
                    PackageManager.MATCH_DIRECT_BOOT_UNAWARE,
            )
            .forEach { resolveInfo ->
                if (
                    resolveInfo.activityInfo?.permission == Manifest.permission.BIND_DEVICE_ADMIN &&
                        resolveInfo.activityInfo.packageName in enabledAdminPkgs
                ) {
                    activePkgs.add(resolveInfo.activityInfo.packageName)
                }
            }

        // 9. Print Services
        val disabledPrintPkgs = EnabledServicesUtils.getDisabledPrintServices(userContext)
        userContext.packageManager
            .queryIntentServices(
                Intent(PrintService.SERVICE_INTERFACE),
                PackageManager.GET_SERVICES or
                    PackageManager.MATCH_DIRECT_BOOT_AWARE or
                    PackageManager.MATCH_DIRECT_BOOT_UNAWARE,
            )
            .forEach { resolveInfo ->
                if (
                    resolveInfo.serviceInfo?.permission == Manifest.permission.BIND_PRINT_SERVICE &&
                        resolveInfo.serviceInfo.packageName !in disabledPrintPkgs
                ) {
                    activePkgs.add(resolveInfo.serviceInfo.packageName)
                }
            }

        return activePkgs
    }

    private fun queryAndFilterServices(
        context: Context,
        action: String,
        permission: String,
        enabledPkgs: Set<String>,
    ): Set<String> {
        if (enabledPkgs.isEmpty()) {
            return emptySet()
        }
        return context.packageManager
            .queryIntentServices(
                Intent(action),
                PackageManager.GET_SERVICES or
                    PackageManager.MATCH_DIRECT_BOOT_AWARE or
                    PackageManager.MATCH_DIRECT_BOOT_UNAWARE,
            )
            .mapNotNull { resolveInfo ->
                if (
                    resolveInfo.serviceInfo?.permission == permission &&
                        resolveInfo.serviceInfo.packageName in enabledPkgs
                ) {
                    resolveInfo.serviceInfo.packageName
                } else {
                    null
                }
            }
            .toSet()
    }

    private fun isPackageHibernationExemptBySystem(
        userContext: Context,
        pkg: PackageInfoModel,
        launcherPkgs: Set<String>,
        activeServicesPkgs: Set<String>,
        exemptRoleHolders: Set<String>,
        isSystemExemptEnabled: Boolean,
        appOpsManager: AppOpsManager?,
        telephonyManager: TelephonyManager?,
    ): Boolean {
        val packageName = pkg.packageName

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
            telephonyManager?.checkCarrierPrivilegesForPackageAnyPhone(packageName) ==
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
            ) == PERMISSION_GRANTED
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
                    PERMISSION_GRANTED ||
                    userContext.checkPermission(
                        Manifest.permission.INSTALL_PACKAGE_UPDATES,
                        -1,
                        pkg.uid,
                    ) == PERMISSION_GRANTED
            val opMode =
                appOpsManager?.unsafeCheckOpRawNoThrow(
                    AppOpsManager.OPSTR_REQUEST_INSTALL_PACKAGES,
                    pkg.uid,
                    pkg.packageName,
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
            if (
                appOpsManager?.unsafeCheckOpRawNoThrow(
                    AppOpsManager.OPSTR_SYSTEM_EXEMPT_FROM_HIBERNATION,
                    pkg.uid,
                    packageName,
                ) == AppOpsManager.MODE_ALLOWED
            ) {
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

    /** Whether User has disabled auto revocation for the package on App info page. */
    @Suppress("DEPRECATION")
    private fun isPackageHibernationExemptByUser(
        appOpsManager: AppOpsManager?,
        pkg: PackageInfoModel,
        isAutomotive: Boolean,
    ): Boolean {
        val mode =
            appOpsManager?.unsafeCheckOpRawNoThrow(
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
}
