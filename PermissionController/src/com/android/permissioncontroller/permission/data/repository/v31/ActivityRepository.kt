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

import android.app.ActivityManager
import android.app.Application
import android.os.UserHandle
import com.android.permissioncontroller.permission.utils.Utils
import kotlin.concurrent.Volatile
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Repository interface wrapping ActivityManager system queries to facilitate modular architecture
 * and robust unit testing.
 */
interface ActivityRepository {
    /**
     * Returns the running importance of the package for the specified user. Maps to
     * [ActivityManager.getPackageImportance].
     */
    suspend fun getPackageImportance(packageName: String, user: UserHandle): Int

    companion object {
        @Volatile private var instance: ActivityRepository? = null

        fun getInstance(app: Application): ActivityRepository =
            instance ?: synchronized(this) { ActivityRepositoryImpl(app).also { instance = it } }
    }
}

class ActivityRepositoryImpl(
    private val app: Application,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
) : ActivityRepository {

    override suspend fun getPackageImportance(packageName: String, user: UserHandle): Int =
        withContext(dispatcher) {
            val userContext = Utils.getUserContext(app, user)
            val activityManager = userContext.getSystemService(ActivityManager::class.java)
            activityManager?.getPackageImportance(packageName)
                ?: ActivityManager.RunningAppProcessInfo.IMPORTANCE_GONE
        }
}
