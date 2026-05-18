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

package com.android.permissioncontroller.tests.mocking.device.data.repository

import android.content.ComponentName
import android.os.UserHandle
import com.android.permissioncontroller.device.data.repository.v31.DevicePolicyRepository

class FakeDevicePolicyRepository(
    private var deviceManaged: Boolean = false,
    private var financedDevice: Boolean = false,
    private val activeDeviceAdmins: MutableMap<UserHandle, Set<ComponentName>> = mutableMapOf(),
) : DevicePolicyRepository {
    override suspend fun isDeviceManaged(): Boolean = deviceManaged

    override suspend fun isFinancedDevice(): Boolean = financedDevice

    override suspend fun getActiveDeviceAdmins(user: UserHandle): Set<ComponentName> =
        activeDeviceAdmins.getOrDefault(user, emptySet())

    fun setDeviceManaged(managed: Boolean) {
        deviceManaged = managed
    }

    fun setFinancedDevice(financed: Boolean) {
        financedDevice = financed
    }

    fun setActiveDeviceAdmins(user: UserHandle, admins: Set<ComponentName>) {
        activeDeviceAdmins[user] = admins
    }
}
