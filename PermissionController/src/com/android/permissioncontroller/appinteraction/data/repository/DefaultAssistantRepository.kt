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
import androidx.annotation.GuardedBy
import com.android.permissioncontroller.permission.utils.Utils
import java.util.concurrent.Executor
import kotlin.concurrent.Volatile
import kotlin.coroutines.resume
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

interface DefaultAssistantRepository {
    /**
     * Check whether an application is visible for the assistant role.
     *
     * @param packageName the package name of the application
     * @param user the user to check the application for
     * @return whether the application is visible for the assistant role
     */
    suspend fun isVisibleForAssistant(packageName: String, user: UserHandle): Boolean

    /**
     * Get the default assistant
     *
     * @param user the user to get the default assistant for
     */
    suspend fun getDefaultAssistant(user: UserHandle): String?

    /**
     * Register a listener for default assistant changes.
     *
     * @param executor the executor to call the listener on
     * @param listener the listener to be added
     * @param user the user to add the listener for
     */
    fun addOnDefaultAssistantChangedListener(
        executor: Executor,
        listener: () -> Unit,
        user: UserHandle,
    )

    /**
     * Unregister a listener for default assistant changes.
     *
     * @param listener the listener to be removed
     * @param user the user to add the listener for
     */
    fun removeOnDefaultAssistantChangedListener(listener: () -> Unit, user: UserHandle)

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
    private val application: Application,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
) : DefaultAssistantRepository {
    private val roleManager = application.getSystemService(RoleManager::class.java)

    @GuardedBy("userListeners")
    private val userListeners =
        mutableMapOf<UserHandle, MutableMap<() -> Unit, OnRoleHoldersChangedListener>>()

    override suspend fun isVisibleForAssistant(packageName: String, user: UserHandle): Boolean =
        withContext(dispatcher) {
            val userContext = Utils.getUserContext(application, user)
            val userRoleManager = userContext.getSystemService(RoleManager::class.java)
            suspendCancellableCoroutine { continuation ->
                userRoleManager.isApplicationVisibleForRole(
                    RoleManager.ROLE_ASSISTANT,
                    packageName,
                    application.mainExecutor,
                ) { visible ->
                    continuation.resume(visible)
                }
            }
        }

    override suspend fun getDefaultAssistant(user: UserHandle): String? =
        withContext(dispatcher) {
            roleManager.getRoleHoldersAsUser(RoleManager.ROLE_ASSISTANT, user).singleOrNull()
        }

    override fun addOnDefaultAssistantChangedListener(
        executor: Executor,
        listener: () -> Unit,
        user: UserHandle,
    ) {
        val roleListener: OnRoleHoldersChangedListener
        synchronized(userListeners) {
            var listeners = userListeners[user]
            if (listeners?.contains(listener) == true) {
                return
            }
            if (listeners == null) {
                listeners = mutableMapOf()
                userListeners[user] = listeners
            }
            roleListener = OnRoleHoldersChangedListener { roleName, _ ->
                if (roleName == RoleManager.ROLE_ASSISTANT) {
                    listener()
                }
            }
            listeners[listener] = roleListener
        }
        roleManager.addOnRoleHoldersChangedListenerAsUser(executor, roleListener, user)
    }

    override fun removeOnDefaultAssistantChangedListener(
        listener: () -> Unit,
        user: UserHandle,
    ) {
        val roleListener =
            synchronized(userListeners) {
                val listeners = userListeners[user] ?: return
                listeners.remove(listener)?.also {
                    if (listeners.isEmpty()) {
                        userListeners -= user
                    }
                }
            } ?: return
        roleManager.removeOnRoleHoldersChangedListenerAsUser(roleListener, user)
    }
}
