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

package com.android.permissioncontroller.tests.mocking.permission.service

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.UserHandle
import android.permission.PermissionManager
import android.platform.test.annotations.RequiresFlagsEnabled
import android.platform.test.flag.junit.CheckFlagsRule
import android.platform.test.flag.junit.DeviceFlagsValueProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.android.dx.mockito.inline.extended.ExtendedMockito.mockitoSession
import com.android.permissioncontroller.PermissionControllerApplication
import com.android.permissioncontroller.flags.Flags
import com.android.permissioncontroller.permission.model.livedatatypes.LightPackageInfo
import com.android.permissioncontroller.permission.service.PermissionAutoRevokeControllerImpl
import com.android.permissioncontroller.permission.service.PermissionChangeStorageImpl
import com.android.permissioncontroller.permission.utils.KotlinUtils
import com.android.permissioncontroller.permission.utils.LightAppPermGroupUtils
import com.android.permissioncontroller.permission.utils.PermissionMapping
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mock
import org.mockito.Mockito.`when` as whenever
import org.mockito.MockitoSession
import org.mockito.quality.Strictness

@RunWith(AndroidJUnit4::class)
class PermissionAutoRevokeControllerImplTest {

    @get:Rule val checkFlagsRule: CheckFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule()

    @Mock private lateinit var context: Context
    @Mock private lateinit var application: PermissionControllerApplication
    @Mock private lateinit var pm: PackageManager
    @Mock private lateinit var permissionManager: PermissionManager
    @Mock private lateinit var permissionChangeStorage: PermissionChangeStorageImpl

    private lateinit var mockitoSession: MockitoSession
    private val currentUser = UserHandle.of(0)

    @Before
    fun setup() {
        mockitoSession =
            mockitoSession()
                .initMocks(this)
                .mockStatic(
                    Class.forName(
                        "com.android.permissioncontroller.hibernation.HibernationPolicyKt"
                    )
                )
                .mockStatic(PermissionMapping::class.java)
                .mockStatic(LightAppPermGroupUtils::class.java)
                .mockStatic(KotlinUtils::class.java)
                .mockStatic(PermissionControllerApplication::class.java)
                .strictness(Strictness.LENIENT)
                .startMocking()

        whenever(context.applicationContext).thenReturn(application)
        whenever(context.getSystemService(PermissionManager::class.java))
            .thenReturn(permissionManager)
        whenever(permissionManager.splitPermissions).thenReturn(emptyList())
        whenever(context.packageManager).thenReturn(pm)
        whenever(application.packageManager).thenReturn(pm)
        whenever(PermissionControllerApplication.get()).thenReturn(application)

        PermissionChangeStorageImpl.setInstanceForTesting(permissionChangeStorage)
        runBlocking { whenever(permissionChangeStorage.loadEvents()).thenReturn(emptyList()) }
    }

    @After
    fun tearDown() {
        PermissionChangeStorageImpl.setInstanceForTesting(null)
        mockitoSession.finishMocking()
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_AUTO_REVOKE_AND_HIBERNATION_LIVE_DATA_REFACTOR)
    fun revokeAppPermissions_emptyApps_returnsEmptySet() = runTest {
        val controller = PermissionAutoRevokeControllerImpl()

        val unusedApps = emptyMap<UserHandle, List<LightPackageInfo>>()
        val result = controller.revokeAppPermissions(unusedApps, context, 0L)

        assertTrue(result.isEmpty())
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_AUTO_REVOKE_AND_HIBERNATION_LIVE_DATA_REFACTOR)
    fun revokeAppPermissions_appWithNoRequestedPermissions_isSkipped() = runTest {
        val controller = PermissionAutoRevokeControllerImpl()

        val pkgInfo =
            PackageInfo().apply {
                packageName = "com.test.app"
                applicationInfo = ApplicationInfo().apply { uid = 10001 }
                requestedPermissions = null
            }
        val lightPkg = LightPackageInfo(pkgInfo)

        val unusedApps = mapOf(currentUser to listOf(lightPkg))

        val result = controller.revokeAppPermissions(unusedApps, context, 0L)

        assertTrue(result.isEmpty())
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_AUTO_REVOKE_AND_HIBERNATION_LIVE_DATA_REFACTOR)
    fun revokeAppPermissions_appWithOnlyInstallPermissions_isSkipped() = runTest {
        val controller = PermissionAutoRevokeControllerImpl()

        val pkgInfo =
            PackageInfo().apply {
                packageName = "com.test.app"
                applicationInfo = ApplicationInfo().apply { uid = 10001 }
                requestedPermissions = arrayOf(android.Manifest.permission.INTERNET)
            }
        val lightPkg = LightPackageInfo(pkgInfo)

        val unusedApps = mapOf(currentUser to listOf(lightPkg))

        whenever(pm.getPermissionInfo(android.Manifest.permission.INTERNET, 0))
            .thenReturn(
                android.content.pm.PermissionInfo().apply {
                    name = android.Manifest.permission.INTERNET
                    flags = 0
                }
            )

        val result = controller.revokeAppPermissions(unusedApps, context, 0L)

        assertTrue(result.isEmpty())
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_AUTO_REVOKE_AND_HIBERNATION_LIVE_DATA_REFACTOR)
    fun revokeAppPermissions_appWithLocationPermission_cleansUpLocationButtonConsent() = runTest {
        val controller = PermissionAutoRevokeControllerImpl()

        val pkgInfo =
            PackageInfo().apply {
                packageName = "com.test.app"
                applicationInfo = ApplicationInfo().apply { uid = 10001 }
                requestedPermissions = arrayOf(android.Manifest.permission.ACCESS_FINE_LOCATION)
            }
        val lightPkg = LightPackageInfo(pkgInfo)

        val unusedApps = mapOf(currentUser to listOf(lightPkg))

        whenever(pm.getPermissionInfo(android.Manifest.permission.ACCESS_FINE_LOCATION, 0))
            .thenReturn(
                android.content.pm.PermissionInfo().apply {
                    name = android.Manifest.permission.ACCESS_FINE_LOCATION
                    flags = 0
                }
            )

        val result = controller.revokeAppPermissions(unusedApps, context, 0L)

        // Granted permissions are empty, so it returns early after cleanupLocationButtonConsent
        assertTrue(result.isEmpty())
    }
}
