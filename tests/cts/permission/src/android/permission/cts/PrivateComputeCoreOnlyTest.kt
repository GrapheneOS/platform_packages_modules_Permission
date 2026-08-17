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

package android.permission.cts

import android.Manifest
import android.app.AppOpsManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Process
import android.os.SystemProperties
import android.platform.test.annotations.AppModeFull
import android.platform.test.annotations.RequiresFlagsEnabled
import android.platform.test.flag.junit.DeviceFlagsValueProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.android.compatibility.common.util.SystemUtil.runWithShellPermissionIdentity
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@AppModeFull(reason = "Cannot read permission flags of other app.")
@RequiresFlagsEnabled(android.app.privatecompute.flags.Flags.FLAG_PCC_PERMISSION_CHANGES_V2)
class PrivateComputeCoreOnlyTest {
    @get:Rule val checkFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule()

    private val context: Context = InstrumentationRegistry.getInstrumentation().context
    private val appOpsManager = context.getSystemService(AppOpsManager::class.java)!!
    private val packageManager = context.packageManager

    @Before
    @After
    fun uninstallTestApps() {
        PermissionUtils.uninstallApp(APP_PKG)
    }

    @Test
    fun testPccOnly_requestsAllowedPermissionWithFlag_appOpIgnored() {
        PermissionUtils.install(APK_WITH_PCC_FLAG)
        PermissionUtils.grantPermission(APP_PKG, Manifest.permission.BLUETOOTH_SCAN)

        assertEquals(
            PackageManager.PERMISSION_DENIED,
            packageManager.checkPermission(Manifest.permission.BLUETOOTH_SCAN, APP_PKG),
        )

        val uid = packageManager.getPackageUid(APP_PKG, 0)

        assertEquals(
            PackageManager.PERMISSION_DENIED,
            context.checkPermission(Manifest.permission.BLUETOOTH_SCAN, Process.myPid(), uid),
        )

        val opMode = appOpsManager.checkOpRawNoThrow(OPSTR_BLUETOOTH_SCAN, uid, APP_PKG, null)

        assertEquals(
            "AppOp should be MODE_IGNORED when privateComputeCoreOnly is used outside PCC",
            AppOpsManager.MODE_IGNORED,
            opMode,
        )
    }

    @Test
    fun testPccOnly_permissionFlagsSurviveUpdatePermissionFlags() {
        PermissionUtils.install(APK_WITH_PCC_FLAG)
        PermissionUtils.grantPermission(APP_PKG, Manifest.permission.BLUETOOTH_SCAN)

        val uid = packageManager.getPackageUid(APP_PKG, 0)

        assertEquals(
            "Initial permission should be DENIED outside PCC",
            PackageManager.PERMISSION_DENIED,
            packageManager.checkPermission(Manifest.permission.BLUETOOTH_SCAN, APP_PKG),
        )

        runWithShellPermissionIdentity {
            packageManager.updatePermissionFlags(
                Manifest.permission.BLUETOOTH_SCAN,
                APP_PKG,
                PackageManager.FLAG_PERMISSION_USER_SET,
                PackageManager.FLAG_PERMISSION_USER_SET,
                Process.myUserHandle(),
            )
        }

        assertEquals(
            "Permission should remain DENIED after updatePermissionFlags (PRIVATE_COMPUTE_CORE_ONLY flag preserved)",
            PackageManager.PERMISSION_DENIED,
            packageManager.checkPermission(Manifest.permission.BLUETOOTH_SCAN, APP_PKG),
        )

        assertEquals(
            "AppOp should remain MODE_IGNORED after updatePermissionFlags",
            AppOpsManager.MODE_IGNORED,
            appOpsManager.checkOpRawNoThrow(OPSTR_BLUETOOTH_SCAN, uid, APP_PKG, null),
        )
    }

    @Test
    fun testPccOnly_requestsAllowedPermissionWithoutFlag_appOpAllowed() {
        PermissionUtils.install(APK_WITHOUT_PCC_FLAG)
        PermissionUtils.grantPermission(APP_PKG, Manifest.permission.BLUETOOTH_SCAN)

        assertTrue(PermissionUtils.isGranted(APP_PKG, Manifest.permission.BLUETOOTH_SCAN))

        val uid = packageManager.getPackageUid(APP_PKG, 0)

        assertEquals(
            PackageManager.PERMISSION_GRANTED,
            context.checkPermission(Manifest.permission.BLUETOOTH_SCAN, Process.myPid(), uid),
        )

        val opMode = appOpsManager.checkOpRawNoThrow(OPSTR_BLUETOOTH_SCAN, uid, APP_PKG, null)

        assertEquals(
            "AppOp should be MODE_ALLOWED when privateComputeCoreOnly is NOT used",
            AppOpsManager.MODE_ALLOWED,
            opMode,
        )
    }

    @Test
    fun testPccOnly_packageUpdate_addsFlag_appOpBecomesIgnored() {
        // Install without flag first
        PermissionUtils.install(APK_WITHOUT_PCC_FLAG)
        PermissionUtils.grantPermission(APP_PKG, Manifest.permission.BLUETOOTH_SCAN)
        assertTrue(PermissionUtils.isGranted(APP_PKG, Manifest.permission.BLUETOOTH_SCAN))

        val uid = packageManager.getPackageUid(APP_PKG, 0)
        var opMode = appOpsManager.checkOpRawNoThrow(OPSTR_BLUETOOTH_SCAN, uid, APP_PKG, null)
        assertEquals(AppOpsManager.MODE_ALLOWED, opMode)

        // Update to app with flag
        PermissionUtils.install(APK_WITH_PCC_FLAG)

        opMode = appOpsManager.checkOpRawNoThrow(OPSTR_BLUETOOTH_SCAN, uid, APP_PKG, null)
        assertEquals(AppOpsManager.MODE_IGNORED, opMode)
    }

    @Test
    fun testPccOnly_packageUpdate_removesFlag_appOpBecomesAllowed() {
        // Install with flag first
        PermissionUtils.install(APK_WITH_PCC_FLAG)
        PermissionUtils.grantPermission(APP_PKG, Manifest.permission.BLUETOOTH_SCAN)
        assertEquals(
            PackageManager.PERMISSION_DENIED,
            packageManager.checkPermission(Manifest.permission.BLUETOOTH_SCAN, APP_PKG),
        )

        val uid = packageManager.getPackageUid(APP_PKG, 0)
        var opMode = appOpsManager.checkOpRawNoThrow(OPSTR_BLUETOOTH_SCAN, uid, APP_PKG, null)
        assertEquals(AppOpsManager.MODE_IGNORED, opMode)

        // Update to app without flag
        PermissionUtils.install(APK_WITHOUT_PCC_FLAG)

        opMode = appOpsManager.checkOpRawNoThrow(OPSTR_BLUETOOTH_SCAN, uid, APP_PKG, null)
        assertEquals(AppOpsManager.MODE_ALLOWED, opMode)
    }

    @Test
    fun testPccOnly_requestsNonRuntimePermissionWithFlag_appOpErrored() {
        PermissionUtils.install(APK_WITH_PCC_FLAG)

        val uid = packageManager.getPackageUid(APP_PKG, 0)

        // SYSTEM_ALERT_WINDOW is an app-op/special permission, not a normal runtime permission.
        // It's requested with the PCC flag in the manifest. Since the app is not a PCC app,
        // the AppOp mode should be MODE_ERRORED.
        val opMode =
            appOpsManager.checkOpRawNoThrow(
                AppOpsManager.OPSTR_SYSTEM_ALERT_WINDOW,
                uid,
                APP_PKG,
                null,
            )

        assertEquals(
            "AppOp should be MODE_ERRORED when privateComputeCoreOnly is used outside PCC for non-runtime permission",
            AppOpsManager.MODE_ERRORED,
            opMode,
        )
    }

    @Test
    fun testPccOnly_requestsInvalidPermissionWithFlag_permissionDenied() {
        PermissionUtils.install(APK_WITH_PCC_FLAG)

        // Attempt to grant the permission. The framework will silently ignore this
        // because the app is misusing the PCC flag for CAMERA.
        PermissionUtils.grantPermission(APP_PKG, Manifest.permission.CAMERA)

        // Verify that the permission is indeed still denied.
        assertFalse(
            "Permission should be denied if privateComputeCoreOnly is requested for a permission that does not allow it",
            PermissionUtils.isGranted(APP_PKG, Manifest.permission.CAMERA),
        )
    }

    @Test
    fun testPccOnly_requestsFullerPermissionWithFlag_appOpAllowed() {
        PermissionUtils.install(APK_WITH_PCC_FLAG)
        PermissionUtils.grantPermission(APP_PKG, Manifest.permission.ACCESS_COARSE_LOCATION)
        PermissionUtils.grantPermission(APP_PKG, Manifest.permission.ACCESS_FINE_LOCATION)

        assertTrue(PermissionUtils.isGranted(APP_PKG, Manifest.permission.ACCESS_COARSE_LOCATION))
        assertTrue(PermissionUtils.isGranted(APP_PKG, Manifest.permission.ACCESS_FINE_LOCATION))

        val uid = packageManager.getPackageUid(APP_PKG, 0)
        val opMode =
            appOpsManager.checkOpRawNoThrow(AppOpsManager.OPSTR_COARSE_LOCATION, uid, APP_PKG, null)

        assertEquals(
            "AppOp should be MODE_FOREGROUND when privateComputeCoreOnly is NOT used on fuller permission",
            AppOpsManager.MODE_FOREGROUND,
            opMode,
        )
    }

    @Test
    @RequiresFlagsEnabled(android.os.binder.flags.Flags.FLAG_INVALIDATE_PERMISSION_CACHE_FIX)
    fun testPccOnly_nativePermissionCachesInvalidateCorrectly() {
        // 1. Install with usesPermissionFlags limiting to PCC.
        PermissionUtils.install(APK_WITH_PCC_FLAG)
        PermissionUtils.grantPermission(APP_PKG, Manifest.permission.DUMP)

        // DUMP falls into MODE_IGNORED because access is from non-PCC UID.
        var dumpResult = getDumpFromTestApp()
        val isPermissionDenied =
            dumpResult.contains("Permission Denial") ||
                dumpResult.contains("android.permission.DUMP")
        assertTrue(
            "Native cache should deny dump when usesPermissionFlag restricts appOp to PCC",
            isPermissionDenied,
        )

        // 2. Update to remove usesPermissionFlags, enabling access outside PCC.
        // This triggers a permission state change, bumping system_server cache_key.package_info.dd
        PermissionUtils.install(APK_WITHOUT_PCC_FLAG)

        // AppOp should transition to ALLOWED and dump should be possible.
        dumpResult = getDumpFromTestApp()
        val isStillDenied =
            dumpResult.contains("Permission Denial") ||
                dumpResult.contains("android.permission.DUMP")
        assertFalse("Native cache failed to invalidate after PCC flag update", isStillDenied)
    }

    private fun getDumpFromTestApp(): String {
        val intent = Intent()
        intent.setClassName(APP_PKG, "$APP_PKG.NativeDumpProxyReceiver")

        var result = ""
        val latch = CountDownLatch(1)
        context.sendOrderedBroadcast(
            intent,
            null,
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    result = getResultData() ?: ""
                    latch.countDown()
                }
            },
            null,
            0,
            null,
            null,
        )

        latch.await(TIMEOUT_MS, TimeUnit.MILLISECONDS)
        return result
    }

    companion object {
        private val TIMEOUT_MS =
            5000L * SystemProperties.getInt("ro.hw_timeout_multiplier", /* default= */ 1)
        private const val APP_PKG = "android.permission.cts.appthatrequestpermission"
        private const val TMP_DIR = "/data/local/tmp/cts-permission/"

        private const val APK_WITH_PCC_FLAG =
            TMP_DIR + "CtsAppThatRequestsPermissionsWithPccOnlyFlag.apk"
        private const val APK_WITHOUT_PCC_FLAG =
            TMP_DIR + "CtsAppThatRequestsPermissionsWithoutPccFlag.apk"

        private val OPSTR_BLUETOOTH_SCAN =
            AppOpsManager.permissionToOp(Manifest.permission.BLUETOOTH_SCAN)!!
    }
}
