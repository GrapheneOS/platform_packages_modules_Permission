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
import android.app.AppOpsManager
import android.app.admin.DevicePolicyManager
import android.app.role.RoleManager
import android.app.usage.UsageStats
import android.content.ComponentName
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import android.telecom.TelecomManager
import android.telephony.TelephonyManager
import androidx.preference.PreferenceManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.android.dx.mockito.inline.extended.ExtendedMockito.doReturn
import com.android.dx.mockito.inline.extended.ExtendedMockito.mockitoSession
import com.android.modules.utils.build.SdkLevel
import com.android.permissioncontroller.PermissionControllerApplication
import com.android.permissioncontroller.hibernation.GetUnusedAppsUseCaseImpl
import com.android.permissioncontroller.hibernation.getStartTimeOfUnusedAppTracking
import com.android.permissioncontroller.hibernation.getUnusedThresholdMs
import com.android.permissioncontroller.hibernation.isSystemExemptFromHibernationEnabled
import com.android.permissioncontroller.permission.data.repository.UsageStatsRepository
import com.android.permissioncontroller.permission.utils.Utils
import com.android.permissioncontroller.pm.data.model.v31.PackageInfoModel
import com.android.permissioncontroller.pm.data.repository.v31.PackageRepository
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Ignore
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mock
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when` as whenever
import org.mockito.MockitoAnnotations
import org.mockito.MockitoSession
import org.mockito.quality.Strictness

// TODO: organize mocks and refactor with fakes over mocks
@RunWith(AndroidJUnit4::class)
@Ignore
class GetUnusedAppsUseCaseImplTest {

    companion object {
        private const val UNUSED_THRESHOLD = 90L * 24 * 60 * 60 * 1000
    }

    @Mock private lateinit var packageRepository: PackageRepository
    @Mock private lateinit var usageStatsRepository: UsageStatsRepository
    @Mock private lateinit var userManager: UserManager
    @Mock private lateinit var context: Context
    @Mock private lateinit var dpm: DevicePolicyManager
    @Mock private lateinit var roleManager: RoleManager
    @Mock private lateinit var telecomManager: TelecomManager
    @Mock private lateinit var telephonyManager: TelephonyManager
    @Mock private lateinit var pm: PackageManager
    @Mock private lateinit var am: ActivityManager
    @Mock private lateinit var sharedPrefs: SharedPreferences
    @Mock private lateinit var appOpsManager: AppOpsManager
    @Mock private lateinit var contentResolver: android.content.ContentResolver
    @Mock private lateinit var application: PermissionControllerApplication

    private lateinit var mockitoSession: MockitoSession
    private val currentUser = Process.myUserHandle()
    private val testPackageName = "com.test.unused.app"
    private val testUid = 12345

    @Before
    fun setup() {
        MockitoAnnotations.initMocks(this)

        whenever(application.filesDir)
            .thenReturn(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir)
        whenever(application.packageManager).thenReturn(pm)

        mockitoSession =
            mockitoSession()
                .mockStatic(PermissionControllerApplication::class.java)
                .mockStatic(
                    Class.forName(
                        "com.android.permissioncontroller.hibernation.HibernationPolicyKt"
                    )
                )
                .mockStatic(Utils::class.java)
                .mockStatic(SdkLevel::class.java)
                .mockStatic(PreferenceManager::class.java)
                .strictness(Strictness.LENIENT)
                .startMocking()

        whenever(PermissionControllerApplication.get()).thenReturn(application)

        whenever(context.getSystemService(UserManager::class.java)).thenReturn(userManager)
        whenever(context.getSystemService(DevicePolicyManager::class.java)).thenReturn(dpm)
        whenever(context.getSystemService(Context.DEVICE_POLICY_SERVICE)).thenReturn(dpm)
        whenever(context.getSystemService(RoleManager::class.java)).thenReturn(roleManager)
        whenever(context.getSystemService(TelecomManager::class.java)).thenReturn(telecomManager)
        whenever(context.getSystemService(TelephonyManager::class.java))
            .thenReturn(telephonyManager)
        whenever(context.getSystemService(ActivityManager::class.java)).thenReturn(am)
        whenever(context.getSystemService(AppOpsManager::class.java)).thenReturn(appOpsManager)
        whenever(context.packageManager).thenReturn(pm)
        whenever(context.contentResolver).thenReturn(contentResolver)

        whenever(PreferenceManager.getDefaultSharedPreferences(context)).thenReturn(sharedPrefs)

        whenever(SdkLevel.isAtLeastS()).thenReturn(true)
        whenever(SdkLevel.isAtLeastT()).thenReturn(true)
        whenever(SdkLevel.isAtLeastU()).thenReturn(true)

        doReturn(UNUSED_THRESHOLD).`when` { getUnusedThresholdMs() }
        doReturn(1L).`when` { getStartTimeOfUnusedAppTracking(sharedPrefs) }
        doReturn(false).`when` { isSystemExemptFromHibernationEnabled() }

        whenever(userManager.userProfiles).thenReturn(listOf(currentUser))
        whenever(userManager.isUserUnlocked(currentUser)).thenReturn(true)

        doReturn(context).`when` { Utils.getUserContext(context, currentUser) }
        doReturn(false).`when` { Utils.isUserDisabledOrWorkProfile(currentUser) }

        whenever(sharedPrefs.getLong("first_boot_time", -1L)).thenReturn(1L)

        whenever(pm.checkPermission(android.Manifest.permission.INSTALL_PACKAGES, testPackageName))
            .thenReturn(PackageManager.PERMISSION_DENIED)
        whenever(
                pm.checkPermission(
                    android.Manifest.permission.INSTALL_PACKAGE_UPDATES,
                    testPackageName,
                )
            )
            .thenReturn(PackageManager.PERMISSION_DENIED)
        whenever(
                context.checkPermission(
                    org.mockito.ArgumentMatchers.anyString(),
                    org.mockito.ArgumentMatchers.anyInt(),
                    org.mockito.ArgumentMatchers.anyInt(),
                )
            )
            .thenReturn(PackageManager.PERMISSION_DENIED)

        whenever(
                appOpsManager.unsafeCheckOpRawNoThrow(
                    AppOpsManager.OPSTR_AUTO_REVOKE_PERMISSIONS_IF_UNUSED,
                    testUid,
                    testPackageName,
                )
            )
            .thenReturn(AppOpsManager.MODE_ALLOWED)

        whenever(am.getPackageImportance(testPackageName))
            .thenReturn(ActivityManager.RunningAppProcessInfo.IMPORTANCE_CACHED)

        whenever(pm.hasSystemFeature(PackageManager.FEATURE_AUTOMOTIVE)).thenReturn(false)
    }

    @After
    fun tearDown() {
        if (this::mockitoSession.isInitialized) {
            mockitoSession.finishMocking()
        }
    }

    @Test
    fun invoke_deviceManaged_returnsEmptyMap() = runTest {
        val useCase = GetUnusedAppsUseCaseImpl(packageRepository, usageStatsRepository)
        whenever(dpm.isDeviceManaged).thenReturn(true)
        val result = useCase(context)
        assertTrue(result.isEmpty())
    }

    @Test
    fun invoke_appUnusedAndQualified_returnsAppInMap() = runTest {
        val useCase = GetUnusedAppsUseCaseImpl(packageRepository, usageStatsRepository)

        val pkg = getMockPackageInfoModel(testPackageName)
        whenever(packageRepository.getInstalledPackages(currentUser, 0)).thenReturn(listOf(pkg))
        whenever(packageRepository.getLauncherPackages(currentUser))
            .thenReturn(setOf(testPackageName))

        mockUnused(testPackageName)

        val pi = PackageInfo()
        pi.packageName = testPackageName
        pi.applicationInfo = ApplicationInfo().apply { uid = testUid }
        whenever(pm.getPackageInfo(testPackageName, PackageManager.GET_PERMISSIONS)).thenReturn(pi)

        val result = useCase(context)

        assertTrue("Result should contain current user", result.containsKey(currentUser))
        val returnedApps = result[currentUser]!!
        assertTrue(
            "App should be identified as unused",
            returnedApps.any { it.packageName == testPackageName },
        )
    }

    @Test
    fun invoke_appHasNoLauncherIcon_isExempted() = runTest {
        val useCase = GetUnusedAppsUseCaseImpl(packageRepository, usageStatsRepository)

        val pkg = getMockPackageInfoModel(testPackageName)
        whenever(packageRepository.getInstalledPackages(currentUser, 0)).thenReturn(listOf(pkg))
        whenever(packageRepository.getLauncherPackages(currentUser)).thenReturn(emptySet())

        mockUnused(testPackageName)

        val result = useCase(context)

        val userApps = result[currentUser]
        assertTrue(userApps != null && userApps.isEmpty())
    }

    @Test
    fun invoke_appIsEmergencyRoleHolder_isExempted() = runTest {
        val useCase = GetUnusedAppsUseCaseImpl(packageRepository, usageStatsRepository)

        val pkg = getMockPackageInfoModel(testPackageName)
        whenever(packageRepository.getInstalledPackages(currentUser, 0)).thenReturn(listOf(pkg))
        whenever(packageRepository.getLauncherPackages(currentUser))
            .thenReturn(setOf(testPackageName))
        whenever(roleManager.getRoleHolders(android.app.role.RoleManager.ROLE_EMERGENCY))
            .thenReturn(listOf(testPackageName))

        mockUnused(testPackageName)

        val result = useCase(context)

        val userApps = result[currentUser]
        assertTrue(userApps != null && userApps.isEmpty())
    }

    @Test
    fun invoke_appOpSetToIgnore_isExempted() = runTest {
        val useCase = GetUnusedAppsUseCaseImpl(packageRepository, usageStatsRepository)

        val pkg = getMockPackageInfoModel(testPackageName)
        whenever(packageRepository.getInstalledPackages(currentUser, 0)).thenReturn(listOf(pkg))
        whenever(packageRepository.getLauncherPackages(currentUser))
            .thenReturn(setOf(testPackageName))

        whenever(
                appOpsManager.unsafeCheckOpRawNoThrow(
                    AppOpsManager.OPSTR_AUTO_REVOKE_PERMISSIONS_IF_UNUSED,
                    testUid,
                    testPackageName,
                )
            )
            .thenReturn(AppOpsManager.MODE_IGNORED)

        mockUnused(testPackageName)

        val result = useCase(context)

        val userApps = result[currentUser]
        assertTrue(userApps != null && userApps.isEmpty())
    }

    @Test
    fun invoke_userLocked_isIgnored() = runTest {
        val useCase = GetUnusedAppsUseCaseImpl(packageRepository, usageStatsRepository)
        whenever(userManager.isUserUnlocked(currentUser)).thenReturn(false)

        val pkg = getMockPackageInfoModel(testPackageName)
        whenever(packageRepository.getInstalledPackages(currentUser, 0)).thenReturn(listOf(pkg))
        mockUnused(testPackageName)

        val result = useCase(context)
        assertTrue(result.isEmpty())
    }

    @Test
    fun invoke_userDisabled_isIgnored() = runTest {
        val useCase = GetUnusedAppsUseCaseImpl(packageRepository, usageStatsRepository)
        doReturn(true).`when` { Utils.isUserDisabledOrWorkProfile(currentUser) }

        val pkg = getMockPackageInfoModel(testPackageName)
        whenever(packageRepository.getInstalledPackages(currentUser, 0)).thenReturn(listOf(pkg))
        mockUnused(testPackageName)

        val result = useCase(context)
        assertTrue(result.isEmpty())
    }

    @Test
    fun invoke_systemUidApp_isExempted() = runTest {
        val useCase = GetUnusedAppsUseCaseImpl(packageRepository, usageStatsRepository)
        val pkg = getMockPackageInfoModel(testPackageName, uid = Process.SYSTEM_UID)
        whenever(packageRepository.getInstalledPackages(currentUser, 0)).thenReturn(listOf(pkg))
        whenever(packageRepository.getLauncherPackages(currentUser))
            .thenReturn(setOf(testPackageName))
        mockUnused(testPackageName)

        val result = useCase(context)
        val userApps = result[currentUser]
        assertTrue(userApps != null && userApps.isEmpty())
    }

    @Test
    fun invoke_carrierPrivilegedApp_isExempted() = runTest {
        val useCase = GetUnusedAppsUseCaseImpl(packageRepository, usageStatsRepository)
        val pkg = getMockPackageInfoModel(testPackageName)
        whenever(packageRepository.getInstalledPackages(currentUser, 0)).thenReturn(listOf(pkg))
        whenever(packageRepository.getLauncherPackages(currentUser))
            .thenReturn(setOf(testPackageName))
        whenever(telephonyManager.checkCarrierPrivilegesForPackageAnyPhone(testPackageName))
            .thenReturn(TelephonyManager.CARRIER_PRIVILEGE_STATUS_HAS_ACCESS)
        mockUnused(testPackageName)

        val result = useCase(context)
        val userApps = result[currentUser]
        assertTrue(userApps != null && userApps.isEmpty())
    }

    @Test
    fun invoke_installerApp_isExempted() = runTest {
        val useCase = GetUnusedAppsUseCaseImpl(packageRepository, usageStatsRepository)
        val pkg = getMockPackageInfoModel(testPackageName)
        whenever(packageRepository.getInstalledPackages(currentUser, 0)).thenReturn(listOf(pkg))
        whenever(packageRepository.getLauncherPackages(currentUser))
            .thenReturn(setOf(testPackageName))

        whenever(context.checkPermission(android.Manifest.permission.INSTALL_PACKAGES, -1, testUid))
            .thenReturn(PackageManager.PERMISSION_GRANTED)
        whenever(
                appOpsManager.unsafeCheckOpRawNoThrow(
                    AppOpsManager.OPSTR_REQUEST_INSTALL_PACKAGES,
                    testUid,
                    testPackageName,
                )
            )
            .thenReturn(AppOpsManager.MODE_ALLOWED)

        mockUnused(testPackageName)

        val result = useCase(context)
        val userApps = result[currentUser]
        assertTrue(userApps != null && userApps.isEmpty())
    }

    @Test
    fun invoke_appUsedCrossProfile_isExempted() = runTest {
        val workUser = UserHandle.of(10)
        whenever(userManager.userProfiles).thenReturn(listOf(currentUser, workUser))
        whenever(userManager.isUserUnlocked(workUser)).thenReturn(true)
        doReturn(false).`when` { Utils.isUserDisabledOrWorkProfile(workUser) }
        doReturn(context).`when` { Utils.getUserContext(context, workUser) }

        val useCase = GetUnusedAppsUseCaseImpl(packageRepository, usageStatsRepository)

        val pkg = getMockPackageInfoModel(testPackageName)
        whenever(packageRepository.getInstalledPackages(currentUser, 0)).thenReturn(listOf(pkg))
        whenever(packageRepository.getInstalledPackages(workUser, 0)).thenReturn(emptyList())
        whenever(packageRepository.getLauncherPackages(currentUser))
            .thenReturn(setOf(testPackageName))

        // App has cross-profile permission
        whenever(
                context.checkPermission(
                    android.Manifest.permission.INTERACT_ACROSS_PROFILES,
                    -1,
                    testUid,
                )
            )
            .thenReturn(PackageManager.PERMISSION_GRANTED)

        // Primary user usage: OLD
        val primaryUsage = mock(UsageStats::class.java)
        whenever(primaryUsage.packageName).thenReturn(testPackageName)
        whenever(primaryUsage.lastTimeVisible).thenReturn(1000L)
        whenever(usageStatsRepository.getUsageStats(currentUser, UNUSED_THRESHOLD))
            .thenReturn(listOf(primaryUsage))

        // Work user usage: RECENT
        val workUsage = mock(UsageStats::class.java)
        whenever(workUsage.packageName).thenReturn(testPackageName)
        whenever(workUsage.lastTimeVisible).thenReturn(System.currentTimeMillis())
        whenever(usageStatsRepository.getUsageStats(workUser, UNUSED_THRESHOLD))
            .thenReturn(listOf(workUsage))

        val result = useCase(context)

        val userApps = result[currentUser]
        assertTrue(userApps != null && userApps.isEmpty())
    }

    @Test
    fun invoke_appVisibleRecently_isExempted() = runTest {
        val useCase = GetUnusedAppsUseCaseImpl(packageRepository, usageStatsRepository)

        val pkg = getMockPackageInfoModel(testPackageName)
        whenever(packageRepository.getInstalledPackages(currentUser, 0)).thenReturn(listOf(pkg))
        whenever(packageRepository.getLauncherPackages(currentUser))
            .thenReturn(setOf(testPackageName))

        // Recent visible usage
        val usageStat = mock(UsageStats::class.java)
        whenever(usageStat.packageName).thenReturn(testPackageName)
        whenever(usageStat.lastTimeVisible).thenReturn(System.currentTimeMillis())
        whenever(usageStatsRepository.getUsageStats(currentUser, UNUSED_THRESHOLD))
            .thenReturn(listOf(usageStat))

        val result = useCase(context)

        val userApps = result[currentUser]
        assertTrue(userApps != null && userApps.isEmpty())
    }

    @Test
    fun invoke_appUsedByAnyComponent_isExempted() = runTest {
        val useCase = GetUnusedAppsUseCaseImpl(packageRepository, usageStatsRepository)

        val pkg = getMockPackageInfoModel(testPackageName)
        whenever(packageRepository.getInstalledPackages(currentUser, 0)).thenReturn(listOf(pkg))
        whenever(packageRepository.getLauncherPackages(currentUser))
            .thenReturn(setOf(testPackageName))

        // Old visible usage, but recent component usage
        val usageStat = mock(UsageStats::class.java)
        whenever(usageStat.packageName).thenReturn(testPackageName)
        whenever(usageStat.lastTimeVisible).thenReturn(1000L)
        whenever(usageStat.lastTimeAnyComponentUsed).thenReturn(System.currentTimeMillis())
        whenever(usageStatsRepository.getUsageStats(currentUser, UNUSED_THRESHOLD))
            .thenReturn(listOf(usageStat))

        doReturn(true).`when` { SdkLevel.isAtLeastS() }

        val result = useCase(context)

        val userApps = result[currentUser]
        assertTrue(userApps != null && userApps.isEmpty())
    }

    @Test
    fun invoke_appIsActiveDeviceAdmin_isExempted() = runTest {
        val useCase = GetUnusedAppsUseCaseImpl(packageRepository, usageStatsRepository)
        val pkg = getMockPackageInfoModel(testPackageName)
        whenever(packageRepository.getInstalledPackages(currentUser, 0)).thenReturn(listOf(pkg))
        whenever(packageRepository.getLauncherPackages(currentUser))
            .thenReturn(setOf(testPackageName))

        whenever(dpm.activeAdmins).thenReturn(listOf(ComponentName(testPackageName, "Receiver")))

        val resolveInfo = android.content.pm.ResolveInfo()
        resolveInfo.activityInfo =
            android.content.pm.ActivityInfo().apply {
                packageName = testPackageName
                permission = Manifest.permission.BIND_DEVICE_ADMIN
            }
        whenever(
                pm.queryBroadcastReceivers(
                    org.mockito.ArgumentMatchers.any(),
                    org.mockito.ArgumentMatchers.anyInt(),
                )
            )
            .thenReturn(listOf(resolveInfo))

        mockUnused(testPackageName)

        val result = useCase(context)
        val userApps = result[currentUser]
        assertTrue(userApps != null && userApps.isEmpty())
    }

    @Test
    fun invoke_recentFirstBootTime_isIgnored() = runTest {
        val useCase = GetUnusedAppsUseCaseImpl(packageRepository, usageStatsRepository)
        val pkg = getMockPackageInfoModel(testPackageName)
        whenever(packageRepository.getInstalledPackages(currentUser, 0)).thenReturn(listOf(pkg))
        whenever(packageRepository.getLauncherPackages(currentUser))
            .thenReturn(setOf(testPackageName))

        doReturn(System.currentTimeMillis()).`when` { getStartTimeOfUnusedAppTracking(sharedPrefs) }

        mockUnused(testPackageName)

        val result = useCase(context)
        val userApps = result[currentUser]
        assertTrue(userApps != null && userApps.isEmpty())
    }

    private suspend fun mockUnused(pkgName: String) {
        val usageStat = mock(UsageStats::class.java)
        whenever(usageStat.packageName).thenReturn(pkgName)
        whenever(usageStat.lastTimeVisible).thenReturn(1000L)
        whenever(usageStatsRepository.getUsageStats(currentUser, UNUSED_THRESHOLD))
            .thenReturn(listOf(usageStat))
    }

    private fun getMockPackageInfoModel(pkgName: String, uid: Int = 12345): PackageInfoModel {
        return PackageInfoModel(
            packageName = pkgName,
            uid = uid,
            firstInstallTime = 0L,
            targetSdkVersion = 33,
            requestedPermissions = emptyList(),
            requestedPermissionsFlags = emptyList(),
            applicationFlags = 0,
        )
    }
}
