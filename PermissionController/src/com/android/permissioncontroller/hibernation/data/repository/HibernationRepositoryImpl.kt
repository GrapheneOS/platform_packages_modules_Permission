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

package com.android.permissioncontroller.hibernation.data.repository

import android.app.Application
import android.apphibernation.AppHibernationManager
import android.os.Build
import android.os.UserHandle
import android.util.Log
import androidx.annotation.RequiresApi
import com.android.permissioncontroller.permission.utils.Utils
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Implementation of [HibernationRepository] that interacts with [AppHibernationManager]. */
@RequiresApi(Build.VERSION_CODES.S)
class HibernationRepositoryImpl(
    private val context: Application,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) : HibernationRepository {

    private val LOG_TAG = "HibernationRepository"

    override suspend fun getHibernatingPackages(user: UserHandle): Set<String> =
        withContext(dispatcher) {
            try {
                val userContext = Utils.getUserContext(context, user)
                val hibernationManager =
                    userContext.getSystemService(AppHibernationManager::class.java)
                hibernationManager?.getHibernatingPackagesForUser()?.toSet() ?: emptySet()
            } catch (e: Exception) {
                Log.e(LOG_TAG, "Failed to get hibernating packages for user $user", e)
                emptySet()
            }
        }

    override suspend fun isHibernatingForUser(packageName: String, user: UserHandle): Boolean =
        withContext(dispatcher) {
            try {
                val userContext = Utils.getUserContext(context, user)
                val hibernationManager =
                    userContext.getSystemService(AppHibernationManager::class.java)
                hibernationManager?.isHibernatingForUser(packageName) ?: false
            } catch (e: Exception) {
                Log.e(LOG_TAG, "Failed to check if $packageName is hibernating for user $user", e)
                false
            }
        }

    override suspend fun setHibernatingForUser(
        packageName: String,
        user: UserHandle,
        isHibernating: Boolean,
    ) {
        withContext(dispatcher) {
            try {
                val userContext = Utils.getUserContext(context, user)
                val hibernationManager =
                    userContext.getSystemService(AppHibernationManager::class.java)
                hibernationManager?.setHibernatingForUser(packageName, isHibernating)
            } catch (e: Exception) {
                Log.e(
                    LOG_TAG,
                    "Failed to set hibernating for $packageName to $isHibernating for user $user",
                    e,
                )
            }
        }
    }

    override suspend fun isHibernatingGlobally(packageName: String): Boolean =
        withContext(dispatcher) {
            try {
                val hibernationManager = context.getSystemService(AppHibernationManager::class.java)
                hibernationManager?.isHibernatingGlobally(packageName) ?: false
            } catch (e: Exception) {
                Log.e(LOG_TAG, "Failed to check if $packageName is hibernating globally", e)
                false
            }
        }

    override suspend fun setHibernatingGlobally(packageName: String, isHibernating: Boolean) {
        withContext(dispatcher) {
            try {
                val hibernationManager = context.getSystemService(AppHibernationManager::class.java)
                hibernationManager?.setHibernatingGlobally(packageName, isHibernating)
            } catch (e: Exception) {
                Log.e(
                    LOG_TAG,
                    "Failed to set hibernating globally for $packageName to $isHibernating",
                    e,
                )
            }
        }
    }

    companion object {
        @Volatile private var INSTANCE: HibernationRepositoryImpl? = null

        fun getInstance(app: Application): HibernationRepositoryImpl {
            return INSTANCE
                ?: synchronized(this) {
                    INSTANCE ?: HibernationRepositoryImpl(app).also { INSTANCE = it }
                }
        }
    }
}
