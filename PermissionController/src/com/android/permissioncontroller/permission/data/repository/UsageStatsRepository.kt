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

package com.android.permissioncontroller.permission.data.repository

import android.app.Application
import android.app.usage.UsageStats
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.UserHandle
import com.android.modules.utils.build.SdkLevel
import com.android.permissioncontroller.flags.Flags
import com.android.permissioncontroller.permission.utils.Utils
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Repository to access usage stats data exposed by [UsageStatsManager]. */
interface UsageStatsRepository {
    /**
     * Returns a list of UsageStats for the given user, looking back [searchTimeMs].
     *
     * Note: Returns null if the user is disabled or is a work profile.
     *
     * @param user The user to query usage stats for.
     * @param searchTimeMs The lookback duration in milliseconds.
     * @param interval The usage stats interval (e.g. [UsageStatsManager.INTERVAL_MONTHLY]).
     */
    suspend fun getUsageStats(
        user: UserHandle,
        searchTimeMs: Long,
        interval: Int = UsageStatsManager.INTERVAL_MONTHLY,
    ): List<UsageStats>?

    companion object {
        @Volatile private var instance: UsageStatsRepository? = null

        fun getInstance(app: Application): UsageStatsRepository =
            instance ?: synchronized(this) { UsageStatsRepositoryImpl(app).also { instance = it } }
    }
}

class UsageStatsRepositoryImpl(
    private val context: Context,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
) : UsageStatsRepository {

    override suspend fun getUsageStats(
        user: UserHandle,
        searchTimeMs: Long,
        interval: Int,
    ): List<UsageStats>? =
        withContext(dispatcher) {
            if (Utils.isUserDisabledOrWorkProfile(user)) {
                return@withContext null
            }
            // In HSUM, ignore system user for usage stats because it's for unused apps.
            if (
                SdkLevel.isAtLeastC() &&
                    Flags.permissionSettingsHsuAppManagement() &&
                    Utils.isHeadlessSystemUser(user)
            ) {
                return@withContext null
            }
            val now = System.currentTimeMillis()
            val statsManager =
                Utils.getUserContext(context, user).getSystemService(UsageStatsManager::class.java)
            statsManager?.queryUsageStats(interval, now - searchTimeMs, now)
        }
}
