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
import android.app.AppOpsManager
import android.app.role.RoleManager
import android.app.usage.UsageStats
import android.content.ComponentName
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Process
import android.os.UserHandle
import androidx.preference.PreferenceManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.android.dx.mockito.inline.extended.ExtendedMockito.doReturn
import com.android.dx.mockito.inline.extended.ExtendedMockito.mockitoSession
import com.android.permissioncontroller.PermissionControllerApplication
import com.android.permissioncontroller.device.data.repository.v31.DevicePolicyRepository
import com.android.permissioncontroller.hibernation.GetUnusedAppsUseCaseImpl
import com.android.permissioncontroller.permission.data.repository.v31.ActivityRepository
import com.android.permissioncontroller.permission.data.repository.v31.EnabledSystemServicesRepository
import com.android.permissioncontroller.pm.data.model.v31.PackageInfoModel
import com.android.permissioncontroller.pm.data.repository.v31.PackageRepository
import com.android.permissioncontroller.tests.mocking.appops.data.repository.FakeAppOpRepository
import com.android.permissioncontroller.tests.mocking.device.data.repository.FakeDevicePolicyRepository
import com.android.permissioncontroller.tests.mocking.permission.data.repository.FakeUsageStatsRepository
import com.android.permissioncontroller.tests.mocking.pm.data.repository.FakePackageRepository
import com.android.permissioncontroller.tests.mocking.role.data.repository.FakeRoleRepository
import com.android.permissioncontroller.tests.mocking.user.data.repository.FakeUserRepository
import com.android.permissioncontroller.user.data.repository.v31.UserRepository
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.io.File
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Ignore
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mock
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when` as whenever
import org.mockito.MockitoAnnotations
import org.mockito.MockitoSession
import org.mockito.quality.Strictness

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
    private val fakeAppOpRepository = FakeAppOpRepository(packageAppOpsUsages = flowOf(emptyList()))
    private val fakeRoleRepository = FakeRoleRepository()
    private val fakeTelephonyRepository = FakeTelephonyRepository()
    private val fakeEnabledSystemServicesRepository = FakeEnabledSystemServicesRepository()

    private lateinit var mockitoSession: MockitoSession

    @Before
    fun setup() {
        MockitoAnnotations.initMocks(this)

        mockitoSession =
            mockitoSession()
                .mockStatic(PermissionControllerApplication::class.java)
                .mockStatic(PreferenceManager::class.java)
                .mockStatic(
                    Class.forName(
                        "com.android.permissioncontroller.hibernation.HibernationPolicyKt"
                    )
                )
                .strictness(Strictness.LENIENT)
                .startMocking()

        val application = mock(PermissionControllerApplication::class.java)
        doReturn(application).`when` { PermissionControllerApplication.get() }
        whenever(application.applicationContext).thenReturn(application)
        whenever(application.createContextAsUser(any(), anyInt())).thenReturn(context)
        // TODO: This is needed because DumpableLog initialization requires filesDir to be non-null.
        val tempDir = File(System.getProperty("java.io.tmpdir"))
        whenever(application.filesDir).thenReturn(tempDir)

        whenever(context.packageManager).thenReturn(pm)
        whenever(context.applicationContext).thenReturn(application)
        whenever(PreferenceManager.getDefaultSharedPreferences(context)).thenReturn(sharedPrefs)

        // Default package importance to CACHED (not running/exempt)
        fakeActivityRepository.packageImportances[testPackageName to currentUser] =
            IMPORTANCE_CACHED

        // Default shared prefs setup (tracking started long ago)
        whenever(sharedPrefs.getLong("first_boot_time", -1L)).thenReturn(1L)

        // Default policy setup (90 days threshold)
        doReturn(UNUSED_THRESHOLD).`when` {
            com.android.permissioncontroller.hibernation.getUnusedThresholdMs()
        }
        doReturn(1L).`when` {
            com.android.permissioncontroller.hibernation.getStartTimeOfUnusedAppTracking(
                sharedPrefs
            )
        }
        doReturn(true).`when` {
            com.android.permissioncontroller.hibernation.isSystemExemptFromHibernationEnabled()
        }

        // Default permission setup (no cross profile)
        whenever(context.checkPermission(anyString(), anyInt(), anyInt()))
            .thenReturn(PackageManager.PERMISSION_DENIED)
    }

    @After
    fun tearDown() {
        if (this::mockitoSession.isInitialized) {
            mockitoSession.finishMocking()
        }
    }

    private fun TestScope.createUseCase(
        packageRepository: PackageRepository = defaultFakePackageRepository,
        userRepository: UserRepository = fakeUserRepository,
        devicePolicyRepository: DevicePolicyRepository = fakeDevicePolicyRepository,
        enabledSystemServicesRepository: EnabledSystemServicesRepository =
            fakeEnabledSystemServicesRepository,
        activityRepository: ActivityRepository = fakeActivityRepository,
    ): GetUnusedAppsUseCaseImpl {
        return GetUnusedAppsUseCaseImpl(
            packageRepository = packageRepository,
            usageStatsRepository = fakeUsageStatsRepository,
            userRepository = userRepository,
            devicePolicyRepository = devicePolicyRepository,
            appOpRepository = fakeAppOpRepository,
            roleRepository = fakeRoleRepository,
            telephonyRepository = fakeTelephonyRepository,
            enabledSystemServicesRepository = enabledSystemServicesRepository,
            activityRepository = activityRepository,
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
        val fakePackageRepository =
            setupAppUsage(testPackageName, lastTimeVisible = System.currentTimeMillis())
        val useCase = createUseCase(packageRepository = fakePackageRepository)

        assertWithMessage("App visible recently should not be unused")
            .that(useCase(context)[currentUser])
            .isEmpty()
    }

    @Test
    fun invoke_appComponentUsedRecently_isNotUnused() = runTest {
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
        val fakePackageRepository = setupAppUsage(testPackageName, lastTimeVisible = 1000L)
        val useCase = createUseCase(packageRepository = fakePackageRepository)

        val recentTrackingStart = System.currentTimeMillis() - 24 * 60 * 60 * 1000
        doReturn(recentTrackingStart).`when` {
            com.android.permissioncontroller.hibernation.getStartTimeOfUnusedAppTracking(
                sharedPrefs
            )
        }

        val result = useCase(context)

        assertWithMessage("Should not be unused if tracking started recently")
            .that(result[currentUser])
            .isEmpty()
    }

    // 5. Cross-Profile

    @Test
    fun invoke_appUsedInOtherProfileWithCrossProfilePermission_isExempted() = runTest {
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

        whenever(context.checkPermission(Manifest.permission.INTERACT_ACROSS_PROFILES, -1, testUid))
            .thenReturn(PackageManager.PERMISSION_GRANTED)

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

        whenever(context.checkPermission(Manifest.permission.INTERACT_ACROSS_PROFILES, -1, testUid))
            .thenReturn(PackageManager.PERMISSION_DENIED)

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
    fun invoke_appIsDeviceAdmin_isExempted() = runTest {
        val fakePackageRepository = setupAppUsage(testPackageName, lastTimeVisible = 1000L)

        val fakeDevicePolicyRepository = FakeDevicePolicyRepository()
        fakeDevicePolicyRepository.setActiveDeviceAdmins(
            currentUser,
            setOf(ComponentName(testPackageName, "Receiver")),
        )

        val fakeEnabledSystemServicesRepository = FakeEnabledSystemServicesRepository()
        fakeEnabledSystemServicesRepository.setEnabledDeviceAdmins(
            currentUser,
            setOf(testPackageName),
        )

        val useCase =
            createUseCase(
                packageRepository = fakePackageRepository,
                devicePolicyRepository = fakeDevicePolicyRepository,
                enabledSystemServicesRepository = fakeEnabledSystemServicesRepository,
            )

        val result = useCase(context)

        assertWithMessage("Device admin app should be exempted").that(result[currentUser]).isEmpty()
    }

    @Test
    fun invoke_appIsRunningCantSaveState_isSkipped() = runTest {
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
    fun invoke_appHoldsExemptRole_isExempted() = runTest {
        val fakePackageRepository = setupAppUsage(testPackageName, lastTimeVisible = 1000L)

        // Set emergency role holder to our test package
        fakeRoleRepository.setRoleHolders(
            RoleManager.ROLE_EMERGENCY,
            currentUser,
            listOf(testPackageName),
        )

        val useCase = createUseCase(packageRepository = fakePackageRepository)
        val result = useCase(context)

        assertWithMessage("App holding emergency role should be exempted")
            .that(result[currentUser])
            .isEmpty()
    }

    @Test
    fun invoke_appOpAutoRevokeDisabled_isExempted() = runTest {
        val fakePackageRepository = setupAppUsage(testPackageName, lastTimeVisible = 1000L)

        // Disable auto-revoke app op for this package/uid
        fakeAppOpRepository.setUidMode(
            AppOpsManager.OPSTR_AUTO_REVOKE_PERMISSIONS_IF_UNUSED,
            testUid,
            AppOpsManager.MODE_IGNORED,
        )

        val useCase = createUseCase(packageRepository = fakePackageRepository)
        val result = useCase(context)

        assertWithMessage("App with auto-revoke disabled by user should be exempted")
            .that(result[currentUser])
            .isEmpty()
    }

    @Test
    fun invoke_appHasSystemExemptOp_isExempted() = runTest {
        val fakePackageRepository = setupAppUsage(testPackageName, lastTimeVisible = 1000L)

        // Allow system exemption app op for this package/uid
        fakeAppOpRepository.setUidMode(
            AppOpsManager.OPSTR_SYSTEM_EXEMPT_FROM_HIBERNATION,
            testUid,
            AppOpsManager.MODE_ALLOWED,
        )

        val useCase = createUseCase(packageRepository = fakePackageRepository)
        val result = useCase(context)

        assertWithMessage(
                "App with OPSTR_SYSTEM_EXEMPT_FROM_HIBERNATION allowed should be exempted"
            )
            .that(result[currentUser])
            .isEmpty()
    }

    @Test
    fun invoke_systemUidApp_isExempted() = runTest {
        val fakePackageRepository =
            setupAppUsage(testPackageName, lastTimeVisible = 1000L, uid = Process.SYSTEM_UID)

        val useCase = createUseCase(packageRepository = fakePackageRepository)
        val result = useCase(context)

        assertWithMessage("System UID app should be exempted").that(result[currentUser]).isEmpty()
    }

    @Test
    fun invoke_emptyUsageStats_appIsUnusedBasedOnInstallTime() = runTest {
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
    fun invoke_appHasNoLauncherIcon_isExempted() = runTest {
        val pkg = getMockPackageInfoModel(testPackageName)
        val fakePackageRepository =
            object : FakePackageRepository(packages = mapOf(testPackageName to pkg)) {
                override suspend fun getLauncherPackages(user: UserHandle): Set<String> = emptySet()
            }

        val stats = mockUsageStats(testPackageName, lastTimeVisible = 1000L)
        fakeUsageStatsRepository.setUsageStats(currentUser, listOf(stats))

        val useCase = createUseCase(packageRepository = fakePackageRepository)
        val result = useCase(context)

        assertWithMessage("App with no launcher icon should be exempted")
            .that(result[currentUser])
            .isEmpty()
    }

    @Test
    fun invoke_appHasCarrierPrivileges_isExempted() = runTest {
        val fakePackageRepository = setupAppUsage(testPackageName, lastTimeVisible = 1000L)

        fakeTelephonyRepository.setCarrierPrivilegedPackages(currentUser, setOf(testPackageName))

        val useCase = createUseCase(packageRepository = fakePackageRepository)
        val result = useCase(context)

        assertWithMessage("App with carrier privileges should be exempted")
            .that(result[currentUser])
            .isEmpty()
    }

    @Ignore("b/396237999")
    @Test
    fun invoke_appIsInstaller_isExempted() = runTest {
        val fakePackageRepository = setupAppUsage(testPackageName, lastTimeVisible = 1000L)

        whenever(context.checkPermission(Manifest.permission.INSTALL_PACKAGES, -1, testUid))
            .thenReturn(PackageManager.PERMISSION_GRANTED)

        fakeAppOpRepository.setUidMode(
            AppOpsManager.OPSTR_REQUEST_INSTALL_PACKAGES,
            testUid,
            AppOpsManager.MODE_ALLOWED,
        )

        val useCase = createUseCase(packageRepository = fakePackageRepository)
        val result = useCase(context)

        assertWithMessage("Installer app should be exempted").that(result[currentUser]).isEmpty()
    }

    companion object {
        private const val UNUSED_THRESHOLD = 90L * 24 * 60 * 60 * 1000 // 90 days
    }
}
