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

package com.android.permissioncontroller.tests.mocking.hibernation

import android.Manifest
import android.app.ActivityManager
import android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_CACHED
import android.app.usage.UsageStats
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Process
import android.os.UserHandle
import androidx.preference.PreferenceManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.android.dx.mockito.inline.extended.ExtendedMockito.doReturn
import com.android.dx.mockito.inline.extended.ExtendedMockito.mockitoSession
import com.android.permissioncontroller.device.data.repository.v31.DevicePolicyRepository
import com.android.permissioncontroller.hibernation.GetHibernationExemptionsUseCase
import com.android.permissioncontroller.hibernation.GetUnusedAppsUseCaseImpl
import com.android.permissioncontroller.permission.data.repository.v31.ActivityRepository
import com.android.permissioncontroller.pm.data.model.v31.PackageInfoModel
import com.android.permissioncontroller.pm.data.repository.v31.PackageRepository
import com.android.permissioncontroller.tests.mocking.device.data.repository.FakeDevicePolicyRepository
import com.android.permissioncontroller.tests.mocking.permission.data.repository.FakePermissionRepository
import com.android.permissioncontroller.tests.mocking.permission.data.repository.FakeUsageStatsRepository
import com.android.permissioncontroller.tests.mocking.pm.data.repository.FakePackageRepository
import com.android.permissioncontroller.tests.mocking.user.data.repository.FakeUserRepository
import com.android.permissioncontroller.user.data.repository.v31.UserRepository
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mock
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when` as whenever
import org.mockito.MockitoAnnotations
import org.mockito.MockitoSession

@RunWith(AndroidJUnit4::class)
class GetUnusedAppsUseCaseImplTest {
    @Mock private lateinit var context: Context
    @Mock private lateinit var pm: PackageManager
    @Mock private lateinit var sharedPrefs: SharedPreferences

    private val fakeActivityRepository = FakeActivityRepository()

    private val currentUser = Process.myUserHandle()
    private val testPackageName = "com.test.unused.app"
    private val testUid = 12345

    private val fakeUserRepository =
        FakeUserRepository(
            currentUserProfiles = listOf(currentUser.identifier),
            unlockedUsers = setOf(currentUser),
        )
    private val fakeDevicePolicyRepository =
        FakeDevicePolicyRepository(deviceManaged = false, financedDevice = false)
    private val fakeUsageStatsRepository = FakeUsageStatsRepository()
    private val defaultFakePackageRepository = FakePackageRepository()
    private val fakeExemptionUseCase = FakeGetHibernationExemptionsUseCase()
    private val fakePermissionRepository = FakePermissionRepository()

    private var mockitoSession: MockitoSession? = null

    @Before
    fun setup() {
        MockitoAnnotations.initMocks(this)

        mockitoSession =
            mockitoSession()
                .mockStatic(PreferenceManager::class.java)
                .mockStatic(
                    Class.forName(
                        "com.android.permissioncontroller.hibernation.HibernationPolicyKt"
                    )
                )
                .startMocking()

        // Default package importance to CACHED (not running/exempt)
        fakeActivityRepository.packageImportances[testPackageName to currentUser] =
            IMPORTANCE_CACHED
    }

    @After
    fun tearDown() {
        mockitoSession?.finishMocking()
    }

    // --- Test Cases ---

    // 1. Device Management

    @Test
    fun invoke_deviceManagedAndNotFinanced_skipHibernation() = runTest {
        val fakeDevicePolicyRepository =
            FakeDevicePolicyRepository(deviceManaged = true, financedDevice = false)
        val fakePackageRepository = setupAppUsage(testPackageName, installTime = 1000L)
        val useCase =
            createUseCase(
                packageRepository = fakePackageRepository,
                devicePolicyRepository = fakeDevicePolicyRepository,
            )

        val result = useCase(context)

        assertWithMessage("Should return empty map for managed device even if unused apps exist")
            .that(result)
            .isEmpty()
    }

    @Test
    fun invoke_deviceManagedButFinanced_doesNotSkip() = runTest {
        setupDefaultPrefsAndPolicies()
        val fakeDevicePolicyRepository =
            FakeDevicePolicyRepository(deviceManaged = true, financedDevice = true)
        val fakePackageRepository = setupAppUsage(testPackageName, lastTimeVisible = 1000L)
        val useCase =
            createUseCase(
                packageRepository = fakePackageRepository,
                devicePolicyRepository = fakeDevicePolicyRepository,
            )

        val result = useCase(context)

        assertWithMessage("Should not skip for financed device")
            .that(result)
            .containsKey(currentUser)
        assertThat(result[currentUser]?.firstOrNull()?.packageName).isEqualTo(testPackageName)
    }

    // 2. User Filtering

    @Test
    fun invoke_invalidUserStates_areFilteredOut() = runTest {
        setupDefaultPrefsAndPolicies()
        val lockedUser = UserHandle.of(11)
        val disabledUser = UserHandle.of(12)
        val fakeUserRepository =
            FakeUserRepository(
                currentUserProfiles = listOf(lockedUser.identifier, disabledUser.identifier),
                unlockedUsers = emptySet(),
                enabledUsers = setOf(lockedUser),
            )
        val useCase = createUseCase(userRepository = fakeUserRepository)

        val result = useCase(context)

        assertWithMessage("Should filter out both locked and disabled users").that(result).isEmpty()
    }

    @Test
    fun invoke_multipleUsers_onlyActiveUsersProcessed() = runTest {
        setupDefaultPrefsAndPolicies()
        val workUser = UserHandle.of(10)
        val fakeUserRepository =
            FakeUserRepository(
                currentUserProfiles = listOf(currentUser.identifier, workUser.identifier),
                unlockedUsers = setOf(currentUser, workUser),
                enabledUsers = setOf(currentUser, workUser),
                managedProfiles = setOf(workUser),
            )

        val pkg1 = getMockPackageInfoModel(testPackageName, uid = testUid)
        val workPackageName = "com.work.app"
        val workUid = 54321
        val pkg2 = getMockPackageInfoModel(workPackageName, uid = workUid)

        val fakePackageRepository =
            FakePackageRepository(
                packages = mapOf(testPackageName to pkg1, workPackageName to pkg2)
            )
        val useCase =
            createUseCase(
                packageRepository = fakePackageRepository,
                userRepository = fakeUserRepository,
            )

        val stats1 = mockUsageStats(testPackageName, lastTimeVisible = 1000L)
        fakeUsageStatsRepository.setUsageStats(currentUser, listOf(stats1))

        val stats2 = mockUsageStats(workPackageName, lastTimeVisible = 1000L)
        fakeUsageStatsRepository.setUsageStats(workUser, listOf(stats2))

        val result = useCase(context)

        assertWithMessage("Should contain current user").that(result).containsKey(currentUser)
        assertWithMessage("Should NOT contain work user").that(result).doesNotContainKey(workUser)
        assertThat(result[currentUser]?.firstOrNull()?.packageName).isEqualTo(testPackageName)
    }

    // 3. Unused App Identification (Usage Stats)

    @Test
    fun invoke_appVisibleRecently_isNotUnused() = runTest {
        setupDefaultPrefsAndPolicies()
        val fakePackageRepository =
            setupAppUsage(testPackageName, lastTimeVisible = System.currentTimeMillis())
        val useCase = createUseCase(packageRepository = fakePackageRepository)

        assertWithMessage("App visible recently should not be unused")
            .that(useCase(context)[currentUser])
            .isEmpty()
    }

    @Test
    fun invoke_appComponentUsedRecently_isNotUnused() = runTest {
        setupDefaultPrefsAndPolicies()
        val fakePackageRepository =
            setupAppUsage(
                testPackageName,
                lastTimeVisible = 1000L,
                lastTimeAnyComponentUsed = System.currentTimeMillis(),
            )
        val useCase = createUseCase(packageRepository = fakePackageRepository)

        assertWithMessage("App component used recently should not be unused")
            .that(useCase(context)[currentUser])
            .isEmpty()
    }

    // 4. Unused App Identification (Install & Tracking Time)

    @Test
    fun invoke_appInstalledRecently_isNotUnused() = runTest {
        setupDefaultPrefsAndPolicies()
        val fakePackageRepository =
            setupAppUsage(
                testPackageName,
                lastTimeVisible = 1000L,
                installTime = System.currentTimeMillis() - 24 * 60 * 60 * 1000,
            )
        val useCase = createUseCase(packageRepository = fakePackageRepository)

        val result = useCase(context)

        assertWithMessage("Recently installed app should not be unused")
            .that(result[currentUser])
            .isEmpty()
    }

    @Test
    fun invoke_trackingStartedRecently_isNotUnused() = runTest {
        val recentTrackingStart = System.currentTimeMillis() - 24 * 60 * 60 * 1000
        setupDefaultPrefsAndPolicies(trackingStartTime = recentTrackingStart)
        val fakePackageRepository = setupAppUsage(testPackageName, lastTimeVisible = 1000L)
        val useCase = createUseCase(packageRepository = fakePackageRepository)

        val result = useCase(context)

        assertWithMessage("Should not be unused if tracking started recently")
            .that(result[currentUser])
            .isEmpty()
    }

    // 5. Cross-Profile

    @Test
    fun invoke_appUsedInOtherProfileWithCrossProfilePermission_isExempted() = runTest {
        setupDefaultPrefsAndPolicies()
        val workUser = UserHandle.of(10)
        val fakeUserRepository =
            FakeUserRepository(
                currentUserProfiles = listOf(currentUser.identifier, workUser.identifier),
                unlockedUsers = setOf(currentUser, workUser),
                enabledUsers = setOf(currentUser, workUser),
            )
        val fakePackageRepository = setupAppUsage(testPackageName, lastTimeVisible = 1000L)
        val useCase =
            createUseCase(
                packageRepository = fakePackageRepository,
                userRepository = fakeUserRepository,
            )

        fakePermissionRepository.grantPermission(
            testUid,
            Manifest.permission.INTERACT_ACROSS_PROFILES,
        )

        val workUsage =
            mockUsageStats(testPackageName, lastTimeVisible = System.currentTimeMillis())
        fakeUsageStatsRepository.setUsageStats(workUser, listOf(workUsage))

        val result = useCase(context)

        assertWithMessage("Should be exempted due to cross-profile usage")
            .that(result[currentUser])
            .isEmpty()
    }

    @Test
    fun invoke_appUsedInOtherProfileWithoutCrossProfilePermission_isNotExempted() = runTest {
        setupDefaultPrefsAndPolicies()
        val workUser = UserHandle.of(10)
        val fakeUserRepository =
            FakeUserRepository(
                currentUserProfiles = listOf(currentUser.identifier, workUser.identifier),
                unlockedUsers = setOf(currentUser, workUser),
                enabledUsers = setOf(currentUser, workUser),
            )
        val fakePackageRepository = setupAppUsage(testPackageName, lastTimeVisible = 1000L)
        val useCase =
            createUseCase(
                packageRepository = fakePackageRepository,
                userRepository = fakeUserRepository,
            )

        fakePermissionRepository.revokePermission(
            testUid,
            Manifest.permission.INTERACT_ACROSS_PROFILES,
        )

        val workUsage =
            mockUsageStats(testPackageName, lastTimeVisible = System.currentTimeMillis())
        fakeUsageStatsRepository.setUsageStats(workUser, listOf(workUsage))

        val result = useCase(context)

        assertWithMessage("Should not be exempted as it lacks cross-profile permission")
            .that(result)
            .containsKey(currentUser)
        assertThat(result[currentUser]?.firstOrNull()?.packageName).isEqualTo(testPackageName)
    }

    @Test
    fun invoke_appIsRunningCantSaveState_isSkipped() = runTest {
        setupDefaultPrefsAndPolicies()
        val fakePackageRepository = setupAppUsage(testPackageName, lastTimeVisible = 1000L)

        // Set importance to IMPORTANCE_CANT_SAVE_STATE
        fakeActivityRepository.packageImportances[testPackageName to currentUser] =
            ActivityManager.RunningAppProcessInfo.IMPORTANCE_CANT_SAVE_STATE

        val useCase = createUseCase(packageRepository = fakePackageRepository)
        val result = useCase(context)

        assertWithMessage("App with importance <= IMPORTANCE_CANT_SAVE_STATE should be skipped")
            .that(result[currentUser])
            .isEmpty()
    }

    @Test
    fun invoke_emptyUsageStats_appIsUnusedBasedOnInstallTime() = runTest {
        setupDefaultPrefsAndPolicies()
        val installTime = System.currentTimeMillis() - 100L * 24 * 60 * 60 * 1000
        val fakePackageRepository = setupAppUsage(testPackageName, installTime = installTime)

        // Return empty from usage stats
        fakeUsageStatsRepository.setUsageStats(currentUser, emptyList())

        val useCase = createUseCase(packageRepository = fakePackageRepository)
        val result = useCase(context)

        assertWithMessage(
                "App should be identified as unused based on install time when usage stats are empty"
            )
            .that(result[currentUser]?.firstOrNull()?.packageName)
            .isEqualTo(testPackageName)
    }

    @Test
    fun invoke_appIsExemptedByUseCase_isFilteredOut() = runTest {
        setupDefaultPrefsAndPolicies()
        val fakePackageRepository = setupAppUsage(testPackageName, lastTimeVisible = 1000L)

        fakeExemptionUseCase.exemptedPackages.add(testPackageName)

        val useCase = createUseCase(packageRepository = fakePackageRepository)
        val result = useCase(context)

        assertWithMessage("App exempted by the exemption use case should be filtered out")
            .that(result[currentUser])
            .isEmpty()
    }

    private fun setupDefaultPrefsAndPolicies(
        trackingStartTime: Long = 1L,
        unusedThresholdMs: Long = UNUSED_THRESHOLD,
        isSystemExemptEnabled: Boolean = true,
    ) {
        whenever(PreferenceManager.getDefaultSharedPreferences(context)).thenReturn(sharedPrefs)
        whenever(sharedPrefs.getLong("first_boot_time", -1L)).thenReturn(1L)

        doReturn(unusedThresholdMs).`when` {
            com.android.permissioncontroller.hibernation.getUnusedThresholdMs()
        }
        doReturn(trackingStartTime).`when` {
            com.android.permissioncontroller.hibernation.getStartTimeOfUnusedAppTracking(
                sharedPrefs
            )
        }
        doReturn(isSystemExemptEnabled).`when` {
            com.android.permissioncontroller.hibernation.isSystemExemptFromHibernationEnabled()
        }
    }

    private fun TestScope.createUseCase(
        packageRepository: PackageRepository = defaultFakePackageRepository,
        userRepository: UserRepository = fakeUserRepository,
        devicePolicyRepository: DevicePolicyRepository = fakeDevicePolicyRepository,
        activityRepository: ActivityRepository = fakeActivityRepository,
        exemptionUseCase: GetHibernationExemptionsUseCase = fakeExemptionUseCase,
        permissionRepository: FakePermissionRepository = fakePermissionRepository,
    ): GetUnusedAppsUseCaseImpl {
        return GetUnusedAppsUseCaseImpl(
            packageRepository = packageRepository,
            usageStatsRepository = fakeUsageStatsRepository,
            userRepository = userRepository,
            devicePolicyRepository = devicePolicyRepository,
            activityRepository = activityRepository,
            exemptionUseCase = exemptionUseCase,
            permissionRepository = permissionRepository,
            defaultDispatcher = UnconfinedTestDispatcher(testScheduler),
        )
    }

    private fun getMockPackageInfoModel(
        pkgName: String,
        uid: Int = testUid,
        firstInstallTime: Long = 0L,
        applicationFlags: Int = 0,
    ): PackageInfoModel {
        return PackageInfoModel(
            packageName = pkgName,
            uid = uid,
            firstInstallTime = firstInstallTime,
            targetSdkVersion = 33,
            requestedPermissions = emptyList(),
            requestedPermissionsFlags = emptyList(),
            applicationFlags = applicationFlags,
        )
    }

    private suspend fun setupAppUsage(
        packageName: String = testPackageName,
        user: UserHandle = currentUser,
        lastTimeVisible: Long = 0L,
        lastTimeAnyComponentUsed: Long = 0L,
        installTime: Long = 0L,
        targetSdk: Int = 33,
        uid: Int = testUid,
        applicationFlags: Int = 0,
    ): FakePackageRepository {
        val pkg =
            getMockPackageInfoModel(
                    packageName,
                    uid = uid,
                    firstInstallTime = installTime,
                    applicationFlags = applicationFlags,
                )
                .copy(targetSdkVersion = targetSdk)

        val packageRepository = FakePackageRepository(packages = mapOf(packageName to pkg))

        val stats = mockUsageStats(packageName, lastTimeVisible, lastTimeAnyComponentUsed)
        fakeUsageStatsRepository.setUsageStats(user, listOf(stats))

        return packageRepository
    }

    private fun mockUsageStats(
        packageName: String,
        lastTimeVisible: Long = 0L,
        lastTimeAnyComponentUsed: Long = 0L,
    ): UsageStats {
        val stats = mock(UsageStats::class.java)
        whenever(stats.packageName).thenReturn(packageName)
        whenever(stats.lastTimeVisible).thenReturn(lastTimeVisible)
        whenever(stats.lastTimeAnyComponentUsed).thenReturn(lastTimeAnyComponentUsed)
        return stats
    }

    companion object {
        private const val UNUSED_THRESHOLD = 90L * 24 * 60 * 60 * 1000 // 90 days
    }
}

private class FakeGetHibernationExemptionsUseCase : GetHibernationExemptionsUseCase {
    val exemptedPackages = mutableSetOf<String>()

    override suspend fun invoke(
        user: UserHandle,
        unusedApps: List<PackageInfoModel>,
        isAutomotive: Boolean,
        isSystemExemptEnabled: Boolean,
    ): Set<String> {
        return exemptedPackages
    }
}
