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

package com.android.permissioncontroller.permission.utils

import android.Manifest
import android.annotation.SuppressLint
import android.app.AppOpsManager
import android.app.Application
import android.app.role.RoleManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.PermissionGroupInfo
import android.content.pm.PermissionInfo
import android.os.Build
import android.os.UserHandle
import android.permission.PermissionManager
import android.permission.flags.Flags
import android.util.Log
import com.android.permissioncontroller.DeviceUtils
import com.android.permissioncontroller.PermissionControllerApplication
import com.android.permissioncontroller.permission.data.ForegroundPermNames
import com.android.permissioncontroller.permission.model.livedatatypes.LightAppPermGroup
import com.android.permissioncontroller.permission.model.livedatatypes.LightPackageInfo
import com.android.permissioncontroller.permission.model.livedatatypes.LightPermGroupInfo
import com.android.permissioncontroller.permission.model.livedatatypes.LightPermInfo
import com.android.permissioncontroller.permission.model.livedatatypes.LightPermission
import com.android.permissioncontroller.permission.model.livedatatypes.PermGroup
import com.android.permissioncontroller.permission.model.livedatatypes.PermState

/**
 * Utility class for evaluating permission states and groups. This class serves as the centralized
 * logic engine for both LiveData-based UI components and synchronous work, ensuring consistency in
 * how permissions are interpreted across the system.
 */
@SuppressLint("MissingPermission")
object LightAppPermGroupUtils {
    const val NON_RUNTIME_NORMAL_PERMS = "nonRuntimeNormalPerms"
    private const val LOG_TAG = "LightAppPermGroupUtils"
    private const val SYSTEM_GALLERY_ROLE_NAME = "android.app.role.SYSTEM_GALLERY"

    /**
     * Creates a [LightAppPermGroup] object synchronously, encapsulating the metadata and current
     * state of a permission group for a specific package.
     *
     * This method is the synchronous counterpart to `LightAppPermGroupLiveData`. It orchestrates
     * several low-level platform rules:
     * 1. Maps raw [PermState] data into full [LightPermission] models.
     * 2. Resolves foreground/background permission mapping via [ForegroundPermNames].
     * 3. Detects if the group contains permissions that split from install-time to runtime.
     * 4. Evaluates special system grants (e.g., Location Providers, System Gallery, and
     *    Compatibility).
     *
     * @param app The current Application instance.
     * @param packageInfo Lightweight information about the target package.
     * @param permGroup The metadata of the target permission group.
     * @param permStates A map of permission names to their raw flags and grant status.
     * @param user The user handle for whom the group is being evaluated.
     * @return A fully populated [LightAppPermGroup] object.
     */
    fun createLightAppPermGroup(
        app: Application,
        packageInfo: LightPackageInfo,
        permGroup: PermGroup,
        permStates: Map<String, PermState>,
        user: UserHandle,
    ): LightAppPermGroup {
        val allForegroundPerms = ForegroundPermNames.foregroundPermNames

        val permissionMap = mutableMapOf<String, LightPermission>()
        for ((permName, permState) in permStates) {
            val permInfo = permGroup.permissionInfos[permName] ?: continue
            val foregroundPerms = allForegroundPerms[permName]
            permissionMap[permName] =
                LightPermission(packageInfo, permInfo, permState, foregroundPerms)
        }

        val hasInstallToRuntimeSplit = hasInstallToRuntimeSplit(app, packageInfo, permissionMap)
        return LightAppPermGroup(
            packageInfo,
            permGroup.groupInfo,
            permissionMap,
            hasInstallToRuntimeSplit,
            isSpecialLocationGranted(app, packageInfo.packageName, permGroup.name, user),
            isSpecialFixedStorageGranted(
                app,
                packageInfo.packageName,
                permGroup.name,
                packageInfo.uid,
            ),
            isAllowedForCompatibility(app, permGroup.name, permissionMap),
        )
    }

    /**
     * Retrieves permission flags and grant states for all permissions in a group.
     *
     * Acts as the synchronous counterpart to [PermStateLiveData]. It evaluates every permission
     * requested by the package that belongs to the specified [permissionGroup].
     *
     * A permission is functionally "granted" if:
     * 1. It is reported as granted in the manifest (`REQUESTED_PERMISSION_GRANTED`).
     * 2. It has not been revoked for compatibility reasons (`FLAG_PERMISSION_REVOKED_COMPAT`).
     *
     * @param context Context used to query the PackageManager.
     * @param packageInfo Metadata of the package being evaluated.
     * @param permissionGroup The metadata of the target permission group.
     * @param user The user handle for whom states should be retrieved.
     * @return A map of permission names to their [PermState] (flags and grant status).
     */
    fun getPermStates(
        context: Context,
        packageInfo: LightPackageInfo,
        permissionGroup: PermGroup,
        user: UserHandle,
    ): Map<String, PermState> {
        val permissionStates = mutableMapOf<String, PermState>()
        for ((index, permissionName) in packageInfo.requestedPermissions.withIndex()) {
            permissionGroup.permissionInfos[permissionName]?.let { permInfo ->
                val packageFlags = packageInfo.requestedPermissionsFlags[index]
                val permFlags =
                    context.packageManager.getPermissionFlags(
                        permInfo.name,
                        packageInfo.packageName,
                        user,
                    )
                val granted =
                    packageFlags and PackageInfo.REQUESTED_PERMISSION_GRANTED != 0 &&
                        permFlags and PackageManager.FLAG_PERMISSION_REVOKED_COMPAT == 0
                permissionStates[permissionName] = PermState(permFlags, granted)
            }
        }
        return permissionStates
    }

    /**
     * Fetches the metadata for a permission group and all its constituent permissions.
     *
     * This method is the synchronous counterpart to [PermGroupLiveData]. It retrieves the
     * [PermissionGroupInfo] and identifies all [PermissionInfo] objects associated with the group.
     *
     * **Note:** Any changes to this logic must be synchronized with [PermGroupLiveData].
     *
     * @param app The current Application instance.
     * @param groupName The name of the permission group to retrieve.
     * @return A [PermGroup] object containing group and permission metadata, or null if the group
     *   could not be found.
     */
    // LINT.IfChange
    fun getPermGroup(app: Application, groupName: String): PermGroup? {
        val groupInfo = Utils.getGroupInfo(groupName, app) ?: return null
        val permInfos =
            when (groupInfo) {
                is PermissionGroupInfo -> {
                    try {
                        Utils.getInstalledRuntimePermissionInfosForGroup(
                            app.packageManager,
                            groupName,
                        )
                    } catch (_: PackageManager.NameNotFoundException) {
                        return null
                    }
                }
                is PermissionInfo -> listOf(groupInfo)
                else -> return null
            }

        val permissionInfos = mutableMapOf<String, LightPermInfo>()
        val platformPermissions = PermissionMapping.getRuntimePlatformPermissionNames()
        for (permInfo in permInfos) {
            val isSystem =
                if (platformPermissions.contains(permInfo.name)) {
                    true
                } else {
                    val pkgInfo = app.packageManager.getPackageInfo(permInfo.packageName, 0)
                    pkgInfo?.applicationInfo?.let {
                        (it.flags and ApplicationInfo.FLAG_SYSTEM) != 0
                    } ?: false
                }
            permissionInfos[permInfo.name] = LightPermInfo(permInfo, isSystem)
        }

        return PermGroup(LightPermGroupInfo(groupInfo), permissionInfos)
    }

    // LINT.ThenChange(./PermGroupLiveData.kt)

    /**
     * Identifies if a group contains runtime permissions that split from install-time permissions
     * in an Android version newer than the app's target SDK.
     *
     * @return `true` if such a split exists, indicating the app may have received the runtime
     *   permission automatically based on an older install grant.
     */
    fun hasInstallToRuntimeSplit(
        app: Application,
        packageInfo: LightPackageInfo,
        permissionMap: Map<String, LightPermission>,
    ): Boolean {
        val permissionManager = app.getSystemService(PermissionManager::class.java) ?: return false

        for (spi in permissionManager.splitPermissions) {
            val splitPerm = spi.splitPermission

            val pi =
                try {
                    app.packageManager.getPermissionInfo(splitPerm, 0)
                } catch (e: PackageManager.NameNotFoundException) {
                    Log.w(LOG_TAG, "No such permission: $splitPerm", e)
                    continue
                }

            // Skip if split permission is not "install" permission.
            if (pi.protection != PermissionInfo.PROTECTION_NORMAL) {
                continue
            }

            val newPerms = spi.newPermissions
            for (permName in newPerms) {
                val newPerm = permissionMap[permName]?.permInfo ?: continue

                // Skip if new permission is not "runtime" permission.
                if (newPerm.protection != PermissionInfo.PROTECTION_DANGEROUS) {
                    continue
                }

                if (packageInfo.targetSdkVersion < spi.targetSdk) {
                    return true
                }
            }
        }
        return false
    }

    /**
     * Determines if a package is granted special location access, such as being the device's active
     * Location Provider or an extra location controller package.
     *
     * @return `true` if location is enabled and the app is a provider, `false` if not, or `null` if
     *   this check doesn't apply to the given group/package.
     */
    fun isSpecialLocationGranted(
        app: Application,
        packageName: String,
        permGroupName: String,
        user: UserHandle,
    ): Boolean? {
        val userContext = Utils.getUserContext(app, user)
        return if (
            LocationUtils.isLocationGroupAndProvider(userContext, permGroupName, packageName)
        ) {
            LocationUtils.isLocationEnabled(userContext)
        } else if (
            LocationUtils.isLocationGroupAndControllerExtraPackage(app, permGroupName, packageName)
        ) {
            // The permission of the extra location controller package is determined by the status
            // of the controller package itself.
            LocationUtils.isExtraLocationControllerPackageEnabled(userContext)
        } else {
            null
        }
    }

    private val systemGalleryApps: List<String> by lazy {
        val roleManager =
            PermissionControllerApplication.get().getSystemService(RoleManager::class.java)
                ?: return@lazy emptyList()
        roleManager.getRoleHolders(SYSTEM_GALLERY_ROLE_NAME)
    }

    /**
     * Determines if an app is granted a "fixed" storage permission because it holds the System
     * Gallery role and has been granted the write media app op.
     */
    fun isSpecialFixedStorageGranted(
        app: Application,
        packageName: String,
        permGroupName: String,
        uid: Int,
    ): Boolean {
        if (
            permGroupName != Manifest.permission_group.READ_MEDIA_VISUAL &&
                permGroupName != Manifest.permission_group.STORAGE
        ) {
            return false
        }
        if (packageName !in systemGalleryApps) {
            return false
        }
        // This is the storage group, and the gallery app. Check the write media app op
        val appOps = app.getSystemService(AppOpsManager::class.java)
        return appOps.checkOpNoThrow(AppOpsManager.OPSTR_WRITE_MEDIA_IMAGES, uid, packageName) ==
            AppOpsManager.MODE_ALLOWED
    }

    /**
     * Evaluates whether a permission group is automatically granted for compatibility reasons. This
     * specifically handles the `ACCESS_LOCAL_NETWORK` and `NEARBY_DEVICES` relationship.
     *
     * **Note:** Changes to this logic must be replicated in `AppPermGroupUiInfoLiveData.kt`.
     */
    // LINT.IfChange
    fun isAllowedForCompatibility(
        app: Application,
        permGroupName: String,
        permissionMap: Map<String, LightPermission>,
    ): Boolean {
        // At the moment there's only ACCESS_LOCAL_NETWORK / NEARBY_DEVICES group that has this
        // special compatibility grant situation. However, in the future when there's other
        // permissions that are split this way, we should change this if condition to apply for
        // those permissions as well
        if (
            !Flags.accessLocalNetworkPermissionEnabled() ||
                permGroupName != Manifest.permission_group.NEARBY_DEVICES
        ) {
            return false
        }

        // TODO(b/479613003): Support Auto form factor
        // TODO(b/479896440): Support TV form factor
        if (DeviceUtils.isAuto(app) || DeviceUtils.isTelevision(app)) {
            return false
        }

        val flags = permissionMap[Manifest.permission.ACCESS_LOCAL_NETWORK]?.flags ?: 0
        val isImplicitGrant = (flags and PackageManager.FLAG_PERMISSION_REVOKE_WHEN_REQUESTED) != 0
        if (!isImplicitGrant) {
            return false
        }

        return permissionMap.none { (permissionName, lightPermission) ->
            permissionName != Manifest.permission.ACCESS_LOCAL_NETWORK && lightPermission.isGranted
        }
    }

    // LINT.ThenChange(./AppPermGroupUiInfoLiveData.kt)

    /**
     * Groups requested permissions by their platform permission group.
     *
     * The resulting map contains:
     * 1. Key: Platform permission group name. Value: List of requested runtime permissions
     *    belonging to that group.
     * 2. Key: [NON_RUNTIME_NORMAL_PERMS]. Value: List of all installed, non-runtime, normal
     *    protection permissions requested by the package.
     *
     * This method performs several filtering steps:
     * - Filters out permissions that are not installed or have been removed.
     * - If the package is an instant app, it filters out permissions that do not support instant
     *   apps.
     * - If the package's target SDK is below M, it filters out permissions marked as runtime-only.
     * - Groups runtime (dangerous) permissions by their platform group. If a permission doesn't
     *   belong to a standard platform group, its own name is used as the group name.
     *
     * @param app The current Application.
     * @param packageInfo Information about the package.
     * @return A map where keys are group names (or the special key) and values are lists of
     *   permission names.
     */
    fun getPackagePermissionsMap(
        app: Application,
        packageInfo: LightPackageInfo,
    ): Map<String, List<String>> {
        val permissionMap = mutableMapOf<String, MutableList<String>>()
        for (permName in packageInfo.requestedPermissions) {
            var groupName = PermissionMapping.getGroupOfPlatformPermission(permName)
            if (groupName == null) {
                val permInfo =
                    try {
                        app.packageManager.getPermissionInfo(permName, 0)
                    } catch (_: PackageManager.NameNotFoundException) {
                        continue
                    }

                if (
                    permInfo.flags and PermissionInfo.FLAG_INSTALLED == 0 ||
                        permInfo.flags and PermissionInfo.FLAG_REMOVED != 0
                ) {
                    continue
                }

                if (
                    packageInfo.isInstantApp &&
                        permInfo.protectionFlags and PermissionInfo.PROTECTION_FLAG_INSTANT == 0
                ) {
                    continue
                }

                if (
                    packageInfo.targetSdkVersion < Build.VERSION_CODES.M &&
                        (permInfo.protectionFlags and
                            PermissionInfo.PROTECTION_FLAG_RUNTIME_ONLY) != 0
                ) {
                    continue
                }

                // If this permission is a non-runtime, normal permission, add it to the
                // "non runtime" group
                if (permInfo.protection != PermissionInfo.PROTECTION_DANGEROUS) {
                    if (permInfo.protection == PermissionInfo.PROTECTION_NORMAL) {
                        val otherPermsList =
                            permissionMap.getOrPut(NON_RUNTIME_NORMAL_PERMS) { mutableListOf() }
                        otherPermsList.add(permInfo.name)
                    }
                    continue
                }

                groupName = PermissionMapping.getGroupOfPermission(permInfo) ?: permName
            }

            permissionMap.getOrPut(groupName) { mutableListOf() }.add(permName)
        }

        return permissionMap
    }
}
