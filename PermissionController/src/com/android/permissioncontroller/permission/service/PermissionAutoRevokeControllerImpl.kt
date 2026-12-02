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

package com.android.permissioncontroller.permission.service

import android.Manifest
import android.annotation.SuppressLint
import android.app.Application
import android.content.Context
import android.content.pm.PackageManager.FLAG_PERMISSION_AUTO_REVOKED
import android.content.pm.PackageManager.FLAG_PERMISSION_TRUSTED_UI_CONSENTED
import android.content.pm.PackageManager.FLAG_PERMISSION_TRUSTED_UI_SHOWN
import android.content.pm.PackageManager.FLAG_PERMISSION_USER_SET
import android.os.UserHandle
import android.permission.PermissionManager
import android.permission.flags.Flags
import com.android.permissioncontroller.DumpableLog
import com.android.permissioncontroller.PermissionControllerStatsLog
import com.android.permissioncontroller.PermissionControllerStatsLog.PERMISSION_GRANT_REQUEST_RESULT_REPORTED
import com.android.permissioncontroller.PermissionControllerStatsLog.PERMISSION_GRANT_REQUEST_RESULT_REPORTED__RESULT__AUTO_UNUSED_APP_PERMISSION_REVOKED
import com.android.permissioncontroller.ecm.EnhancedConfirmationStatsLogUtils
import com.android.permissioncontroller.hibernation.getUnusedThresholdMs
import com.android.permissioncontroller.permission.model.livedatatypes.LightAppPermGroup
import com.android.permissioncontroller.permission.model.livedatatypes.LightPackageInfo
import com.android.permissioncontroller.permission.utils.KotlinUtils
import com.android.permissioncontroller.permission.utils.LightAppPermGroupUtils
import com.android.permissioncontroller.permission.utils.PermissionMapping
import com.android.permissioncontroller.permission.utils.application
import com.android.permissioncontroller.permission.utils.updatePermissionFlags
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Modern, synchronous implementation of the permission revocation logic. This class replaces the
 * LiveData-based AutoRevokePermissions implementation with synchronous logic to prevent Binder
 * transaction fragmentation and improve testability.
 */
class PermissionAutoRevokeControllerImpl : PermissionAutoRevokeController {
    private val LOG_TAG = "PermissionAutoRevokeController"
    private val SERVER_LOG_ID =
        PERMISSION_GRANT_REQUEST_RESULT_REPORTED__RESULT__AUTO_UNUSED_APP_PERMISSION_REVOKED

    override suspend fun revokeAppPermissions(
        unusedApps: Map<UserHandle, List<LightPackageInfo>>,
        context: Context,
        sessionId: Long,
    ): Set<Pair<String, UserHandle>> =
        withContext(Dispatchers.Default) {
            val revokedApps = mutableSetOf<Pair<String, UserHandle>>()
            if (unusedApps.isEmpty()) {
                return@withContext revokedApps
            }

            val app = context.application
            val unusedThresholdMs = getUnusedThresholdMs()
            val now = System.currentTimeMillis()
            val permissionManager = context.getSystemService(PermissionManager::class.java)!!
            val splitPermissions = SplitPermissionIndex(permissionManager.splitPermissions)

            val pkgPermChanges =
                PermissionChangeStorageImpl.getInstance().loadEvents().associateBy {
                    it.packageName
                }

            for ((user, userApps) in unusedApps) {
                for (pkg in userApps) {
                    val packageName = pkg.packageName
                    val pkgPermChange = pkgPermChanges[packageName]

                    // Skip apps which aren't used but their permissions has been changed.
                    if (
                        pkgPermChange != null && now - pkgPermChange.eventTime < unusedThresholdMs
                    ) {
                        continue
                    }

                    if (
                        revokePermissionsForPackage(
                            app,
                            context,
                            pkg,
                            user,
                            sessionId,
                            splitPermissions,
                        )
                    ) {
                        revokedApps.add(packageName to user)
                    }
                }
            }

            revokedApps
        }

    private fun revokePermissionsForPackage(
        app: Application,
        context: Context,
        pkg: LightPackageInfo,
        user: UserHandle,
        sessionId: Long,
        splitPermissions: SplitPermissionIndex,
    ): Boolean {
        val packageName = pkg.packageName
        val appTargetSdk = pkg.targetSdkVersion
        val permissionMap = LightAppPermGroupUtils.getPackagePermissionsMap(app, pkg)

        val pkgPermGroups = permissionMap.toMutableMap()
        val requestedInstallPermissions =
            pkgPermGroups.remove(LightAppPermGroupUtils.NON_RUNTIME_NORMAL_PERMS) ?: emptyList()

        if (pkgPermGroups.isEmpty()) {
            return false
        }

        revokeLocationButtonConsent(context, packageName, user, pkgPermGroups)

        if (pkg.grantedPermissions.isEmpty()) {
            return false
        }

        val revocableGroups = mutableSetOf<String>()
        val lightGroups = mutableMapOf<String, LightAppPermGroup>()

        for (groupName in pkgPermGroups.keys) {
            if (
                groupName !in PermissionMapping.getPlatformPermissionGroups() ||
                    PermissionMapping.isSpecialRuntimePermissionGroup(groupName)
            ) {
                continue
            }

            val permGroup = LightAppPermGroupUtils.getPermGroup(app, groupName)
            if (permGroup == null) {
                DumpableLog.w(LOG_TAG, "Failed to get perm group $groupName")
                continue
            }
            val permStates = LightAppPermGroupUtils.getPermStates(context, pkg, permGroup, user)
            val group =
                LightAppPermGroupUtils.createLightAppPermGroup(
                    app,
                    pkg,
                    permGroup,
                    permStates,
                    user,
                )

            lightGroups[groupName] = group

            if (isGroupRevocable(group)) {
                revocableGroups.add(groupName)
            }
        }

        filterSplitPermissions(
            revocableGroups,
            pkgPermGroups.keys,
            requestedInstallPermissions,
            appTargetSdk,
            splitPermissions,
        )

        var anyPermsRevoked = false
        for (groupName in revocableGroups) {
            val group = lightGroups[groupName] ?: continue
            val revocablePermissions = group.permissions.keys.toList()

            if (revocablePermissions.isEmpty()) {
                continue
            }

            logRevocations(context, packageName, pkg.uid, revocablePermissions, sessionId)

            anyPermsRevoked = true

            KotlinUtils.revokeBackgroundRuntimePermissions(
                app,
                group,
                userFixed = false,
                oneTime = false,
                filterPermissions = revocablePermissions,
            )
            KotlinUtils.revokeForegroundRuntimePermissions(
                app,
                group,
                userFixed = false,
                oneTime = false,
                filterPermissions = revocablePermissions,
            )

            KotlinUtils.setGroupFlags(
                app,
                group,
                FLAG_PERMISSION_AUTO_REVOKED to true,
                FLAG_PERMISSION_USER_SET to false,
                filterPermissions = revocablePermissions,
            )
        }

        return anyPermsRevoked
    }

    private fun isGroupRevocable(group: LightAppPermGroup): Boolean {
        val fixed = group.isBackgroundFixed || group.isForegroundFixed
        val granted =
            group.permissions.any { (_, perm) ->
                perm.isGranted && perm.name !in AUTO_REVOKE_EXEMPT_PERMISSIONS
            }
        return !fixed &&
            granted &&
            !group.isGrantedByDefault &&
            !group.isGrantedByRole &&
            !group.isRevokeWhenRequested &&
            group.isUserSensitive
    }

    @SuppressLint("MissingPermission")
    private fun revokeLocationButtonConsent(
        context: Context,
        packageName: String,
        user: UserHandle,
        pkgPermGroups: Map<String, List<String>>,
    ) {
        if (!Flags.locationButtonEnabled()) {
            return
        }

        val locationPermissions = pkgPermGroups[Manifest.permission_group.LOCATION] ?: return
        if (Manifest.permission.ACCESS_FINE_LOCATION !in locationPermissions) {
            return
        }

        val flags =
            context.packageManager.getPermissionFlags(
                Manifest.permission.ACCESS_FINE_LOCATION,
                packageName,
                user,
            )
        if (
            (flags and
                (FLAG_PERMISSION_TRUSTED_UI_SHOWN or FLAG_PERMISSION_TRUSTED_UI_CONSENTED)) != 0
        ) {
            context.packageManager.updatePermissionFlags(
                Manifest.permission.ACCESS_FINE_LOCATION,
                packageName,
                user,
                FLAG_PERMISSION_TRUSTED_UI_SHOWN to false,
                FLAG_PERMISSION_TRUSTED_UI_CONSENTED to false,
            )
        }
    }

    private fun filterSplitPermissions(
        revocableGroups: MutableSet<String>,
        pkgPermGroupNames: Set<String>,
        requestedInstallPermissions: List<String>,
        appTargetSdk: Int,
        splitPermissions: SplitPermissionIndex,
    ) {
        for (permissionName in requestedInstallPermissions) {
            val permissionGroups =
                splitPermissions.getPermissionGroupsFromSplitPermission(
                    permissionName,
                    appTargetSdk,
                )
            for (permissionGroup in permissionGroups) {
                revocableGroups.remove(permissionGroup)
            }
        }

        for (groupName in pkgPermGroupNames) {
            if (!revocableGroups.contains(groupName)) {
                val sourcePermissionGroups =
                    splitPermissions.getSplitPermissionGroups(groupName, appTargetSdk)
                for (sourcePermissionGroup in sourcePermissionGroups) {
                    revocableGroups.remove(sourcePermissionGroup)
                }
                val newPermissionGroups =
                    splitPermissions.getPermissionGroupsFromSplitPermissionGroup(
                        groupName,
                        appTargetSdk,
                    )
                for (permissionGroup in newPermissionGroups) {
                    revocableGroups.remove(permissionGroup)
                }
            }
        }
    }

    private fun logRevocations(
        context: Context,
        packageName: String,
        uid: Int,
        revocablePermissions: List<String>,
        sessionId: Long,
    ) {
        for (permName in revocablePermissions) {
            val isPackageRestrictedByEnhancedConfirmation =
                EnhancedConfirmationStatsLogUtils.isPackageEcmRestricted(context, packageName, uid)
            PermissionControllerStatsLog.write(
                PERMISSION_GRANT_REQUEST_RESULT_REPORTED,
                sessionId,
                uid,
                packageName,
                permName,
                false,
                SERVER_LOG_ID,
                false,
                isPackageRestrictedByEnhancedConfirmation,
            )
        }
    }

    companion object {
        val AUTO_REVOKE_EXEMPT_PERMISSIONS =
            listOf(Manifest.permission.ACTIVITY_RECOGNITION, Manifest.permission.POST_NOTIFICATIONS)
    }
}
