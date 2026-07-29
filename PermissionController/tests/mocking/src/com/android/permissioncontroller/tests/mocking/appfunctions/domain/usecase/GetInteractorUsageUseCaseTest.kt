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
package com.android.permissioncontroller.tests.mocking.appfunctions.domain.usecase

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.UserHandle
import android.platform.test.annotations.RequiresFlagsDisabled
import android.platform.test.annotations.RequiresFlagsEnabled
import android.platform.test.flag.junit.CheckFlagsRule
import android.platform.test.flag.junit.DeviceFlagsValueProvider
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import com.android.permissioncontroller.appinteraction.domain.model.AccessHistory
import com.android.permissioncontroller.appinteraction.domain.model.v31.InteractorActivityItem
import com.android.permissioncontroller.appinteraction.domain.usecase.GetInteractorUsageUseCaseImpl
import com.android.permissioncontroller.appinteraction.domain.usecase.v31.GetInteractorUsageUseCase
import com.android.permissioncontroller.flags.Flags
import com.android.permissioncontroller.tests.mocking.appinteraction.data.repository.FakeAppInteractionRepository
import com.android.permissioncontroller.tests.mocking.pm.data.repository.FakePackageRepository
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.test.runTest
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mock
import org.mockito.Mockito.`when` as whenever
import org.mockito.MockitoAnnotations

/** Unit tests for [GetInteractorUsageUseCaseImpl]. */
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.BAKLAVA)
class GetInteractorUsageUseCaseTest {
    @get:Rule val checkFlagsRule: CheckFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule()
    @Mock private lateinit var mockContext: Context
    @Mock private lateinit var packageManager: PackageManager

    private lateinit var useCase: GetInteractorUsageUseCase

    @Before
    fun setUp() {
        MockitoAnnotations.initMocks(this)
        whenever(mockContext.packageManager).thenReturn(packageManager)
        whenever(packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)).thenReturn(false)
        whenever(packageManager.hasSystemFeature(PackageManager.FEATURE_WATCH)).thenReturn(false)
    }

    @Test
    @RequiresFlagsEnabled(
        Flags.FLAG_PRIVACY_DASHBOARD_AGENT_ACTIVITY_ENABLED,
        FLAG_ENABLE_APP_INTERACTION_API,
    )
    fun getInteractorUsages_success() = runTest {
        assumeTrue(
            "Skipping: Feature not supported on Auto when flag is disabled",
            !isAutomotive() || Flags.automotivePrivacyDashboardAgentActivityEnabled(),
        )
        val now = System.currentTimeMillis()
        val accessHistory =
            listOf(
                // Interactor 1: 1 access in last 24 hours, 2 in last 7 days
                createAccessHistory(
                    interactorPackageName = INTERACTOR_NAME_1,
                    targetPackageName = TARGET_NAME_1,
                    accessTime = now - TimeUnit.HOURS.toMillis(1),
                ),
                createAccessHistory(
                    interactorPackageName = INTERACTOR_NAME_1,
                    targetPackageName = TARGET_NAME_2,
                    accessTime = now - TimeUnit.DAYS.toMillis(3),
                ),
                // Interactor 2: 0 accesses in last 24 hours, 1 in last 7 days
                createAccessHistory(
                    interactorPackageName = INTERACTOR_NAME_2,
                    targetPackageName = TARGET_NAME_1,
                    accessTime = now - TimeUnit.DAYS.toMillis(3),
                ),
                // Interactor 3: 0 accesses in last 24 hours, 0 in last 7 days
                createAccessHistory(
                    interactorPackageName = INTERACTOR_NAME_3,
                    targetPackageName = TARGET_NAME_1,
                    accessTime = now - TimeUnit.DAYS.toMillis(8),
                ),
            )

        val interactors = listOf(INTERACTOR_NAME_1)
        val appInteractionRepository = FakeAppInteractionRepository(accessHistory)
        val packageRepository = FakePackageRepository(interactors = interactors)
        useCase = GetInteractorUsageUseCaseImpl(appInteractionRepository, packageRepository)

        val result = useCase(mockContext)
        assertThat(result)
            .containsExactly(
                InteractorActivityItem(INTERACTOR_NAME_1, USER_0, 1, 2),
                InteractorActivityItem(INTERACTOR_NAME_2, USER_0, 0, 1),
                InteractorActivityItem(INTERACTOR_NAME_3, USER_0, 0, 0),
            )
    }

    @Test
    @RequiresFlagsEnabled(
        Flags.FLAG_PRIVACY_DASHBOARD_AGENT_ACTIVITY_ENABLED,
        FLAG_ENABLE_APP_INTERACTION_API,
    )
    fun getInteractorUsages_resultIsDistinct() = runTest {
        assumeTrue(
            "Skipping: Feature not supported on Auto when flag is disabled",
            !isAutomotive() || Flags.automotivePrivacyDashboardAgentActivityEnabled(),
        )
        val now = System.currentTimeMillis()
        val accessHistory =
            listOf(
                // Interactor 1: 2 accesses in last 24 hours, 2 in last 7 days
                createAccessHistory(
                    interactorPackageName = INTERACTOR_NAME_1,
                    targetPackageName = TARGET_NAME_1,
                    accessTime = now - TimeUnit.HOURS.toMillis(1),
                ),
                createAccessHistory(
                    interactorPackageName = INTERACTOR_NAME_1,
                    targetPackageName = TARGET_NAME_2,
                    accessTime = now - TimeUnit.HOURS.toMillis(2),
                ),
                createAccessHistory(
                    interactorPackageName = INTERACTOR_NAME_1,
                    targetPackageName = TARGET_NAME_2,
                    accessTime = now - TimeUnit.HOURS.toMillis(3),
                ),
            )
        val interactors = listOf(INTERACTOR_NAME_1)
        val appInteractionRepository = FakeAppInteractionRepository(accessHistory)
        val packageRepository = FakePackageRepository(interactors = interactors)
        useCase = GetInteractorUsageUseCaseImpl(appInteractionRepository, packageRepository)

        val result = useCase(mockContext)
        assertThat(result).containsExactly(InteractorActivityItem(INTERACTOR_NAME_1, USER_0, 2, 2))
    }

    @Test
    @RequiresFlagsEnabled(
        Flags.FLAG_PRIVACY_DASHBOARD_AGENT_ACTIVITY_ENABLED,
        FLAG_ENABLE_APP_INTERACTION_API,
    )
    fun getInteractorUsages_deviceAssistanceAccessesAreGrouped() = runTest {
        assumeTrue(
            "Skipping: Feature not supported on Auto when flag is disabled",
            !isAutomotive() || Flags.automotivePrivacyDashboardAgentActivityEnabled(),
        )
        val now = System.currentTimeMillis()
        val accessHistory =
            listOf(
                // Interactor 1: 1 normal app function access, 2 device assistance accesses in last
                // 24
                // hours
                createAccessHistory(
                    interactorPackageName = INTERACTOR_NAME_1,
                    targetPackageName = TARGET_NAME_1,
                    accessTime = now - TimeUnit.HOURS.toMillis(1),
                ),
                createAccessHistory(
                    interactorPackageName = INTERACTOR_NAME_1,
                    targetPackageName = TARGET_NAME_2,
                    accessTime = now - TimeUnit.HOURS.toMillis(2),
                ),
                createAccessHistory(
                    interactorPackageName = INTERACTOR_NAME_1,
                    targetPackageName = TARGET_NAME_3,
                    accessTime = now - TimeUnit.HOURS.toMillis(3),
                ),
            )
        val interactors = listOf(INTERACTOR_NAME_1)
        val deviceAssistancePackageNames = listOf(TARGET_NAME_2, TARGET_NAME_3)
        val appInteractionRepository =
            FakeAppInteractionRepository(accessHistory, deviceAssistancePackageNames)
        val packageRepository = FakePackageRepository(interactors = interactors)
        useCase = GetInteractorUsageUseCaseImpl(appInteractionRepository, packageRepository)

        val result = useCase(mockContext)
        assertThat(result).containsExactly(InteractorActivityItem(INTERACTOR_NAME_1, USER_0, 2, 2))
    }

    @Test
    @RequiresFlagsDisabled(Flags.FLAG_PRIVACY_DASHBOARD_AGENT_ACTIVITY_ENABLED)
    fun getInteractorUsages_flagOff_emptyResult() = runTest {
        assumeTrue(
            "Skipping: skip test if feature is enabled and on automotive",
            !isAutomotive() || !Flags.automotivePrivacyDashboardAgentActivityEnabled(),
        )
        val now = System.currentTimeMillis()
        val accessHistory =
            listOf(
                // Interactor 1: 1 accesses in last 24 hours, 1 in last 7 days
                createAccessHistory(
                    interactorPackageName = INTERACTOR_NAME_1,
                    targetPackageName = TARGET_NAME_1,
                    accessTime = now - TimeUnit.HOURS.toMillis(1),
                )
            )
        val interactors = listOf(INTERACTOR_NAME_1)
        val appInteractionRepository = FakeAppInteractionRepository(accessHistory)
        val packageRepository = FakePackageRepository(interactors = interactors)
        useCase = GetInteractorUsageUseCaseImpl(appInteractionRepository, packageRepository)

        val result = useCase(mockContext)
        assertThat(result).hasSize(0)
    }

    @Test
    @RequiresFlagsEnabled(
        Flags.FLAG_PRIVACY_DASHBOARD_AGENT_ACTIVITY_ENABLED,
        FLAG_ENABLE_APP_INTERACTION_API,
    )
    fun getInteractorUsages_shellInteractorWithNoActivity_isExcluded() = runTest {
        assumeTrue(
            "Skipping: Feature not supported on Auto when flag is disabled",
            !isAutomotive() || Flags.automotivePrivacyDashboardAgentActivityEnabled(),
        )
        val now = System.currentTimeMillis()
        val accessHistory =
            listOf(
                createAccessHistory(
                    interactorPackageName = INTERACTOR_NAME_1,
                    targetPackageName = TARGET_NAME_1,
                    accessTime = now - TimeUnit.HOURS.toMillis(1),
                )
            )
        // com.android.shell holds the permission but has no access history
        val interactors = listOf(INTERACTOR_NAME_1, SHELL_PACKAGE_NAME)
        val appInteractionRepository = FakeAppInteractionRepository(accessHistory)
        val packageRepository = FakePackageRepository(interactors = interactors)
        useCase = GetInteractorUsageUseCaseImpl(appInteractionRepository, packageRepository)

        val result = useCase(mockContext)

        // Verify that the normal interactor is present, but the shell interactor is excluded
        // because it has
        // no activity.
        assertThat(result).containsExactly(InteractorActivityItem(INTERACTOR_NAME_1, USER_0, 1, 1))
    }

    @Test
    @RequiresFlagsEnabled(
        Flags.FLAG_PRIVACY_DASHBOARD_AGENT_ACTIVITY_ENABLED,
        FLAG_ENABLE_APP_INTERACTION_API,
    )
    fun getInteractorUsages_shellInteractorWithActivity_isIncluded() = runTest {
        assumeTrue(
            "Skipping: Feature not supported on Auto when flag is disabled",
            !isAutomotive() || Flags.automotivePrivacyDashboardAgentActivityEnabled(),
        )
        val now = System.currentTimeMillis()
        val accessHistory =
            listOf(
                createAccessHistory(
                    interactorPackageName = INTERACTOR_NAME_1,
                    targetPackageName = TARGET_NAME_1,
                    accessTime = now - TimeUnit.HOURS.toMillis(1),
                ),
                // com.android.shell has access history
                createAccessHistory(
                    interactorPackageName = SHELL_PACKAGE_NAME,
                    targetPackageName = TARGET_NAME_2,
                    accessTime = now - TimeUnit.HOURS.toMillis(2),
                ),
            )
        // Both interactors hold the permission
        val interactors = listOf(INTERACTOR_NAME_1, SHELL_PACKAGE_NAME)
        val appInteractionRepository = FakeAppInteractionRepository(accessHistory)
        val packageRepository = FakePackageRepository(interactors = interactors)
        useCase = GetInteractorUsageUseCaseImpl(appInteractionRepository, packageRepository)

        val result = useCase(mockContext)

        // Verify that both interactors are present in the result, including shell.
        assertThat(result)
            .containsExactly(
                InteractorActivityItem(INTERACTOR_NAME_1, USER_0, 1, 1),
                InteractorActivityItem(SHELL_PACKAGE_NAME, USER_0, 1, 1),
            )
    }

    private fun createAccessHistory(
        interactorPackageName: String,
        targetPackageName: String,
        accessTime: Long,
    ) = AccessHistory(interactorPackageName, targetPackageName, null, null, null, accessTime)

    private fun isAutomotive(): Boolean {
        val testContext: Context = ApplicationProvider.getApplicationContext()
        return testContext.packageManager.hasSystemFeature(PackageManager.FEATURE_AUTOMOTIVE)
    }

    companion object {
        const val INTERACTOR_NAME_1 = "interactor1"
        const val INTERACTOR_NAME_2 = "interactor2"
        const val INTERACTOR_NAME_3 = "interactor3"
        const val SHELL_PACKAGE_NAME = "com.android.shell"
        const val TARGET_NAME_1 = "target1"
        const val TARGET_NAME_2 = "target2"
        const val TARGET_NAME_3 = "target3"
        const val USER_ID_0 = 0
        val USER_0 = UserHandle.of(USER_ID_0)

        const val FLAG_ENABLE_APP_INTERACTION_API =
            "com.android.permissioncontroller.jarjar.${android.app.appfunctions.flags.Flags.FLAG_ENABLE_APP_INTERACTION_API}"
    }
}
