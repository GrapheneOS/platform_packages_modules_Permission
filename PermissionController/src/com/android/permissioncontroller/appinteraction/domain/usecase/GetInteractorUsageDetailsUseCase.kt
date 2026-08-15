/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.permissioncontroller.appinteraction.domain.usecase

import android.content.Context
import android.os.Build
import android.os.UserHandle
import androidx.annotation.RequiresApi
import com.android.permissioncontroller.appinteraction.AppInteractionUtil
import com.android.permissioncontroller.appinteraction.data.repository.AppInteractionRepository
import com.android.permissioncontroller.appinteraction.domain.model.AccessHistory
import com.android.permissioncontroller.appinteraction.domain.model.InteractorTimelineItem
import com.android.permissioncontroller.pm.data.repository.v31.PackageRepository
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit
import kotlin.math.max

/**
 * This use case gets the interactor usage details and returns the [InteractorTimelineItem] in a map
 * of its past 24 hours usages and past 7 days usages of target packages. The returned list contains
 * the latest interaction history for each target package (for each day if KEY_PAST_7_DAYS) in
 * descending order of access time.
 *
 * @param appInteractionRepository The repository to use to get the interactor usages
 */
@RequiresApi(Build.VERSION_CODES_FULL.CINNAMON_BUN)
class GetInteractorUsageDetailsUseCase(
    private val appInteractionRepository: AppInteractionRepository,
    private val packageRepository: PackageRepository,
) {
    suspend operator fun invoke(
        context: Context,
        interactorPackageName: String,
        user: UserHandle,
    ): Map<String, List<InteractorTimelineItem>> {
        if (!AppInteractionUtil.isPrivacyDashboardAgentActivityEnabled(context)) {
            return emptyMap()
        }

        val interactorUid = packageRepository.getPackageUid(interactorPackageName, user)
        val accessHistories = appInteractionRepository.getAccessHistory(context, user)
        val deviceAssistancePackageNames =
            appInteractionRepository.getDeviceAssistancePackageNames(context).toSet()
        val now = System.currentTimeMillis()
        val timeStamp24Hours = max(now - TimeUnit.DAYS.toMillis(1), Instant.EPOCH.toEpochMilli())
        val timeStamp7Days = max(now - TimeUnit.DAYS.toMillis(7), Instant.EPOCH.toEpochMilli())
        val zoneId = ZoneId.systemDefault()
        return accessHistories
            .filter { it.interactorPackageName == interactorPackageName }
            .sortedBy { it.accessTime }
            .fold(
                mapOf(
                    KEY_PAST_24_HOURS to mutableMapOf<String, InteractorTimelineItem>(),
                    KEY_PAST_7_DAYS to mutableMapOf<String, InteractorTimelineItem>(),
                )
            ) { map, accessHistory ->
                val isDeviceAssistance =
                    accessHistory.targetPackageName in deviceAssistancePackageNames
                val interactorAccessKey =
                    if (isDeviceAssistance) {
                        DEVICE_ASSISTANCE_TARGET_PACKAGE_NAME
                    } else {
                        accessHistory.targetPackageName
                    }
                if (accessHistory.accessTime > timeStamp24Hours) {
                    map[KEY_PAST_24_HOURS]!![interactorAccessKey] =
                        createInteractorAccessInfo(
                            interactorUid,
                            accessHistory,
                            user,
                            isDeviceAssistance,
                        )
                }
                if (accessHistory.accessTime > timeStamp7Days) {
                    val accessDate =
                        ZonedDateTime.ofInstant(
                                Instant.ofEpochMilli(accessHistory.accessTime),
                                zoneId,
                            )
                            .toLocalDate()
                    val interactorAccessKeyByDate = "$interactorAccessKey-$accessDate"
                    map[KEY_PAST_7_DAYS]!![interactorAccessKeyByDate] =
                        createInteractorAccessInfo(
                            interactorUid,
                            accessHistory,
                            user,
                            isDeviceAssistance,
                        )
                }
                map
            }
            .mapValues {
                it.value.values.toList().sortedByDescending { item -> item.lastAccessTime }
            }
    }

    private fun createInteractorAccessInfo(
        interactorUid: Int,
        accessHistory: AccessHistory,
        user: UserHandle,
        isDeviceAssistance: Boolean,
    ): InteractorTimelineItem =
        InteractorTimelineItem(
            interactorUid,
            accessHistory.interactorPackageName,
            accessHistory.targetPackageName,
            user,
            accessHistory.accessTime,
            accessHistory.interactionUri,
            isDeviceAssistance,
        )

    companion object {
        const val KEY_PAST_24_HOURS = "PAST_24_HOURS"
        const val KEY_PAST_7_DAYS = "PAST_7_DAYS"
        private const val DEVICE_ASSISTANCE_TARGET_PACKAGE_NAME = "DEVICE_ASSISTANCE"
    }
}
