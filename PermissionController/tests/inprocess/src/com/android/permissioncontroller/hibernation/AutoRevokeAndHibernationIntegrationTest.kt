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

package com.android.permissioncontroller.hibernation

import android.Manifest
import android.apphibernation.AppHibernationManager
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import android.permission.cts.PermissionUtils.install
import android.permission.cts.PermissionUtils.uninstallApp
import android.platform.test.annotations.RequiresFlagsEnabled
import android.platform.test.flag.junit.CheckFlagsRule
import android.platform.test.flag.junit.DeviceFlagsValueProvider
import androidx.preference.PreferenceManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.platform.app.InstrumentationRegistry
import com.android.compatibility.common.util.SystemUtil.runShellCommand
import com.android.compatibility.common.util.SystemUtil.runWithShellPermissionIdentity
import com.android.permissioncontroller.flags.Flags
import com.android.permissioncontroller.permission.service.PermissionAutoRevokeControllerImpl
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

private const val APK = "/data/local/tmp/pc-inprocess/HibernationTestApp.apk"

@RunWith(AndroidJUnit4::class)
@LargeTest
@RequiresFlagsEnabled(Flags.FLAG_AUTO_REVOKE_AND_HIBERNATION_LIVE_DATA_REFACTOR)
class AutoRevokeAndHibernationIntegrationTest {

    @get:Rule val checkFlagsRule: CheckFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val packageManager = context.packageManager
    private val hibernationManager = context.getSystemService(AppHibernationManager::class.java)!!

    private val APP_PKG = "com.android.permissioncontroller.tests.hibernationtestapp"
    private val USER = Process.myUserHandle()

    private var originalThreshold: String? = null

    @Before
    fun setup() {
        assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)

        // 0. Install target app
        install(APK)

        // 1. Grant permission to target app
        runWithShellPermissionIdentity {
            packageManager.grantRuntimePermission(APP_PKG, Manifest.permission.CAMERA, USER)
            packageManager.updatePermissionFlags(
                Manifest.permission.CAMERA,
                APP_PKG,
                PackageManager.FLAG_PERMISSION_USER_SET,
                PackageManager.FLAG_PERMISSION_USER_SET,
                USER,
            )
        }

        // 2. Set aggressive threshold (1ms)
        originalThreshold =
            runShellCommand("device_config get permissions auto_revoke_unused_threshold_millis2")
                .trim()
        runShellCommand("device_config put permissions auto_revoke_unused_threshold_millis2 1")

        // 3. Bypass first_boot_time guard by setting it to 0 in shared prefs
        val sharedPrefs = PreferenceManager.getDefaultSharedPreferences(context)
        sharedPrefs.edit().putLong(PREF_KEY_START_TIME_OF_UNUSED_APP_TRACKING, 0L).commit()
    }

    @After
    fun tearDown() {
        if (originalThreshold != null && originalThreshold != "null") {
            runShellCommand(
                "device_config put permissions auto_revoke_unused_threshold_millis2 $originalThreshold"
            )
        } else {
            runShellCommand("device_config delete permissions auto_revoke_unused_threshold_millis2")
        }

        // Uninstall target app at the end
        uninstallApp(APP_PKG)
    }

    @Test
    fun testHibernationAndRevocation_modernImplementation() = runBlocking {
        val getUnusedApps = GetUnusedAppsUseCaseImpl.create()
        val revokePermissions = PermissionAutoRevokeControllerImpl()

        // 1. Run Discovery
        val unusedApps = getUnusedApps(context)

        assertThat(unusedApps[USER]?.map { it.packageName }).contains(APP_PKG)

        // 2. Run Hibernation Controller (Real System Impact)
        val hibernationController =
            com.android.permissioncontroller.hibernation.v31.HibernationController(context, 1, true)
        val hibernated = hibernationController.hibernateApps(unusedApps)
        assertThat(hibernated).contains(APP_PKG to USER)

        // Verify with system service
        assertThat(hibernationManager.isHibernatingForUser(APP_PKG)).isTrue()

        // 3. Run Revocation (Real System Impact)
        val revoked = revokePermissions.revokeAppPermissions(unusedApps, context, 123L)
        assertThat(revoked).contains(APP_PKG to USER)

        // Verify permission is revoked
        val permState = packageManager.checkPermission(Manifest.permission.CAMERA, APP_PKG)
        // Verify permission is revoked
        assertThat(permState).isEqualTo(PackageManager.PERMISSION_DENIED)

        // Verify auto-revoked flag is set
        val flags =
            runWithShellPermissionIdentity<Int> {
                packageManager.getPermissionFlags(Manifest.permission.CAMERA, APP_PKG, USER)
            }
        val autoRevokedFlag = PackageManager.FLAG_PERMISSION_AUTO_REVOKED
        assertThat(flags and autoRevokedFlag).isNotEqualTo(0)
    }
}
