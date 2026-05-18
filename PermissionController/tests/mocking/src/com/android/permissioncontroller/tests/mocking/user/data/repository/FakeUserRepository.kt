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

package com.android.permissioncontroller.tests.mocking.user.data.repository

import android.os.Process
import android.os.UserHandle
import com.android.permissioncontroller.user.data.repository.v31.UserRepository

class FakeUserRepository(
    private val currentUserProfiles: List<Int> = listOf(Process.myUserHandle().identifier),
    private val quietUserProfiles: List<Int> = emptyList(),
    private val showInQuiteModeProfiles: List<Int> = emptyList(),
    private val unlockedUsers: Set<UserHandle> = setOf(Process.myUserHandle()),
    private val enabledUsers: Set<UserHandle> = setOf(Process.myUserHandle()),
    private val managedProfiles: Set<UserHandle> = emptySet(),
) : UserRepository {
    override suspend fun getUserProfilesIncludingCurrentUser(): List<Int> = currentUserProfiles

    override suspend fun shouldShowInQuietMode(userId: Int): Boolean =
        showInQuiteModeProfiles.contains(userId)

    override suspend fun isQuietModeEnabled(userId: Int): Boolean =
        quietUserProfiles.contains(userId)

    override suspend fun isUserUnlocked(user: UserHandle): Boolean = unlockedUsers.contains(user)

    override suspend fun isUserEnabled(user: UserHandle): Boolean = enabledUsers.contains(user)

    override suspend fun isManagedProfile(user: UserHandle): Boolean =
        managedProfiles.contains(user)
}
