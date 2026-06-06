/*
 * Copyright (C) 2020 The Android Open Source Project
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

package com.android.permissioncontroller.permission.data

import android.content.pm.PackageManager
import android.util.Log
import com.android.permissioncontroller.PermissionControllerApplication
import com.android.permissioncontroller.permission.utils.PermissionMapping
import com.android.permissioncontroller.permission.utils.Utils

/**
 * A static map of background permission name -> list of foreground permission names for every
 * installed, runtime permission in every platform permission group. This value is static, since the
 * background/foreground permission relationships are defined by the system.
 */
object ForegroundPermNames {
    private const val LOG_TAG = "ForegroundPermNames"

    val foregroundPermNames: Map<String, List<String>> by lazy {
        val systemGroups = PermissionMapping.getPlatformPermissionGroups()
        val packageManager = PermissionControllerApplication.get().packageManager
        val permMap = mutableMapOf<String, MutableList<String>>()
        for (groupName in systemGroups) {
            val permInfos =
                try {
                    Utils.getInstalledRuntimePermissionInfosForGroup(packageManager, groupName)
                } catch (e: PackageManager.NameNotFoundException) {
                    Log.e(LOG_TAG, "Permission group `$groupName` not found.")
                    continue
                }
            for (permInfo in permInfos) {
                val backgroundPerm: String? = permInfo.backgroundPermission
                if (backgroundPerm != null) {
                    val foregroundPerms = permMap.getOrPut(backgroundPerm) { mutableListOf() }
                    foregroundPerms.add(permInfo.name)
                }
            }
        }
        permMap
    }
}
