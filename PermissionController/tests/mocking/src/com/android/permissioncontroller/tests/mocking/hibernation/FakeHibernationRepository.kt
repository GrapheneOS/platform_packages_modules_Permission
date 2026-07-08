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
import com.android.permissioncontroller.hibernation.data.repository.HibernationRepository

class FakeHibernationRepository : HibernationRepository {
    private val hibernatingPackages = mutableMapOf<UserHandle, MutableSet<String>>()
    private val globallyHibernatedPackages = mutableSetOf<String>()

    fun setHibernatingPackages(user: UserHandle, packages: Set<String>) {
        hibernatingPackages[user] = packages.toMutableSet()
    }

    override suspend fun getHibernatingPackages(user: UserHandle): Set<String> {
        return hibernatingPackages[user] ?: emptySet()
    }

    override suspend fun isHibernatingForUser(packageName: String, user: UserHandle): Boolean {
        return hibernatingPackages[user]?.contains(packageName) ?: false
    }

    override suspend fun setHibernatingForUser(
        packageName: String,
        user: UserHandle,
        isHibernating: Boolean,
    ) {
        val userPackages = hibernatingPackages.getOrPut(user) { mutableSetOf() }
        if (isHibernating) {
            userPackages.add(packageName)
        } else {
            userPackages.remove(packageName)
        }
    }

    override suspend fun isHibernatingGlobally(packageName: String): Boolean {
        return globallyHibernatedPackages.contains(packageName)
    }

    override suspend fun setHibernatingGlobally(packageName: String, isHibernating: Boolean) {
        if (isHibernating) {
            globallyHibernatedPackages.add(packageName)
        } else {
            globallyHibernatedPackages.remove(packageName)
        }
    }
}
