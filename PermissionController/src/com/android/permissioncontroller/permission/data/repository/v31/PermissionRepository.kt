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

package com.android.permissioncontroller.permission.data.repository.v31

import android.app.Application
import android.content.pm.PackageItemInfo
import android.content.pm.PackageManager
import android.content.pm.PermissionGroupInfo
import android.content.pm.PermissionInfo
import android.os.UserHandle
import android.text.TextUtils
import android.util.Log
import com.android.modules.utils.build.SdkLevel
import com.android.permissioncontroller.permission.utils.PermissionMapping
import kotlin.concurrent.Volatile
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * This repository encapsulates permission data (i.e. permission or permission group definitions,
 * package permission states etc.) exposed by [android.permission.PermissionManager] and
 * [PackageManager].
 */
interface PermissionRepository {
    /**
     * Gets the flags associated with a permission.
     *
     * @see PackageManager.getPermissionFlags
     */
    suspend fun getPermissionFlags(
        permissionName: String,
        packageName: String,
        user: UserHandle,
    ): Int

    /**
     * Retrieves the localized label for a given permission group.
     *
     * This method prioritizes finding a [android.content.pm.PermissionGroupInfo] matching the
     * [groupName]. If that fails, it falls back to looking up a
     * [android.content.pm.PermissionInfo]. Finally, it loads the safe label from the found
     * [PackageItemInfo].
     *
     * @param groupName The name of the permission group.
     * @return The localized label, or the raw [groupName] if no matching info is found.
     * @see PackageManager.getPermissionGroupInfo
     * @see PackageItemInfo.loadSafeLabel
     */
    suspend fun getPermissionGroupLabel(groupName: String): CharSequence

    /** Gets a list of permission group to be shown in the privacy dashboard. */
    fun getPermissionGroupsForPrivacyDashboard(): List<String>

    /**
     * Checks if a given UID has been granted a permission.
     *
     * @param permissionName The name of the permission to check.
     * @param uid The UID of the package to check.
     * @return [PackageManager.PERMISSION_GRANTED] if the package has the permission,
     *   [PackageManager.PERMISSION_DENIED] otherwise.
     * @see android.content.Context.checkPermission
     *
     * **Recommendation:** Prefer using this method over [android.content.Context.checkPermission]
     * when performing permission checks within the PermissionController module. Routing checks
     * through this repository improves testability by allowing the use of fakes in unit tests,
     * eliminating the need to mock the system [android.content.Context].
     */
    suspend fun checkPermission(permissionName: String, uid: Int): Int

    companion object {
        @Volatile private var instance: PermissionRepository? = null

        fun getInstance(application: Application): PermissionRepository =
            instance
                ?: synchronized(this) {
                    PermissionRepositoryImpl(application).also { instance = it }
                }
    }
}

class PermissionRepositoryImpl(
    private val application: Application,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
) : PermissionRepository {
    private val packageManager = application.packageManager

    override suspend fun getPermissionFlags(
        permissionName: String,
        packageName: String,
        user: UserHandle,
    ): Int =
        withContext(dispatcher) {
            packageManager.getPermissionFlags(permissionName, packageName, user)
        }

    override suspend fun checkPermission(permissionName: String, uid: Int): Int =
        withContext(dispatcher) { application.checkPermission(permissionName, -1, uid) }

    override suspend fun getPermissionGroupLabel(groupName: String): CharSequence =
        withContext(dispatcher) {
            val groupInfo: PackageItemInfo? =
                getPermissionGroupInfo(groupName) ?: getPermissionInfo(groupName)
            groupInfo?.loadSafeLabel(
                packageManager,
                0f,
                TextUtils.SAFE_STRING_FLAG_FIRST_LINE or TextUtils.SAFE_STRING_FLAG_TRIM,
            ) ?: groupName
        }

    private fun getPermissionGroupInfo(groupName: String): PermissionGroupInfo? {
        return try {
            packageManager.getPermissionGroupInfo(groupName, 0)
        } catch (_: PackageManager.NameNotFoundException) {
            Log.w(LOG_TAG, "Permission group `$groupName` not found.")
            null
        }
    }

    private fun getPermissionInfo(permissionName: String): PermissionInfo? {
        return try {
            packageManager.getPermissionInfo(permissionName, 0)
        } catch (_: PackageManager.NameNotFoundException) {
            Log.w(LOG_TAG, "Permission `$permissionName` not found.")
            null
        }
    }

    override fun getPermissionGroupsForPrivacyDashboard(): List<String> {
        return if (SdkLevel.isAtLeastT()) {
            PermissionMapping.getPlatformPermissionGroups().filter {
                it != android.Manifest.permission_group.NOTIFICATIONS
            }
        } else {
            PermissionMapping.getPlatformPermissionGroups()
        }
    }

    companion object {
        private const val LOG_TAG = "PermissionRepository"
    }
}
