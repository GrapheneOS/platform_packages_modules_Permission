/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.android.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.permissioncontroller.tests.mocking.hibernation

import android.os.UserHandle
import android.telephony.TelephonyManager
import com.android.permissioncontroller.permission.data.repository.v31.TelephonyRepository

class FakeTelephonyRepository(
    private val carrierPrivilegedPackages: MutableMap<UserHandle, Set<String>> = mutableMapOf(),
    private var selfManagedPhoneAccounts: Set<String> = emptySet(),
) : TelephonyRepository {

    override suspend fun checkCarrierPrivileges(packageName: String, user: UserHandle): Int {
        val isPrivileged = carrierPrivilegedPackages[user]?.contains(packageName) ?: false
        return if (isPrivileged) {
            TelephonyManager.CARRIER_PRIVILEGE_STATUS_HAS_ACCESS
        } else {
            TelephonyManager.CARRIER_PRIVILEGE_STATUS_NO_ACCESS
        }
    }

    override suspend fun getSelfManagedPhoneAccounts(): Set<String> = selfManagedPhoneAccounts

    fun setCarrierPrivilegedPackages(user: UserHandle, packages: Set<String>) {
        carrierPrivilegedPackages[user] = packages
    }

    fun setSelfManagedPhoneAccounts(accounts: Set<String>) {
        selfManagedPhoneAccounts = accounts
    }
}
