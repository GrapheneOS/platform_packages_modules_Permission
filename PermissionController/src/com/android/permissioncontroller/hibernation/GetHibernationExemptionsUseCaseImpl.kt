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

import android.Manifest
import android.annotation.SuppressLint
import android.app.AppOpsManager
import android.app.Application
import android.app.role.RoleManager
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import android.os.UserHandle
import android.permission.PermissionControllerManager
import android.telephony.TelephonyManager
import android.util.Log
import com.android.modules.utils.build.SdkLevel
import com.android.permissioncontroller.DumpableLog
import com.android.permissioncontroller.appops.data.repository.v31.AppOpRepository
import com.android.permissioncontroller.device.data.repository.v31.DevicePolicyRepository
import com.android.permissioncontroller.permission.data.repository.v31.EnabledSystemServicesRepository
import com.android.permissioncontroller.permission.data.repository.v31.PermissionRepository
import com.android.permissioncontroller.permission.data.repository.v31.TelephonyRepository
import com.android.permissioncontroller.pm.data.model.v31.PackageInfoModel
import com.android.permissioncontroller.pm.data.repository.v31.PackageRepository
import com.android.permissioncontroller.role.data.repository.v31.RoleRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Implementation of [GetHibernationExemptionsUseCase] that evaluates various system and
 * user-defined exemption rules.
 */
@SuppressLint("NewApi")
class GetHibernationExemptionsUseCaseImpl(
    private val packageRepository: PackageRepository,
    private val roleRepository: RoleRepository,
    private val devicePolicyRepository: DevicePolicyRepository,
    private val enabledSystemServicesRepository: EnabledSystemServicesRepository,
    private val telephonyRepository: TelephonyRepository,
    private val appOpRepository: AppOpRepository,
    private val permissionRepository: PermissionRepository,
    private val defaultDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val hibernationTargetsPreSAppsProvider: () -> Boolean = ::hibernationTargetsPreSApps,
) : GetHibernationExemptionsUseCase {

    private data class ExemptionData(
        val launcherPackages: Set<String>,
        val activeServicesPkgs: Set<String>,
        val phoneAccountPkgs: Set<String>,
        val exemptRoleHolders: Set<String>,
    )

    private suspend fun gatherExemptionData(user: UserHandle): ExemptionData {
        val launcherPackages = packageRepository.getLauncherPackages(user)

        val activeDeviceAdmins = devicePolicyRepository.getActiveDeviceAdmins(user)
        val activeAdminPkgs = activeDeviceAdmins.map { it.packageName }.toSet()
        val enabledDeviceAdminPkgs =
            enabledSystemServicesRepository.getEnabledDeviceAdmins(user, activeAdminPkgs)

        val activeServicesPkgs =
            enabledSystemServicesRepository.getActiveServicesPackages(user) + enabledDeviceAdminPkgs

        val phoneAccountPkgs = telephonyRepository.getSelfManagedPhoneAccounts()

        val exemptRoleHolders =
            HIBERNATION_EXEMPT_ROLES.flatMap { role -> roleRepository.getRoleHolders(role, user) }
                .toSet()

        return ExemptionData(
            launcherPackages,
            activeServicesPkgs,
            phoneAccountPkgs,
            exemptRoleHolders,
        )
    }

    override suspend fun getExemptedPackages(
        user: UserHandle,
        unusedApps: List<PackageInfoModel>,
        isAutomotive: Boolean,
        isSystemExemptEnabled: Boolean,
    ): Set<String> =
        withContext(defaultDispatcher) {
            val exemptedPackages = mutableSetOf<String>()
            if (unusedApps.isEmpty()) {
                return@withContext exemptedPackages
            }

            val exemptionData = gatherExemptionData(user)

            for (pkg in unusedApps) {
                if (
                    isPackageHibernationExemptBySystem(
                        user,
                        pkg,
                        exemptionData,
                        isSystemExemptEnabled,
                    ) || isPackageHibernationExemptByUser(pkg, isAutomotive)
                ) {
                    exemptedPackages.add(pkg.packageName)
                }
            }
            exemptedPackages
        }

    override suspend fun getExemptionReason(packageName: String, user: UserHandle): Int =
        withContext(defaultDispatcher) {
            val pkg =
                packageRepository.getPackageInfo(packageName, user)
                    ?: return@withContext PermissionControllerManager
                        .HIBERNATION_ELIGIBILITY_UNKNOWN

            val exemptionData = gatherExemptionData(user)
            val isSystemExemptEnabled = isSystemExemptFromHibernationEnabled()
            val isAutomotive = packageRepository.hasSystemFeature(PackageManager.FEATURE_AUTOMOTIVE)

            val exemptBySystem =
                isPackageHibernationExemptBySystem(user, pkg, exemptionData, isSystemExemptEnabled)
            val exemptByUser = isPackageHibernationExemptByUser(pkg, isAutomotive)

            return@withContext when {
                exemptBySystem ->
                    PermissionControllerManager.HIBERNATION_ELIGIBILITY_EXEMPT_BY_SYSTEM
                exemptByUser -> PermissionControllerManager.HIBERNATION_ELIGIBILITY_EXEMPT_BY_USER
                else -> PermissionControllerManager.HIBERNATION_ELIGIBILITY_ELIGIBLE
            }
        }

    @SuppressLint("MissingPermission")
    private suspend fun isPackageHibernationExemptBySystem(
        user: UserHandle,
        pkg: PackageInfoModel,
        exemptionData: ExemptionData,
        isSystemExemptEnabled: Boolean,
    ): Boolean {
        val packageName = pkg.packageName
        val uid = pkg.uid

        if (isHibernationExemptSystemPackage(packageName, pkg.applicationFlags)) {
            return true
        }

        // 1. Call-related permissions exemption
        if (
            hasCallRelatedPermissions(uid) && exemptionData.phoneAccountPkgs.contains(packageName)
        ) {
            if (Log.isLoggable(LOG_TAG, Log.DEBUG)) {
                DumpableLog.d(LOG_TAG, "Exempted $packageName - caller app")
            }
            return true
        }

        // 2. Launcher icon exemption
        if (!exemptionData.launcherPackages.contains(packageName)) {
            if (Log.isLoggable(LOG_TAG, Log.DEBUG)) {
                DumpableLog.d(LOG_TAG, "Exempted $packageName - Package is not on launcher")
            }
            return true
        }

        // 3. Active services (includes enabled device admins)
        if (exemptionData.activeServicesPkgs.contains(packageName)) {
            if (Log.isLoggable(LOG_TAG, Log.DEBUG)) {
                DumpableLog.d(LOG_TAG, "Exempted $packageName - Has exempt components")
            }
            return true
        }

        // 4. System UID exemption
        if (UserHandle.getAppId(uid) == Process.SYSTEM_UID) {
            if (Log.isLoggable(LOG_TAG, Log.DEBUG)) {
                DumpableLog.d(LOG_TAG, "Exempted $packageName - Package shares system uid")
            }
            return true
        }

        // 5. Carrier privileges exemption
        if (
            telephonyRepository.checkCarrierPrivileges(packageName, user) ==
                TelephonyManager.CARRIER_PRIVILEGE_STATUS_HAS_ACCESS
        ) {
            if (Log.isLoggable(LOG_TAG, Log.DEBUG)) {
                DumpableLog.d(LOG_TAG, "Exempted $packageName - carrier privileged")
            }
            return true
        }

        // 6. READ_PRIVILEGED_PHONE_STATE exemption
        if (
            permissionRepository.checkPermission(
                Manifest.permission.READ_PRIVILEGED_PHONE_STATE,
                uid,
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

        // 7. Exempt Roles
        if (exemptionData.exemptRoleHolders.contains(packageName)) {
            if (Log.isLoggable(LOG_TAG, Log.DEBUG)) {
                DumpableLog.d(LOG_TAG, "Exempted $packageName - emergency app")
            }
            return true
        }

        // 8. Installer exemption
        if (SdkLevel.isAtLeastS()) {
            val hasInstallOrUpdate =
                permissionRepository.checkPermission(Manifest.permission.INSTALL_PACKAGES, uid) ==
                    PackageManager.PERMISSION_GRANTED ||
                    permissionRepository.checkPermission(
                        Manifest.permission.INSTALL_PACKAGE_UPDATES,
                        uid,
                    ) == PackageManager.PERMISSION_GRANTED
            val hasInstallPackagesAsRegisteredAppStore =
                SdkLevel.isAtLeastC() &&
                    android.permission.flags.Flags.registeredAppStore() &&
                    permissionRepository.checkPermission(
                        Manifest.permission.INSTALL_PACKAGES_AS_REGISTERED_APP_STORE,
                        uid,
                    ) == PackageManager.PERMISSION_GRANTED
            val opMode =
                appOpRepository.checkOpRawNoThrow(
                    AppOpsManager.OPSTR_REQUEST_INSTALL_PACKAGES,
                    uid,
                    packageName,
                )

            // An app is exempt as an installer if it has system install permissions AND
            // if the user has explicitly granted it the REQUEST_INSTALL_PACKAGES AppOp, OR if it
            // has the INSTALL_PACKAGES_AS_REGISTERED_APP_STORE permission.
            // We do not need to check UPDATE_PACKAGES_WITHOUT_USER_ACTION because it is a normal
            // permission and always granted if requested; the AppOp is the actual secure gate.
            // This avoids expensive installer of record checks.
            if (
                hasInstallPackagesAsRegisteredAppStore ||
                    (hasInstallOrUpdate && opMode == AppOpsManager.MODE_ALLOWED)
            ) {
                if (Log.isLoggable(LOG_TAG, Log.DEBUG)) {
                    DumpableLog.d(LOG_TAG, "Exempted $packageName - installer app")
                }
                return true
            }
        }

        // 9. System exempt app op (if enabled)
        if (
            isSystemExemptEnabled &&
                appOpRepository.checkOpRawNoThrow(
                    AppOpsManager.OPSTR_SYSTEM_EXEMPT_FROM_HIBERNATION,
                    uid,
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

        return false
    }

    /** Whether User has disabled hibernation/auto-revoke for the package on App info page. */
    private suspend fun isPackageHibernationExemptByUser(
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
            if (hibernationTargetsPreSAppsProvider()) {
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

    @SuppressLint("MissingPermission")
    private suspend fun hasCallRelatedPermissions(uid: Int): Boolean {
        return permissionRepository.checkPermission(Manifest.permission.MANAGE_OWN_CALLS, uid) ==
            PackageManager.PERMISSION_GRANTED &&
            permissionRepository.checkPermission(Manifest.permission.RECORD_AUDIO, uid) ==
                PackageManager.PERMISSION_GRANTED &&
            permissionRepository.checkPermission(Manifest.permission.WRITE_CALL_LOG, uid) ==
                PackageManager.PERMISSION_GRANTED
    }

    @SuppressLint("NewApi")
    companion object {
        private const val LOG_TAG = "GetHibernationExemptions"

        private val HIBERNATION_EXEMPT_ROLES = buildList {
            add(RoleManager.ROLE_EMERGENCY)
            if (SdkLevel.isAtLeastS()) {
                add(RoleManager.ROLE_SYSTEM_WELLBEING)
            }
            if (SdkLevel.isAtLeastT()) {
                add(RoleManager.ROLE_DEVICE_POLICY_MANAGEMENT)
            }
        }

        fun create(app: Application): GetHibernationExemptionsUseCaseImpl {
            val permissionRepository = PermissionRepository.getInstance(app)
            return GetHibernationExemptionsUseCaseImpl(
                packageRepository = PackageRepository.getInstance(app),
                roleRepository = RoleRepository.getInstance(app),
                devicePolicyRepository = DevicePolicyRepository.getInstance(app),
                enabledSystemServicesRepository = EnabledSystemServicesRepository.getInstance(app),
                telephonyRepository = TelephonyRepository.getInstance(app),
                appOpRepository = AppOpRepository.getInstance(app, permissionRepository),
                permissionRepository = permissionRepository,
            )
        }
    }
}
