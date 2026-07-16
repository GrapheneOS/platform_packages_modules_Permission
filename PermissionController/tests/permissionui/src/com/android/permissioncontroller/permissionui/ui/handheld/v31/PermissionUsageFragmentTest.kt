/*
 * Copyright (C) 2022 The Android Open Source Project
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

package com.android.permissioncontroller.permissionui.ui.handheld.v31

import android.Manifest.permission.CAMERA
import android.content.Intent
import android.os.Build
import android.permission.cts.PermissionUtils.grantPermission
import android.permission.cts.PermissionUtils.install
import android.permission.cts.PermissionUtils.uninstallApp
import android.platform.test.annotations.RequiresFlagsDisabled
import android.platform.test.annotations.RequiresFlagsEnabled
import android.platform.test.flag.junit.DeviceFlagsValueProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.UiDevice
import androidx.test.filters.SdkSuppress
import androidx.test.uiautomator.By
import com.android.compatibility.common.util.SystemUtil.eventually
import com.android.compatibility.common.util.SystemUtil.runWithShellPermissionIdentity
import com.android.compatibility.common.util.UiAutomatorUtils2.waitFindObject
import com.android.compatibility.common.util.UiAutomatorUtils2.waitFindObjectOrNull
import org.junit.Assert.assertNull
import com.google.common.truth.Truth.assertThat
import com.android.permissioncontroller.flags.Flags.FLAG_PRIVACY_DASHBOARD_PCC_ACTIVITY_ENABLED
import android.app.privatecompute.flags.Flags.FLAG_ENABLE_PCC_AUDITABILITY_UPDATES
import com.android.permissioncontroller.permissionui.PermissionHub2Test
import com.android.permissioncontroller.permissionui.pressHome
import com.android.permissioncontroller.permissionui.wakeUpScreen
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Simple tests for {@link PermissionUsageFragment} */
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.S)
class PermissionUsageFragmentTest : PermissionHub2Test() {
    @get:Rule val checkFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule()

    private val APK = "/data/local/tmp/pc-permissionui" + "/PermissionUiUseCameraPermissionApp.apk"
    private val APP = "com.android.permissioncontroller.tests.appthatrequestpermission"
    private val APP_LABEL = "CameraRequestApp"
    private val CAMERA_PREF_LABEL = "Camera"
    private val PCC_DASHBOARD_LABEL = "Private Compute Core"
    private val PCC_SUB_PREFERENCE_LABEL = "Data logging"

    /**
     * Returns `true` if [Intent.ACTION_REVIEW_PERMISSION_USAGE] is handled by permission controller
     */
    private fun isPrivacyDashboardProvidedByPermissionController(): Boolean {
        val pm = context.packageManager
        return pm.resolveActivity(Intent(Intent.ACTION_REVIEW_PERMISSION_USAGE), 0)!!
            .activityInfo
            .packageName == pm.permissionControllerPackageName
    }

    private fun isPccDashboardAvailable(): Boolean {
        val pm = context.packageManager
        val settingsIntent = Intent(android.provider.Settings.ACTION_SETTINGS)
        val settingsPackage = settingsIntent.resolveActivity(pm)?.packageName ?: "com.android.settings"

        val pccIntent = Intent("android.settings.PRIVATE_COMPUTE_CORE_AUDIT_LOG_DASHBOARD")
        val targetPackage = pccIntent.resolveActivity(pm)?.packageName
        return settingsPackage == targetPackage
    }


    @Before
    fun checkPreconditions() {
        // Since there is no clear UI specification of privacy dashboard, OEM could have their
        // own implementation with a different UI. Hence, limit the test scope to only permission
        // controller.
        assumeTrue(isPrivacyDashboardProvidedByPermissionController())
    }

    @Before
    fun setup() {
        wakeUpScreen(context)
        install(APK)
        grantPermission(APP, CAMERA)
    }

    @Test
    fun cameraAccessShouldBeListed() {
        accessCamera()

        runWithShellPermissionIdentity {
            context.startActivity(
                Intent(Intent.ACTION_REVIEW_PERMISSION_USAGE).apply {
                    addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            )
        }

        eventually {
            waitFindObject(By.res("android:id/title").textContains(CAMERA_PREF_LABEL)).click()
        }
        waitFindObject(By.textContains(APP_LABEL))
    }

    @Test
    @RequiresFlagsEnabled(
        FLAG_PRIVACY_DASHBOARD_PCC_ACTIVITY_ENABLED,
        FLAG_ENABLE_PCC_AUDITABILITY_UPDATES
    )
    fun pccDashboardPreferenceShouldBeDisplayedWhenFlagEnabled() {
        assumeTrue("PCC settings dashboard activity is not available", isPccDashboardAvailable())
        runWithShellPermissionIdentity {
            context.startActivity(
                Intent(Intent.ACTION_REVIEW_PERMISSION_USAGE).apply {
                    addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            )
        }

        eventually {
            waitFindObject(By.textContains(PCC_DASHBOARD_LABEL))
            waitFindObject(By.textContains(PCC_SUB_PREFERENCE_LABEL))
        }
    }

    @Test
    fun pccDashboardPreferenceShouldNotBeDisplayed() {
        assumeTrue("PCC settings dashboard activity is available", !isPccDashboardAvailable())

        runWithShellPermissionIdentity {
            context.startActivity(
                Intent(Intent.ACTION_REVIEW_PERMISSION_USAGE).apply {
                    addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            )
        }

        assertNull(waitFindObjectOrNull(By.textContains(PCC_DASHBOARD_LABEL)))
        assertNull(waitFindObjectOrNull(By.textContains(PCC_SUB_PREFERENCE_LABEL)))
    }

    @Test
    @RequiresFlagsDisabled(FLAG_PRIVACY_DASHBOARD_PCC_ACTIVITY_ENABLED)
    fun pccDashboardPreferenceShouldNotBeDisplayedWhenActivityFlagDisabled() {
        runWithShellPermissionIdentity {
            context.startActivity(
                Intent(Intent.ACTION_REVIEW_PERMISSION_USAGE).apply {
                    addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            )
        }

        assertNull(waitFindObjectOrNull(By.textContains(PCC_DASHBOARD_LABEL)))
        assertNull(waitFindObjectOrNull(By.textContains(PCC_SUB_PREFERENCE_LABEL)))
    }

    @Test
    @RequiresFlagsDisabled(FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    fun pccDashboardPreferenceShouldNotBeDisplayedWhenAuditabilityFlagDisabled() {
        runWithShellPermissionIdentity {
            context.startActivity(
                Intent(Intent.ACTION_REVIEW_PERMISSION_USAGE).apply {
                    addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            )
        }

        assertNull(waitFindObjectOrNull(By.textContains(PCC_DASHBOARD_LABEL)))
        assertNull(waitFindObjectOrNull(By.textContains(PCC_SUB_PREFERENCE_LABEL)))
    }

    @After
    fun uninstallTestApp() {
        uninstallApp(APP)
        pressHome()
    }
}
