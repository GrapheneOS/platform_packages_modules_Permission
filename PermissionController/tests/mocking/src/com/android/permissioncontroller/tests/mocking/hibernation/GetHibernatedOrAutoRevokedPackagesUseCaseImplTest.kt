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

import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import android.os.UserHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import com.android.permissioncontroller.hibernation.GetHibernatedOrAutoRevokedPackagesUseCaseImpl
import com.android.permissioncontroller.permission.data.repository.v31.PermissionRepository
import com.android.permissioncontroller.permission.domain.model.AppUsageStats
import com.android.permissioncontroller.pm.data.model.v31.PackageInfoModel
import com.android.permissioncontroller.pm.data.repository.v31.PackageRepository
import com.android.permissioncontroller.tests.mocking.permission.data.repository.FakePermissionRepository
import com.android.permissioncontroller.tests.mocking.permission.data.repository.FakeUsageStatsRepository
import com.android.permissioncontroller.tests.mocking.pm.data.repository.FakePackageRepository
import com.android.permissioncontroller.tests.mocking.user.data.repository.FakeUserRepository
import com.google.common.truth.Truth.assertWithMessage
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.S)
class GetHibernatedOrAutoRevokedPackagesUseCaseImplTest {

    private val currentUser = Process.myUserHandle()
    private val testPackageName = "com.test.unused.app"
    private val testUid = 12345
    private val testStartTime = System.currentTimeMillis()

    private val fakeUserRepository =
        FakeUserRepository(
            currentUserProfiles = listOf(currentUser.identifier),
            unlockedUsers = setOf(currentUser),
            enabledUsers = setOf(currentUser),
        )
    private val defaultFakePackageRepository = FakePackageRepository()
    private val defaultFakePermissionRepository = FakePermissionRepository()
    private val fakeUsageStatsRepository = FakeUsageStatsRepository()
    private val fakeHibernationRepository = FakeHibernationRepository()

    @Test
    fun invoke_noPackagesInstalled_returnsEmptyMap() = runTest {
        val useCase = createUseCase()

        val result = useCase()

        assertWithMessage("Should return empty map when no packages installed")
            .that(result)
            .isEmpty()
    }

    @Test
    fun invoke_hibernationDisabled_ignoresHibernatingPackages() = runTest {
        val pkg = createPackageInfoModel(testPackageName)
        val packageRepository = FakePackageRepository(packages = mapOf(testPackageName to pkg))
        fakeHibernationRepository.setHibernatingPackages(currentUser, setOf(testPackageName))

        // Create UseCase with hibernation disabled, purely Mockito-free!
        val useCase =
            createUseCase(packageRepository = packageRepository, isHibernationEnabled = false)

        val result = useCase()

        assertWithMessage("Should ignore hibernating app when hibernation is disabled")
            .that(result)
            .isEmpty()
    }

    @Test
    fun invoke_packageIsHibernating_isIncludedInResult() = runTest {
        val pkg = createPackageInfoModel(testPackageName)
        val packageRepository = FakePackageRepository(packages = mapOf(testPackageName to pkg))
        fakeHibernationRepository.setHibernatingPackages(currentUser, setOf(testPackageName))
        val useCase = createUseCase(packageRepository = packageRepository)

        val result = useCase()

        val userPackage = testPackageName to currentUser
        assertWithMessage("Hibernating app should be included in result")
            .that(result)
            .containsKey(userPackage)
        assertWithMessage("Hibernating app with no auto-revoked perms should have empty set")
            .that(result[userPackage])
            .isEmpty()
    }

    @Test
    fun invoke_packageIsAutoRevoked_isIncludedInResultWithGroups() = runTest {
        val pkg =
            createPackageInfoModel(
                testPackageName,
                requestedPermissions = listOf(android.Manifest.permission.CAMERA),
                requestedPermissionsFlags = listOf(0),
            )
        val packageRepository = FakePackageRepository(packages = mapOf(testPackageName to pkg))
        val permissionRepository =
            FakePermissionRepository(
                permissionFlags =
                    mapOf(
                        android.Manifest.permission.CAMERA to
                            PackageManager.FLAG_PERMISSION_AUTO_REVOKED
                    )
            )
        val useCase =
            createUseCase(
                packageRepository = packageRepository,
                permissionRepository = permissionRepository,
            )

        val result = useCase()

        val userPackage = testPackageName to currentUser
        assertWithMessage("Auto-revoked app should be included in result")
            .that(result)
            .containsKey(userPackage)
        assertWithMessage("Result should contain the auto-revoked permission group")
            .that(result[userPackage])
            .containsExactly(android.Manifest.permission_group.CAMERA)
    }

    @Test
    fun invoke_recentlyUsedAutoRevokedApp_isExcludedFromResult() = runTest {
        val pkg =
            createPackageInfoModel(
                testPackageName,
                requestedPermissions = listOf(android.Manifest.permission.CAMERA),
                requestedPermissionsFlags = listOf(0),
            )
        val packageRepository = FakePackageRepository(packages = mapOf(testPackageName to pkg))
        val permissionRepository =
            FakePermissionRepository(
                permissionFlags =
                    mapOf(
                        android.Manifest.permission.CAMERA to
                            PackageManager.FLAG_PERMISSION_AUTO_REVOKED
                    )
            )
        val recentTime = testStartTime - 10000L
        val stats = createAppUsageStats(testPackageName, lastTimeVisible = recentTime)
        fakeUsageStatsRepository.setUsageStats(currentUser, listOf(stats))
        val useCase =
            createUseCase(
                packageRepository = packageRepository,
                permissionRepository = permissionRepository,
            )

        val result = useCase()

        assertWithMessage("Recently used auto-revoked app should be excluded from result")
            .that(result)
            .isEmpty()
    }

    @Test
    fun invoke_recentlyUsedHibernatingAppWithNoAutoRevoke_isIncludedInResult() = runTest {
        val pkg = createPackageInfoModel(testPackageName)
        val packageRepository = FakePackageRepository(packages = mapOf(testPackageName to pkg))
        fakeHibernationRepository.setHibernatingPackages(currentUser, setOf(testPackageName))
        val recentTime = testStartTime - 10000L
        val stats = createAppUsageStats(testPackageName, lastTimeVisible = recentTime)
        fakeUsageStatsRepository.setUsageStats(currentUser, listOf(stats))
        val useCase = createUseCase(packageRepository = packageRepository)

        val result = useCase()

        val userPackage = testPackageName to currentUser
        assertWithMessage("Recently used hibernating app (no auto-revoke) should still be included")
            .that(result)
            .containsKey(userPackage)
    }

    @Test
    fun invoke_recentlyUsedHibernatingAppWithAutoRevoke_isIncludedInResult() = runTest {
        val pkg =
            createPackageInfoModel(
                testPackageName,
                requestedPermissions = listOf(android.Manifest.permission.CAMERA),
                requestedPermissionsFlags = listOf(0),
            )
        val packageRepository = FakePackageRepository(packages = mapOf(testPackageName to pkg))
        val permissionRepository =
            FakePermissionRepository(
                permissionFlags =
                    mapOf(
                        android.Manifest.permission.CAMERA to
                            PackageManager.FLAG_PERMISSION_AUTO_REVOKED
                    )
            )
        fakeHibernationRepository.setHibernatingPackages(currentUser, setOf(testPackageName))
        val recentTime = testStartTime - 10000L
        val stats = createAppUsageStats(testPackageName, lastTimeVisible = recentTime)
        fakeUsageStatsRepository.setUsageStats(currentUser, listOf(stats))
        val useCase =
            createUseCase(
                packageRepository = packageRepository,
                permissionRepository = permissionRepository,
            )

        val result = useCase()

        val userPackage = testPackageName to currentUser
        assertWithMessage("Recently used hibernating app with auto-revoked perms must be included")
            .that(result)
            .containsKey(userPackage)
        assertWithMessage("Recently used hibernating app should have camera permission revoked")
            .that(result[userPackage])
            .containsExactly("android.permission-group.CAMERA")
    }

    @Test
    fun invoke_packageUninstalledMidProcess_isIgnoredGracefully() = runTest {
        val pkg = createPackageInfoModel(testPackageName)
        val packageRepository =
            object : FakePackageRepository(packages = mapOf(testPackageName to pkg)) {
                override suspend fun getPackageInfo(
                    packageName: String,
                    user: UserHandle,
                    flags: Int,
                ): PackageInfoModel? = null
            }
        val useCase = createUseCase(packageRepository = packageRepository)

        val result = useCase()

        assertWithMessage("Package uninstalled mid-process should be ignored gracefully")
            .that(result)
            .isEmpty()
    }

    @Test
    fun invoke_packageTargetSdkLessThanMAndNotHibernating_isIgnored() = runTest {
        val pkg =
            PackageInfoModel(
                packageName = testPackageName,
                uid = testUid,
                firstInstallTime = 0L,
                targetSdkVersion = 22,
                requestedPermissions = listOf(android.Manifest.permission.CAMERA),
                requestedPermissionsFlags = listOf(0),
                applicationFlags = 0,
            )
        val packageRepository = FakePackageRepository(packages = mapOf(testPackageName to pkg))
        val permissionRepository =
            FakePermissionRepository(
                permissionFlags =
                    mapOf(
                        android.Manifest.permission.CAMERA to
                            PackageManager.FLAG_PERMISSION_AUTO_REVOKED
                    )
            )
        val useCase =
            createUseCase(
                packageRepository = packageRepository,
                permissionRepository = permissionRepository,
            )

        val result = useCase()

        assertWithMessage("Non-hibernated pre-M app should be ignored").that(result).isEmpty()
    }

    private fun TestScope.createUseCase(
        packageRepository: PackageRepository = defaultFakePackageRepository,
        permissionRepository: PermissionRepository = defaultFakePermissionRepository,
        isHibernationEnabled: Boolean = true,
    ): GetHibernatedOrAutoRevokedPackagesUseCaseImpl {
        return GetHibernatedOrAutoRevokedPackagesUseCaseImpl(
            packageRepository = packageRepository,
            permissionRepository = permissionRepository,
            usageStatsRepository = fakeUsageStatsRepository,
            userRepository = fakeUserRepository,
            hibernationRepository = fakeHibernationRepository,
            defaultDispatcher = UnconfinedTestDispatcher(testScheduler),
            unusedThresholdMsProvider = { UNUSED_THRESHOLD },
            isHibernationEnabledProvider = { isHibernationEnabled },
            currentTimeProvider = { testStartTime + testScheduler.currentTime },
        )
    }

    private fun createPackageInfoModel(
        pkgName: String,
        uid: Int = testUid,
        requestedPermissions: List<String> = emptyList(),
        requestedPermissionsFlags: List<Int> = emptyList(),
    ): PackageInfoModel {
        return PackageInfoModel(
            packageName = pkgName,
            uid = uid,
            firstInstallTime = 0L,
            targetSdkVersion = 33,
            requestedPermissions = requestedPermissions,
            requestedPermissionsFlags = requestedPermissionsFlags,
            applicationFlags = 0,
        )
    }

    private fun createAppUsageStats(
        packageName: String,
        lastTimeVisible: Long = 0L,
        lastTimeAnyComponentUsed: Long = 0L,
    ): AppUsageStats {
        return AppUsageStats(packageName, lastTimeVisible, lastTimeAnyComponentUsed)
    }

    companion object {
        private const val UNUSED_THRESHOLD = 90L * 24 * 60 * 60 * 1000 // 90 days
    }
}
