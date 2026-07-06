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
import android.app.role.RoleManager
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import android.os.UserHandle
import android.telephony.TelephonyManager
import android.util.Log
import androidx.annotation.RequiresApi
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
@RequiresApi(Build.VERSION_CODES.S)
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

    override suspend fun invoke(
        user: UserHandle,
        unusedApps: List<PackageInfoModel>,
        isAutomotive: Boolean,
        isSystemExemptEnabled: Boolean,
    ): Set<String> =
        withContext(defaultDispatcher) {
            val launcherPackages = packageRepository.getLauncherPackages(user)

            val activeDeviceAdmins = devicePolicyRepository.getActiveDeviceAdmins(user)
            val activeAdminPkgs = activeDeviceAdmins.map { it.packageName }.toSet()
            val enabledDeviceAdminPkgs =
                enabledSystemServicesRepository.getEnabledDeviceAdmins(user, activeAdminPkgs)

            val activeServicesPkgs =
                enabledSystemServicesRepository.getActiveServicesPackages(user) +
                    enabledDeviceAdminPkgs

            val phoneAccountPkgs = telephonyRepository.getSelfManagedPhoneAccounts()

            val exemptRoleHolders =
                HIBERNATION_EXEMPT_ROLES.flatMap { role ->
                        roleRepository.getRoleHolders(role, user)
                    }
                    .toSet()

            val exemptedPackages = mutableSetOf<String>()

            for (pkg in unusedApps) {
                if (
                    isPackageHibernationExemptBySystem(
                        user,
                        pkg,
                        launcherPackages,
                        activeServicesPkgs,
                        exemptRoleHolders,
                        phoneAccountPkgs,
                        isSystemExemptEnabled,
                    ) || isPackageHibernationExemptByUser(pkg, isAutomotive)
                ) {
                    exemptedPackages.add(pkg.packageName)
                }
            }
            exemptedPackages
        }

    @SuppressLint("MissingPermission")
    private suspend fun isPackageHibernationExemptBySystem(
        user: UserHandle,
        pkg: PackageInfoModel,
        launcherPackages: Set<String>,
        activeServicesPkgs: Set<String>,
        exemptRoleHolders: Set<String>,
        phoneAccountPkgs: Set<String>,
        isSystemExemptEnabled: Boolean,
    ): Boolean {
        val packageName = pkg.packageName
        val uid = pkg.uid

        // 1. Call-related permissions exemption
        if (hasCallRelatedPermissions(uid) && phoneAccountPkgs.contains(packageName)) {
            if (Log.isLoggable(LOG_TAG, Log.DEBUG)) {
                DumpableLog.d(LOG_TAG, "Exempted $packageName - caller app")
            }
            return true
        }

        // 2. Launcher icon exemption
        if (!launcherPackages.contains(packageName)) {
            if (Log.isLoggable(LOG_TAG, Log.DEBUG)) {
                DumpableLog.d(LOG_TAG, "Exempted $packageName - Package is not on launcher")
            }
            return true
        }

        // 3. Active services (includes enabled device admins)
        if (activeServicesPkgs.contains(packageName)) {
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
        if (exemptRoleHolders.contains(packageName)) {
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
            val opMode =
                appOpRepository.checkOpRawNoThrow(
                    AppOpsManager.OPSTR_REQUEST_INSTALL_PACKAGES,
                    uid,
                    packageName,
                )
            if (hasInstallOrUpdate && opMode == AppOpsManager.MODE_ALLOWED) {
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
    }
}
