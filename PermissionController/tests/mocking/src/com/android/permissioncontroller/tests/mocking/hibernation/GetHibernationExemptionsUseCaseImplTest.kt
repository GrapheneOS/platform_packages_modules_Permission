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
import android.app.AppOpsManager
import android.app.role.RoleManager
import android.content.ComponentName
import android.os.Build
import android.os.Process
import android.os.UserHandle
import androidx.annotation.RequiresApi
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import com.android.permissioncontroller.appops.data.repository.v31.AppOpRepository
import com.android.permissioncontroller.device.data.repository.v31.DevicePolicyRepository
import com.android.permissioncontroller.hibernation.GetHibernationExemptionsUseCaseImpl
import com.android.permissioncontroller.permission.data.repository.v31.EnabledSystemServicesRepository
import com.android.permissioncontroller.permission.data.repository.v31.TelephonyRepository
import com.android.permissioncontroller.pm.data.model.v31.PackageInfoModel
import com.android.permissioncontroller.pm.data.repository.v31.PackageRepository
import com.android.permissioncontroller.role.data.repository.v31.RoleRepository
import com.android.permissioncontroller.tests.mocking.appops.data.repository.FakeAppOpRepository
import com.android.permissioncontroller.tests.mocking.device.data.repository.FakeDevicePolicyRepository
import com.android.permissioncontroller.tests.mocking.permission.data.repository.FakePermissionRepository
import com.android.permissioncontroller.tests.mocking.pm.data.repository.FakePackageRepository
import com.android.permissioncontroller.tests.mocking.role.data.repository.FakeRoleRepository
import com.google.common.truth.Truth.assertWithMessage
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.S)
@RequiresApi(Build.VERSION_CODES.S)
class GetHibernationExemptionsUseCaseImplTest {

    private val currentUser = Process.myUserHandle()
    private val testPackageName = "com.test.unused.app"
    private val testUid = 12345

    private val fakeDevicePolicyRepository =
        FakeDevicePolicyRepository(deviceManaged = false, financedDevice = false)
    private val fakePackageRepository = FakePackageRepository()
    private val fakeAppOpRepository = FakeAppOpRepository(packageAppOpsUsages = flowOf(emptyList()))
    private val fakeRoleRepository = FakeRoleRepository()
    private val fakeTelephonyRepository = FakeTelephonyRepository()
    private val fakeEnabledSystemServicesRepository = FakeEnabledSystemServicesRepository()
    private val fakePermissionRepository = FakePermissionRepository()

    @Test
    fun invoke_systemUidApp_isExempted() = runTest {
        val pkg = getMockPackageInfoModel(testPackageName, uid = Process.SYSTEM_UID)
        val fakePkgRepo = setupAppUsage(testPackageName, uid = Process.SYSTEM_UID)

        val useCase = createUseCase(packageRepository = fakePkgRepo)
        val result =
            useCase(currentUser, listOf(pkg), isAutomotive = false, isSystemExemptEnabled = false)

        assertWithMessage("System UID app should be exempted")
            .that(result)
            .contains(testPackageName)
    }

    @Test
    fun invoke_appHasNoLauncherIcon_isExempted() = runTest {
        val pkg = getMockPackageInfoModel(testPackageName)
        val fakePkgRepo = setupAppUsage(testPackageName, hasLauncherIcon = false)

        val useCase = createUseCase(packageRepository = fakePkgRepo)
        val result =
            useCase(currentUser, listOf(pkg), isAutomotive = false, isSystemExemptEnabled = false)

        assertWithMessage("App with no launcher icon should be exempted")
            .that(result)
            .contains(testPackageName)
    }

    @Test
    fun invoke_appIsDeviceAdmin_isExempted() = runTest {
        val pkg = getMockPackageInfoModel(testPackageName)
        val fakePkgRepo = setupAppUsage(testPackageName)

        fakeDevicePolicyRepository.setActiveDeviceAdmins(
            currentUser,
            setOf(ComponentName(testPackageName, "Receiver")),
        )
        fakeEnabledSystemServicesRepository.setEnabledDeviceAdmins(
            currentUser,
            setOf(testPackageName),
        )

        val useCase = createUseCase(packageRepository = fakePkgRepo)
        val result =
            useCase(currentUser, listOf(pkg), isAutomotive = false, isSystemExemptEnabled = false)

        assertWithMessage("Device admin app should be exempted")
            .that(result)
            .contains(testPackageName)
    }

    @Test
    fun invoke_appHoldsExemptRole_isExempted() = runTest {
        val pkg = getMockPackageInfoModel(testPackageName)
        val fakePkgRepo = setupAppUsage(testPackageName)

        fakeRoleRepository.setRoleHolders(
            RoleManager.ROLE_EMERGENCY,
            currentUser,
            listOf(testPackageName),
        )

        val useCase = createUseCase(packageRepository = fakePkgRepo)
        val result =
            useCase(currentUser, listOf(pkg), isAutomotive = false, isSystemExemptEnabled = false)

        assertWithMessage("App holding emergency role should be exempted")
            .that(result)
            .contains(testPackageName)
    }

    @Test
    fun invoke_appOpAutoRevokeDisabled_isExempted() = runTest {
        val pkg = getMockPackageInfoModel(testPackageName)
        val fakePkgRepo = setupAppUsage(testPackageName)

        fakeAppOpRepository.setUidMode(
            AppOpsManager.OPSTR_AUTO_REVOKE_PERMISSIONS_IF_UNUSED,
            testUid,
            AppOpsManager.MODE_IGNORED,
        )

        val useCase = createUseCase(packageRepository = fakePkgRepo)
        val result =
            useCase(currentUser, listOf(pkg), isAutomotive = false, isSystemExemptEnabled = false)

        assertWithMessage("App with auto-revoke disabled by user should be exempted")
            .that(result)
            .contains(testPackageName)
    }

    @Test
    fun invoke_appHasSystemExemptOp_isExempted() = runTest {
        val pkg = getMockPackageInfoModel(testPackageName)
        val fakePkgRepo = setupAppUsage(testPackageName)

        fakeAppOpRepository.setUidMode(
            AppOpsManager.OPSTR_SYSTEM_EXEMPT_FROM_HIBERNATION,
            testUid,
            AppOpsManager.MODE_ALLOWED,
        )

        val useCase = createUseCase(packageRepository = fakePkgRepo)
        val result =
            useCase(currentUser, listOf(pkg), isAutomotive = false, isSystemExemptEnabled = true)

        assertWithMessage(
                "App with OPSTR_SYSTEM_EXEMPT_FROM_HIBERNATION allowed should be exempted"
            )
            .that(result)
            .contains(testPackageName)
    }

    @Test
    fun invoke_appHasSystemExemptOpButFlagDisabled_isNotExempted() = runTest {
        val pkg = getMockPackageInfoModel(testPackageName)
        val fakePkgRepo = setupAppUsage(testPackageName)

        fakeAppOpRepository.setUidMode(
            AppOpsManager.OPSTR_SYSTEM_EXEMPT_FROM_HIBERNATION,
            testUid,
            AppOpsManager.MODE_ALLOWED,
        )

        val useCase = createUseCase(packageRepository = fakePkgRepo)
        val result =
            useCase(currentUser, listOf(pkg), isAutomotive = false, isSystemExemptEnabled = false)

        assertWithMessage(
                "App with OPSTR_SYSTEM_EXEMPT_FROM_HIBERNATION allowed but flag disabled should not be exempted"
            )
            .that(result)
            .isEmpty()
    }

    @Test
    fun invoke_appHasCarrierPrivileges_isExempted() = runTest {
        val pkg = getMockPackageInfoModel(testPackageName)
        val fakePkgRepo = setupAppUsage(testPackageName)

        fakeTelephonyRepository.setCarrierPrivilegedPackages(currentUser, setOf(testPackageName))

        val useCase = createUseCase(packageRepository = fakePkgRepo)
        val result =
            useCase(currentUser, listOf(pkg), isAutomotive = false, isSystemExemptEnabled = false)

        assertWithMessage("App with carrier privileges should be exempted")
            .that(result)
            .contains(testPackageName)
    }

    @Test
    fun invoke_appIsInstaller_isExempted() = runTest {
        val pkg = getMockPackageInfoModel(testPackageName)
        val fakePkgRepo = setupAppUsage(testPackageName)

        fakePermissionRepository.grantPermission(testUid, Manifest.permission.INSTALL_PACKAGES)
        fakeAppOpRepository.setUidMode(
            AppOpsManager.OPSTR_REQUEST_INSTALL_PACKAGES,
            testUid,
            AppOpsManager.MODE_ALLOWED,
        )

        val useCase = createUseCase(packageRepository = fakePkgRepo)
        val result =
            useCase(currentUser, listOf(pkg), isAutomotive = false, isSystemExemptEnabled = false)

        assertWithMessage("Installer app should be exempted").that(result).contains(testPackageName)
    }

    @Test
    fun invoke_appHasCallRelatedPermissionsAndPhoneAccount_isExempted() = runTest {
        val pkg = getMockPackageInfoModel(testPackageName)
        val fakePkgRepo = setupAppUsage(testPackageName)

        fakePermissionRepository.grantPermission(testUid, Manifest.permission.MANAGE_OWN_CALLS)
        fakePermissionRepository.grantPermission(testUid, Manifest.permission.RECORD_AUDIO)
        fakePermissionRepository.grantPermission(testUid, Manifest.permission.WRITE_CALL_LOG)
        fakeTelephonyRepository.setSelfManagedPhoneAccounts(setOf(testPackageName))

        val useCase = createUseCase(packageRepository = fakePkgRepo)
        val result =
            useCase(currentUser, listOf(pkg), isAutomotive = false, isSystemExemptEnabled = false)

        assertWithMessage("App with call-related permissions and phone account should be exempted")
            .that(result)
            .contains(testPackageName)
    }

    @Test
    fun invoke_appHasSomeCallRelatedPermissionsAndPhoneAccount_isNotExempted() = runTest {
        val pkg = getMockPackageInfoModel(testPackageName)
        val fakePkgRepo = setupAppUsage(testPackageName)

        fakePermissionRepository.grantPermission(testUid, Manifest.permission.MANAGE_OWN_CALLS)
        fakePermissionRepository.grantPermission(testUid, Manifest.permission.RECORD_AUDIO)
        // WRITE_CALL_LOG is missing
        fakeTelephonyRepository.setSelfManagedPhoneAccounts(setOf(testPackageName))

        val useCase = createUseCase(packageRepository = fakePkgRepo)
        val result =
            useCase(currentUser, listOf(pkg), isAutomotive = false, isSystemExemptEnabled = false)

        assertWithMessage("App with missing call-related permissions should not be exempted")
            .that(result)
            .isEmpty()
    }

    @Test
    fun invoke_appHasReadPrivilegedPhoneState_isExempted() = runTest {
        val pkg = getMockPackageInfoModel(testPackageName)
        val fakePkgRepo = setupAppUsage(testPackageName)

        fakePermissionRepository.grantPermission(
            testUid,
            Manifest.permission.READ_PRIVILEGED_PHONE_STATE,
        )

        val useCase = createUseCase(packageRepository = fakePkgRepo)
        val result =
            useCase(currentUser, listOf(pkg), isAutomotive = false, isSystemExemptEnabled = false)

        assertWithMessage("App with READ_PRIVILEGED_PHONE_STATE should be exempted")
            .that(result)
            .contains(testPackageName)
    }

    @Test
    fun invoke_appHasActiveServices_isExempted() = runTest {
        val pkg = getMockPackageInfoModel(testPackageName)
        val fakePkgRepo = setupAppUsage(testPackageName)

        fakeEnabledSystemServicesRepository.setActiveServicesPackages(
            currentUser,
            setOf(testPackageName),
        )

        val useCase = createUseCase(packageRepository = fakePkgRepo)
        val result =
            useCase(currentUser, listOf(pkg), isAutomotive = false, isSystemExemptEnabled = false)

        assertWithMessage("App with active services should be exempted")
            .that(result)
            .contains(testPackageName)
    }

    @Test
    fun invoke_appIsInstallerWithUpdatePermission_isExempted() = runTest {
        val pkg = getMockPackageInfoModel(testPackageName)
        val fakePkgRepo = setupAppUsage(testPackageName)

        fakePermissionRepository.grantPermission(
            testUid,
            Manifest.permission.INSTALL_PACKAGE_UPDATES,
        )
        fakeAppOpRepository.setUidMode(
            AppOpsManager.OPSTR_REQUEST_INSTALL_PACKAGES,
            testUid,
            AppOpsManager.MODE_ALLOWED,
        )

        val useCase = createUseCase(packageRepository = fakePkgRepo)
        val result =
            useCase(currentUser, listOf(pkg), isAutomotive = false, isSystemExemptEnabled = false)

        assertWithMessage("App with INSTALL_PACKAGE_UPDATES and app op allowed should be exempted")
            .that(result)
            .contains(testPackageName)
    }

    @Test
    fun invoke_appHasInstallerPermissionButAppOpNotAllowed_isNotExempted() = runTest {
        val pkg = getMockPackageInfoModel(testPackageName)
        val fakePkgRepo = setupAppUsage(testPackageName)

        fakePermissionRepository.grantPermission(testUid, Manifest.permission.INSTALL_PACKAGES)
        fakeAppOpRepository.setUidMode(
            AppOpsManager.OPSTR_REQUEST_INSTALL_PACKAGES,
            testUid,
            AppOpsManager.MODE_IGNORED,
        )

        val useCase = createUseCase(packageRepository = fakePkgRepo)
        val result =
            useCase(currentUser, listOf(pkg), isAutomotive = false, isSystemExemptEnabled = false)

        assertWithMessage(
                "App with installer permission but app op not allowed should not be exempted"
            )
            .that(result)
            .isEmpty()
    }

    @Test
    fun invoke_appHasNoInstallerPermissionButAppOpAllowed_isNotExempted() = runTest {
        val pkg = getMockPackageInfoModel(testPackageName)
        val fakePkgRepo = setupAppUsage(testPackageName)

        // No permissions granted
        fakeAppOpRepository.setUidMode(
            AppOpsManager.OPSTR_REQUEST_INSTALL_PACKAGES,
            testUid,
            AppOpsManager.MODE_ALLOWED,
        )

        val useCase = createUseCase(packageRepository = fakePkgRepo)
        val result =
            useCase(currentUser, listOf(pkg), isAutomotive = false, isSystemExemptEnabled = false)

        assertWithMessage(
                "App with app op allowed but no installer permission should not be exempted"
            )
            .that(result)
            .isEmpty()
    }

    private fun TestScope.createUseCase(
        packageRepository: PackageRepository = fakePackageRepository,
        roleRepository: RoleRepository = fakeRoleRepository,
        devicePolicyRepository: DevicePolicyRepository = fakeDevicePolicyRepository,
        enabledSystemServicesRepository: EnabledSystemServicesRepository =
            fakeEnabledSystemServicesRepository,
        telephonyRepository: TelephonyRepository = fakeTelephonyRepository,
        appOpRepository: AppOpRepository = fakeAppOpRepository,
        permissionRepository: FakePermissionRepository = fakePermissionRepository,
        hibernationTargetsPreSAppsProvider: () -> Boolean = { false },
    ): GetHibernationExemptionsUseCaseImpl {
        return GetHibernationExemptionsUseCaseImpl(
            packageRepository = packageRepository,
            roleRepository = roleRepository,
            devicePolicyRepository = devicePolicyRepository,
            enabledSystemServicesRepository = enabledSystemServicesRepository,
            telephonyRepository = telephonyRepository,
            appOpRepository = appOpRepository,
            permissionRepository = permissionRepository,
            defaultDispatcher = UnconfinedTestDispatcher(testScheduler),
            hibernationTargetsPreSAppsProvider = hibernationTargetsPreSAppsProvider,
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
        packageName: String,
        uid: Int = testUid,
        hasLauncherIcon: Boolean = true,
    ): PackageRepository {
        val pkg = getMockPackageInfoModel(packageName, uid = uid)
        val launcherPackages = if (hasLauncherIcon) setOf(packageName) else emptySet()
        return object : FakePackageRepository(packages = mapOf(packageName to pkg)) {
            override suspend fun getLauncherPackages(user: UserHandle): Set<String> =
                launcherPackages
        }
    }
}
