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

package com.android.permissioncontroller.permission.data.repository.v31

import android.app.Application
import android.os.UserHandle
import android.telecom.TelecomManager
import android.telephony.TelephonyManager
import com.android.permissioncontroller.permission.utils.Utils
import kotlin.concurrent.Volatile
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Repository interface to query telephony and telecom state, such as carrier privileges and
 * self-managed phone accounts.
 */
interface TelephonyRepository {
    /** Check whether a package has carrier privileges for the given user. */
    suspend fun checkCarrierPrivileges(packageName: String, user: UserHandle): Int

    /** @return Set of package names of self-managed phone accounts for the calling user. */
    suspend fun getSelfManagedPhoneAccounts(): Set<String>

    companion object {
        @Volatile private var instance: TelephonyRepository? = null

        fun getInstance(app: Application): TelephonyRepository =
            instance ?: synchronized(this) { TelephonyRepositoryImpl(app).also { instance = it } }
    }
}

class TelephonyRepositoryImpl(
    private val app: Application,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
) : TelephonyRepository {

    override suspend fun checkCarrierPrivileges(packageName: String, user: UserHandle): Int =
        withContext(dispatcher) {
            val userContext = Utils.getUserContext(app, user)
            val telephonyManager = userContext.getSystemService(TelephonyManager::class.java)
            telephonyManager?.checkCarrierPrivilegesForPackageAnyPhone(packageName)
                ?: TelephonyManager.CARRIER_PRIVILEGE_STATUS_NO_ACCESS
        }

    override suspend fun getSelfManagedPhoneAccounts(): Set<String> =
        withContext(dispatcher) {
            val telecomManager = app.getSystemService(TelecomManager::class.java)
            telecomManager?.selfManagedPhoneAccounts?.map { it.componentName.packageName }?.toSet()
                ?: emptySet()
        }
}
