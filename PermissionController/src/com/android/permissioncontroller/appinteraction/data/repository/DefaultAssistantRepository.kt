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

package com.android.permissioncontroller.appinteraction.data.repository

import android.app.Application
import android.app.role.OnRoleHoldersChangedListener
import android.app.role.RoleManager
import android.os.UserHandle
import java.util.concurrent.Executor
import kotlin.concurrent.Volatile
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

interface DefaultAssistantRepository {
    /**
     * Get the default assistant
     *
     * @param user the user to get the default assistant for
     */
    suspend fun getDefaultAssistant(user: UserHandle): String?

    /**
     * Register an OnRoleHoldersChangedListener for the user
     *
     * @param executor the executor to call the listener on
     * @param listener the listener to be added
     * @param user the user to add the listener for
     */
    fun addOnRoleHoldersChangedListener(
        executor: Executor,
        listener: OnRoleHoldersChangedListener,
        user: UserHandle,
    )

    /**
     * Unregister an OnRoleHoldersChangedListener for the user
     *
     * @param listener the listener to be removed
     * @param user the user to add the listener for
     */
    fun removeOnRoleHoldersChangedListener(listener: OnRoleHoldersChangedListener, user: UserHandle)

    companion object {
        @Volatile private var instance: DefaultAssistantRepository? = null

        fun getInstance(application: Application): DefaultAssistantRepository =
            instance
                ?: synchronized(this) {
                    instance ?: DefaultAssistantRepositoryImpl(application).also { instance = it }
                }
    }
}

class DefaultAssistantRepositoryImpl(
    application: Application,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
) : DefaultAssistantRepository {
    private val roleManager = application.getSystemService(RoleManager::class.java)

    override suspend fun getDefaultAssistant(user: UserHandle): String? =
        withContext(dispatcher) {
            roleManager.getRoleHoldersAsUser(RoleManager.ROLE_ASSISTANT, user).singleOrNull()
        }

    override fun addOnRoleHoldersChangedListener(
        executor: Executor,
        listener: OnRoleHoldersChangedListener,
        user: UserHandle,
    ) {
        roleManager.addOnRoleHoldersChangedListenerAsUser(executor, listener, user)
    }

    override fun removeOnRoleHoldersChangedListener(
        listener: OnRoleHoldersChangedListener,
        user: UserHandle,
    ) {
        roleManager.removeOnRoleHoldersChangedListenerAsUser(listener, user)
    }
}
