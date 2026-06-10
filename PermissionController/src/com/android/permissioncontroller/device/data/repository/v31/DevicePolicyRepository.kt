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

package com.android.permissioncontroller.device.data.repository.v31

import android.app.Application
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.os.UserHandle
import android.provider.Settings
import com.android.permissioncontroller.permission.utils.Utils
import kotlin.concurrent.Volatile
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** This repository encapsulate device policy and management data. */
interface DevicePolicyRepository {
    /** Returns whether the device is managed by an enterprise. */
    suspend fun isDeviceManaged(): Boolean

    /** Returns whether the device is a financed device. */
    suspend fun isFinancedDevice(): Boolean

    /** Returns the active device admins for the user. */
    suspend fun getActiveDeviceAdmins(user: UserHandle): Set<ComponentName>

    companion object {
        @Volatile private var instance: DevicePolicyRepository? = null

        fun getInstance(application: Application): DevicePolicyRepository =
            instance
                ?: synchronized(this) {
                    DevicePolicyRepositoryImpl(application).also { instance = it }
                }
    }
}

class DevicePolicyRepositoryImpl(
    private val app: Application,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
) : DevicePolicyRepository {
    private val dpm = app.getSystemService(DevicePolicyManager::class.java)

    override suspend fun isDeviceManaged(): Boolean =
        withContext(dispatcher) { dpm?.isDeviceManaged ?: false }

    override suspend fun isFinancedDevice(): Boolean =
        withContext(dispatcher) {
            Settings.Global.getInt(app.contentResolver, "device_owner_type", 0) == 1
        }

    override suspend fun getActiveDeviceAdmins(user: UserHandle): Set<ComponentName> =
        withContext(dispatcher) {
            val userContext = Utils.getUserContext(app, user)
            val userDpm = userContext.getSystemService(DevicePolicyManager::class.java)
            userDpm?.activeAdmins?.toSet() ?: emptySet()
        }
}
