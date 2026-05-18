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

package com.android.permissioncontroller.tests.mocking.hibernation

import android.os.UserHandle
import com.android.permissioncontroller.permission.data.repository.v31.EnabledSystemServicesRepository

class FakeEnabledSystemServicesRepository(
    private var activeServicesPackages: MutableMap<UserHandle, Set<String>> = mutableMapOf(),
    private var enabledDeviceAdmins: MutableMap<UserHandle, Set<String>> = mutableMapOf(),
) : EnabledSystemServicesRepository {

    override suspend fun getActiveServicesPackages(user: UserHandle): Set<String> =
        activeServicesPackages.getOrDefault(user, emptySet())

    override suspend fun getEnabledDeviceAdmins(
        user: UserHandle,
        activeAdminPkgs: Set<String>,
    ): Set<String> = enabledDeviceAdmins.getOrDefault(user, emptySet()).intersect(activeAdminPkgs)

    fun setActiveServicesPackages(user: UserHandle, packages: Set<String>) {
        activeServicesPackages[user] = packages
    }

    fun setEnabledDeviceAdmins(user: UserHandle, packages: Set<String>) {
        enabledDeviceAdmins[user] = packages
    }
}
