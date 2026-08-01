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

package com.android.permissioncontroller.tests.mocking.appinteraction.domain.usecase

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.UserHandle
import android.platform.test.annotations.RequiresFlagsDisabled
import android.platform.test.annotations.RequiresFlagsEnabled
import android.platform.test.flag.junit.CheckFlagsRule
import android.platform.test.flag.junit.DeviceFlagsValueProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.android.permissioncontroller.appinteraction.domain.model.AccessHistory
import com.android.permissioncontroller.appinteraction.domain.model.InteractorTimelineItem
import com.android.permissioncontroller.appinteraction.domain.usecase.GetInteractorUsageDetailsUseCase
import com.android.permissioncontroller.appinteraction.domain.usecase.GetInteractorUsageDetailsUseCase.Companion.KEY_PAST_24_HOURS
import com.android.permissioncontroller.appinteraction.domain.usecase.GetInteractorUsageDetailsUseCase.Companion.KEY_PAST_7_DAYS
import com.android.permissioncontroller.flags.Flags
import com.android.permissioncontroller.tests.mocking.appinteraction.data.repository.FakeAppInteractionRepository
import com.android.permissioncontroller.tests.mocking.pm.data.repository.FakePackageRepository
import com.android.permissioncontroller.tests.mocking.pm.data.repository.FakePackageRepository.Companion.TEST_UID
import com.google.common.truth.Truth.assertWithMessage
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.test.runTest
import org.junit.Assume.assumeFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mock
import org.mockito.Mockito.`when` as whenever
import org.mockito.MockitoAnnotations

/** Unit tests for [GetInteractorUsageDetailsUseCase]. */
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.BAKLAVA)
class GetInteractorUsageDetailsUseCaseTest {
    @get:Rule val checkFlagsRule: CheckFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule()
    @Mock private lateinit var mockContext: Context
    @Mock private lateinit var packageManager: PackageManager
    @Mock private lateinit var userHandle: UserHandle

    private lateinit var useCase: GetInteractorUsageDetailsUseCase
    private val instrumentation = InstrumentationRegistry.getInstrumentation()!!
    private val instrumentationContext = instrumentation.targetContext!!
    private val zoneId = ZoneId.systemDefault()
    private val now = ZonedDateTime.now(zoneId)

    @Before
    fun setUp() {
        MockitoAnnotations.initMocks(this)
        whenever(mockContext.packageManager).thenReturn(packageManager)
        whenever(packageManager.hasSystemFeature(PackageManager.FEATURE_AUTOMOTIVE))
            .thenReturn(false)
        whenever(packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)).thenReturn(false)
        whenever(packageManager.hasSystemFeature(PackageManager.FEATURE_WATCH)).thenReturn(false)
    }

    @Test
    @RequiresFlagsEnabled(
        Flags.FLAG_PRIVACY_DASHBOARD_AGENT_ACTIVITY_ENABLED,
        FLAG_ENABLE_APP_INTERACTION_API,
    )
    fun getInteractorUsages_success() = runTest {
        assumeFalse(isTv() || isWatch())

        val accessHistory =
            listOf(
                // Interactor 1: 2 accesses in last 24 hours, 1 in last 7 days
                createAccessHistory(
                    interactorPackageName = INTERACTOR_NAME_1,
                    targetPackageName = TARGET_NAME_1,
                    interactionUri = INTERACTION_URI_1,
                    accessTime = now.minusHours(1).toInstant().toEpochMilli(),
                ),
                createAccessHistory(
                    interactorPackageName = INTERACTOR_NAME_1,
                    targetPackageName = TARGET_NAME_2,
                    interactionUri = INTERACTION_URI_2,
                    accessTime = now.minusHours(2).toInstant().toEpochMilli(),
                ),
                createAccessHistory(
                    interactorPackageName = INTERACTOR_NAME_1,
                    targetPackageName = TARGET_NAME_3,
                    interactionUri = INTERACTION_URI_3,
                    accessTime = now.minusDays(3).toInstant().toEpochMilli(),
                ),
                // Interactor 2: 1 access in last 24 hours, 0 in last 7 days
                createAccessHistory(
                    interactorPackageName = INTERACTOR_NAME_2,
                    targetPackageName = TARGET_NAME_1,
                    interactionUri = INTERACTION_URI_1,
                    accessTime = now.minusHours(2).toInstant().toEpochMilli(),
                ),
            )
        val appInteractionRepository = FakeAppInteractionRepository(accessHistory)
        val packageRepository = FakePackageRepository()
        useCase = GetInteractorUsageDetailsUseCase(appInteractionRepository, packageRepository)

        val result = useCase(mockContext, INTERACTOR_NAME_1, userHandle)
        val past24Hours = result[KEY_PAST_24_HOURS]!!
        val past7Days = result[KEY_PAST_7_DAYS]!!

        assertWithMessage("Interactor 1 should have 2 accesses in the past 24 hours")
            .that(past24Hours.size)
            .isEqualTo(2)
        assertWithMessage("Interactor 1 should have 3 accesses in the past 7 days")
            .that(past7Days.size)
            .isEqualTo(3)

        past7Days.forEach { accessHistory ->
            assertWithMessage(
                    "The result should only contain access history for interactor 1, but" +
                        " instead found: $accessHistory"
                )
                .that(accessHistory.interactorPackageName)
                .isEqualTo(INTERACTOR_NAME_1)
        }
    }

    @Test
    @RequiresFlagsEnabled(
        Flags.FLAG_PRIVACY_DASHBOARD_AGENT_ACTIVITY_ENABLED,
        FLAG_ENABLE_APP_INTERACTION_API,
    )
    fun getInteractorUsages_showsOnlyLastAccess() = runTest {
        assumeFalse(isTv() || isWatch())

        val accessHistory =
            listOf(
                createAccessHistory(
                    interactorPackageName = INTERACTOR_NAME_1,
                    targetPackageName = TARGET_NAME_1,
                    interactionUri = INTERACTION_URI_1,
                    accessTime = now.minusHours(1).toInstant().toEpochMilli(),
                ),
                createAccessHistory(
                    interactorPackageName = INTERACTOR_NAME_1,
                    targetPackageName = TARGET_NAME_1,
                    interactionUri = INTERACTION_URI_1,
                    accessTime = now.minusHours(2).toInstant().toEpochMilli(),
                ),
            )
        val appInteractionRepository = FakeAppInteractionRepository(accessHistory)
        val packageRepository = FakePackageRepository()
        useCase = GetInteractorUsageDetailsUseCase(appInteractionRepository, packageRepository)

        val result = useCase(mockContext, INTERACTOR_NAME_1, userHandle)
        val past24Hours = result[KEY_PAST_24_HOURS]!!

        assertWithMessage("There should only be 1 access history in the past 24 hours")
            .that(past24Hours.size)
            .isEqualTo(1)

        assertWithMessage("Only the last access should be returned")
            .that(past24Hours)
            .containsExactly(
                InteractorTimelineItem(
                    TEST_UID,
                    INTERACTOR_NAME_1,
                    TARGET_NAME_1,
                    userHandle,
                    now.minusHours(1).toInstant().toEpochMilli(),
                    INTERACTION_URI_1,
                    false,
                )
            )
    }

    @Test
    @RequiresFlagsEnabled(
        Flags.FLAG_PRIVACY_DASHBOARD_AGENT_ACTIVITY_ENABLED,
        FLAG_ENABLE_APP_INTERACTION_API,
    )
    fun getInteractorUsages_resultIsInDescendingAccessTime() = runTest {
        assumeFalse(isTv() || isWatch())

        val accessHistory =
            listOf(
                createAccessHistory(
                    interactorPackageName = INTERACTOR_NAME_1,
                    targetPackageName = TARGET_NAME_1,
                    interactionUri = INTERACTION_URI_1,
                    accessTime = now.minusHours(4).toInstant().toEpochMilli(),
                ),
                createAccessHistory(
                    interactorPackageName = INTERACTOR_NAME_1,
                    targetPackageName = TARGET_NAME_2,
                    interactionUri = INTERACTION_URI_2,
                    accessTime = now.minusHours(1).toInstant().toEpochMilli(),
                ),
                createAccessHistory(
                    interactorPackageName = INTERACTOR_NAME_1,
                    targetPackageName = TARGET_NAME_3,
                    interactionUri = INTERACTION_URI_3,
                    accessTime = now.minusHours(2).toInstant().toEpochMilli(),
                ),
            )
        val appInteractionRepository = FakeAppInteractionRepository(accessHistory)
        val packageRepository = FakePackageRepository()
        useCase = GetInteractorUsageDetailsUseCase(appInteractionRepository, packageRepository)

        val result = useCase(mockContext, INTERACTOR_NAME_1, userHandle)
        val past24Hours = result[KEY_PAST_24_HOURS]!!

        assertWithMessage("Should contain exactly 3 items for the 3 distinct packages")
            .that(past24Hours.size)
            .isEqualTo(3)

        assertWithMessage("Index 0 should be the newest access (TARGET 2)")
            .that(past24Hours[0].targetPackageName)
            .isEqualTo(TARGET_NAME_2)
        assertWithMessage("Index 1 should be the middle access (TARGET 3)")
            .that(past24Hours[1].targetPackageName)
            .isEqualTo(TARGET_NAME_3)
        assertWithMessage("Index 2 should be the oldest access (TARGET 1)")
            .that(past24Hours[2].targetPackageName)
            .isEqualTo(TARGET_NAME_1)
    }

    @Test
    @RequiresFlagsEnabled(
        Flags.FLAG_PRIVACY_DASHBOARD_AGENT_ACTIVITY_ENABLED,
        FLAG_ENABLE_APP_INTERACTION_API,
    )
    fun getInteractorUsages_past7DaysKeepsLastAccessPerDayPerPackage() = runTest {
        assumeFalse(isTv() || isWatch())

        val twoDaysAgoBase = now.minusDays(2).truncatedTo(ChronoUnit.DAYS)
        val twoDaysAgoOlder = twoDaysAgoBase.plusHours(10).toInstant().toEpochMilli() // 10:00 AM
        val twoDaysAgoNewer = twoDaysAgoBase.plusHours(14).toInstant().toEpochMilli() // 2:00 PM

        val fourDaysAgoBase = now.minusDays(4).truncatedTo(ChronoUnit.DAYS)
        val fourDaysAgoOlder = fourDaysAgoBase.plusHours(10).toInstant().toEpochMilli() // 10:00 AM
        val fourDaysAgoNewer = fourDaysAgoBase.plusHours(14).toInstant().toEpochMilli() // 2:00 PM

        val accessHistory =
            listOf(
                createAccessHistory(
                    interactorPackageName = INTERACTOR_NAME_1,
                    targetPackageName = TARGET_NAME_1,
                    interactionUri = INTERACTION_URI_1,
                    accessTime = twoDaysAgoOlder,
                ),
                createAccessHistory(
                    interactorPackageName = INTERACTOR_NAME_1,
                    targetPackageName = TARGET_NAME_1,
                    interactionUri = INTERACTION_URI_1,
                    accessTime = twoDaysAgoNewer,
                ),
                createAccessHistory(
                    interactorPackageName = INTERACTOR_NAME_1,
                    targetPackageName = TARGET_NAME_1,
                    interactionUri = INTERACTION_URI_1,
                    accessTime = fourDaysAgoOlder,
                ),
                createAccessHistory(
                    interactorPackageName = INTERACTOR_NAME_1,
                    targetPackageName = TARGET_NAME_1,
                    interactionUri = INTERACTION_URI_1,
                    accessTime = fourDaysAgoNewer,
                ),
            )
        val appInteractionRepository = FakeAppInteractionRepository(accessHistory)
        val packageRepository = FakePackageRepository()
        useCase = GetInteractorUsageDetailsUseCase(appInteractionRepository, packageRepository)

        val result = useCase(mockContext, INTERACTOR_NAME_1, userHandle)
        val past7Days = result[KEY_PAST_7_DAYS]!!

        assertWithMessage("Should keep exactly 1 access per distinct day (total 2)")
            .that(past7Days.size)
            .isEqualTo(2)

        assertWithMessage("First item should be the newest access from 2 days ago")
            .that(past7Days[0].lastAccessTime)
            .isEqualTo(twoDaysAgoNewer)
        assertWithMessage("Second item should be the newest access from 4 days ago")
            .that(past7Days[1].lastAccessTime)
            .isEqualTo(fourDaysAgoNewer)
    }

    @Test
    @RequiresFlagsEnabled(
        Flags.FLAG_PRIVACY_DASHBOARD_AGENT_ACTIVITY_ENABLED,
        FLAG_ENABLE_APP_INTERACTION_API,
    )
    fun getInteractorUsages_deviceAssistanceAccessesAreGrouped() = runTest {
        assumeFalse(isTv() || isWatch())

        val accessHistory =
            listOf(
                // Interactor 1: 1 normal app interaction access, 2 device assistance accesses in
                // last 24 hours
                createAccessHistory(
                    interactorPackageName = INTERACTOR_NAME_1,
                    targetPackageName = TARGET_NAME_1,
                    interactionUri = INTERACTION_URI_1,
                    accessTime = now.minusHours(1).toInstant().toEpochMilli(),
                ),
                createAccessHistory(
                    interactorPackageName = INTERACTOR_NAME_1,
                    targetPackageName = TARGET_NAME_2,
                    interactionUri = INTERACTION_URI_2,
                    accessTime = now.minusHours(2).toInstant().toEpochMilli(),
                ),
                createAccessHistory(
                    interactorPackageName = INTERACTOR_NAME_1,
                    targetPackageName = TARGET_NAME_3,
                    interactionUri = INTERACTION_URI_3,
                    accessTime = now.minusHours(3).toInstant().toEpochMilli(),
                ),
            )
        val deviceAssistancePackageNames = listOf(TARGET_NAME_2, TARGET_NAME_3)
        val appInteractionRepository =
            FakeAppInteractionRepository(accessHistory, deviceAssistancePackageNames)
        val packageRepository = FakePackageRepository()
        useCase = GetInteractorUsageDetailsUseCase(appInteractionRepository, packageRepository)

        val result = useCase(mockContext, INTERACTOR_NAME_1, userHandle)
        val past24Hours = result[KEY_PAST_24_HOURS]!!
        val past7Days = result[KEY_PAST_7_DAYS]!!

        assertWithMessage("Interactor 1 should have 2 accesses in the past 24 hours")
            .that(past24Hours.size)
            .isEqualTo(2)
        assertWithMessage("Interactor 1 should have 2 accesses in the past 7 days")
            .that(past7Days.size)
            .isEqualTo(2)

        past7Days.forEach { accessHistory ->
            assertWithMessage(
                    "target3 is a device assistance target app and should be grouped with the other" +
                        " device assistance target app target2, but instead found: $accessHistory"
                )
                .that(accessHistory.targetPackageName)
                .isNotEqualTo(TARGET_NAME_3)
        }
    }

    @Test
    @RequiresFlagsDisabled(Flags.FLAG_PRIVACY_DASHBOARD_AGENT_ACTIVITY_ENABLED)
    fun getInteractorUsages_flagOff_emptyResult() = runTest {
        assumeFalse(isTv() || isWatch())

        val accessHistory =
            listOf(
                createAccessHistory(
                    interactorPackageName = INTERACTOR_NAME_1,
                    targetPackageName = TARGET_NAME_1,
                    interactionUri = INTERACTION_URI_1,
                    accessTime = now.minusHours(1).toInstant().toEpochMilli(),
                )
            )
        val appInteractionRepository = FakeAppInteractionRepository(accessHistory)
        val packageRepository = FakePackageRepository()
        useCase = GetInteractorUsageDetailsUseCase(appInteractionRepository, packageRepository)

        val result = useCase(mockContext, INTERACTOR_NAME_1, userHandle)

        assertWithMessage("Result should be empty when the feature flag is off")
            .that(result)
            .isEmpty()
    }

    private fun createAccessHistory(
        interactorPackageName: String,
        targetPackageName: String,
        interactionUri: String?,
        accessTime: Long,
    ) =
        AccessHistory(
            interactorPackageName,
            targetPackageName,
            null,
            null,
            interactionUri,
            accessTime,
        )

    private fun isTv(): Boolean =
        instrumentationContext.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)

    private fun isWatch(): Boolean =
        instrumentationContext.packageManager.hasSystemFeature(PackageManager.FEATURE_WATCH)

    companion object {
        const val INTERACTOR_NAME_1 = "interactor1"
        const val INTERACTOR_NAME_2 = "interactor2"
        const val INTERACTOR_NAME_3 = "interactor3"
        const val TARGET_NAME_1 = "target1"
        const val TARGET_NAME_2 = "target2"
        const val TARGET_NAME_3 = "target3"
        const val INTERACTION_URI_1 = "uri1"
        const val INTERACTION_URI_2 = "uri2"
        const val INTERACTION_URI_3 = "uri3"

        const val FLAG_ENABLE_APP_INTERACTION_API =
            "com.android.permissioncontroller.jarjar.${android.app.appfunctions.flags.Flags.FLAG_ENABLE_APP_INTERACTION_API}"
    }
}
