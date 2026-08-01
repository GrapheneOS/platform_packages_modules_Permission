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
package android.permissionui.cts

import android.app.AppInteractionManager
import android.app.AppInteractionManager.ACCESS_FLAG_MASK_ALL
import android.app.AppInteractionManager.ACCESS_FLAG_USER_REVOKED
import android.app.AppInteractionManager.ACTION_MANAGE_INTERACTOR_ACCESS
import android.content.Intent
import android.content.Intent.FLAG_ACTIVITY_NEW_TASK
import android.os.Build
import android.permission.flags.Flags
import android.platform.test.annotations.RequiresFlagsEnabled
import android.platform.test.flag.junit.DeviceFlagsValueProvider
import androidx.test.filters.SdkSuppress
import androidx.test.uiautomator.By
import com.android.compatibility.common.util.SystemUtil.callWithShellPermissionIdentity
import com.android.compatibility.common.util.SystemUtil.eventually
import com.android.compatibility.common.util.SystemUtil.runWithShellPermissionIdentity
import org.junit.After
import org.junit.Assume.assumeFalse
import org.junit.Before
import org.junit.Ignore
import org.junit.Rule
import org.junit.Test

/** Tests the UI that displays the app interaction interactors list. */
@Ignore("b/539357676")
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.CINNAMON_BUN)
@RequiresFlagsEnabled(Flags.FLAG_APP_INTERACTION_ACCESS_CONTROL_ENABLED)
class InteractorAccessTest : BaseUsePermissionTest() {
    @get:Rule val checkFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule()

    // Uncomment this once the interactor allowlist can be updated. Currently causing a failure due
    // to DeviceConfigStateChangerRule being evaluated when required flags are disabled
    /* @get:Rule
    val setInteractorAllowlistRule: DeviceConfigStateChangerRule =
        DeviceConfigStateChangerRule(
            context,
            "machine_learning",
            "allowlisted_app_functions_interactors",
            "android.permissionui.cts.appfunctions.interactor",
        ) */

    private lateinit var appInteractionManager: AppInteractionManager

    @Before
    fun setup() {
        assumeFalse(isAutomotive)
        assumeFalse(isTv)
        assumeFalse(isWatch)

        appInteractionManager = context.getSystemService(AppInteractionManager::class.java)!!

        installPackage(INTERACTOR_APP_APK_PATH)
        installPackage(TARGET_APP_APK_PATH)

        setAppInteractionFlags(
            ACCESS_FLAG_USER_REVOKED,
            INTERACTOR_APP_PACKAGE_NAME,
            TARGET_APP_PACKAGE_NAME,
        )
    }

    @After
    fun cleanup() {
        if (::appInteractionManager.isInitialized) {
            setAppInteractionFlags(
                ACCESS_FLAG_USER_REVOKED,
                INTERACTOR_APP_PACKAGE_NAME,
                TARGET_APP_PACKAGE_NAME,
            )
        }

        uninstallPackage(INTERACTOR_APP_PACKAGE_NAME, requireSuccess = false)
        uninstallPackage(TARGET_APP_PACKAGE_NAME, requireSuccess = false)
    }

    @Test
    fun startActivityWithIntent_showTitle() {
        startAppInteractionAgentAccessActivity()

        try {
            findView(By.descContains(APP_INTERACTION_INTERACTOR_ACCESS_TITLE), true)
        } finally {
            pressBack()
        }
    }

    @Test
    fun startActivityWithIntent_showInteractorAppLabel() {
        startAppInteractionAgentAccessActivity()

        try {
            findView(By.textContains(INTERACTOR_APP_LABEL), true)
        } finally {
            pressBack()
        }
    }

    @Test
    fun startActivityWithIntent_showSummary() {
        startAppInteractionAgentAccessActivity()

        try {
            findView(By.textContains(APP_INTERACTION_INTERACTOR_ACCESS_SUMMARY), true)
        } finally {
            pressBack()
        }
    }

    @Test
    fun clickTargetApp_startsManageAccess() {
        startAppInteractionAgentAccessActivity()

        // Trigger grant/revoke access from setting entry
        try {
            doAndWaitForWindowTransition { click(By.textContains(TARGET_APP_LABEL)) }

            // Manage Access title in collapsing toolbar requires descContains
            findView(By.descContains(APP_INTERACTION_MANAGE_ACCESS_TITLE), true)
        } finally {
            pressBack()
            pressBack()
        }
    }

    @Test
    fun targetAppAddedAndRemoved_uiStateUpdated() {
        startAppInteractionAgentAccessActivity()

        try {
            // Verify target is shown initially
            findView(By.textContains(TARGET_APP_LABEL), true)

            // Uninstall target and verify it's not shown
            uninstallPackage(TARGET_APP_PACKAGE_NAME)
            eventually { findView(By.textContains(TARGET_APP_LABEL), false) }

            // Install target and verify it's shown
            installPackage(TARGET_APP_APK_PATH)
            setAppInteractionFlags(
                ACCESS_FLAG_USER_REVOKED,
                INTERACTOR_APP_PACKAGE_NAME,
                TARGET_APP_PACKAGE_NAME,
            )
            eventually { findView(By.textContains(TARGET_APP_LABEL), true) }
        } finally {
            pressBack()
        }
    }

    /** Starts activity with intent [ACTION_MANAGE_INTERACTOR_ACCESS]. */
    private fun startAppInteractionAgentAccessActivity() {
        doAndWaitForWindowTransition {
            runWithShellPermissionIdentity {
                context.startActivity(
                    Intent(ACTION_MANAGE_INTERACTOR_ACCESS).apply {
                        addFlags(FLAG_ACTIVITY_NEW_TASK)
                        putExtra(Intent.EXTRA_PACKAGE_NAME, INTERACTOR_APP_PACKAGE_NAME)
                    }
                )
            }
        }
    }

    private fun setAppInteractionFlags(
        flags: Int,
        interactorPackageName: String,
        targetPackageName: String,
    ) = callWithShellPermissionIdentity {
        appInteractionManager.updateAccessFlags(
            interactorPackageName,
            targetPackageName,
            ACCESS_FLAG_MASK_ALL,
            flags,
        )
    }

    companion object {
        private const val INTERACTOR_APP_APK_PATH = "$APK_DIRECTORY/CtsAgentApp.apk"
        private const val TARGET_APP_APK_PATH = "$APK_DIRECTORY/CtsTargetApp.apk"
        private const val INTERACTOR_APP_PACKAGE_NAME =
            "android.permissionui.cts.appfunctions.agent"
        private const val TARGET_APP_PACKAGE_NAME = "android.permissionui.cts.appfunctions.target"
        private const val INTERACTOR_APP_LABEL = "CtsAgentApp"
        private const val TARGET_APP_LABEL = "CtsTargetApp"

        private const val APP_INTERACTION_INTERACTOR_ACCESS_TITLE = "App access"
        private const val APP_INTERACTION_INTERACTOR_ACCESS_SUMMARY =
            "Apps and settings this agent can access to get info and take actions for you"

        private const val APP_INTERACTION_MANAGE_ACCESS_TITLE = "Access to $TARGET_APP_LABEL"
    }
}
