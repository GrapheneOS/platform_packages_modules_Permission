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

package com.android.permissioncontroller.tests.mocking.permission.data.repository

import android.os.UserHandle
import com.android.permissioncontroller.permission.data.repository.UsageStatsRepository
import com.android.permissioncontroller.permission.domain.model.AppUsageStats

class FakeUsageStatsRepository(
    private val usageStats: MutableMap<UserHandle, List<AppUsageStats>> = mutableMapOf()
) : UsageStatsRepository {

    override suspend fun getUsageStats(
        user: UserHandle,
        searchTimeMs: Long,
        interval: Int,
    ): List<AppUsageStats>? {
        return usageStats[user]
    }

    fun setUsageStats(user: UserHandle, stats: List<AppUsageStats>) {
        usageStats[user] = stats
    }

    override suspend fun getLastTimeAnyComponentUsed(packageName: String): Long {
        return usageStats.values
            .flatten()
            .filter { it.packageName == packageName }
            .map { it.lastTimeAnyComponentUsed }
            .maxOrNull() ?: 0L
    }
}
