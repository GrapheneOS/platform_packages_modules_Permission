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

package com.android.permissioncontroller.tests.mocking.role.data.repository

import android.os.UserHandle
import com.android.permissioncontroller.role.data.repository.v31.RoleRepository

class FakeRoleRepository(
    private val exemptedPackages: Set<String> = emptySet(),
    private val roleHolders: MutableMap<Pair<String, UserHandle>, List<String>> = mutableMapOf(),
) : RoleRepository {
    override suspend fun getExemptedPackages(): Set<String> = exemptedPackages

    override suspend fun getRoleHolders(roleName: String, user: UserHandle): List<String> =
        roleHolders.getOrDefault(roleName to user, emptyList())

    fun setRoleHolders(roleName: String, user: UserHandle, holders: List<String>) {
        roleHolders[roleName to user] = holders
    }
}
