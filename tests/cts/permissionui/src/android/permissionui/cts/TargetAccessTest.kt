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
import android.app.AppInteractionManager.ACTION_MANAGE_TARGET_ACCESS
import android.content.Intent
import android.content.Intent.FLAG_ACTIVITY_NEW_TASK
import android.os.Build
import android.os.Process
import android.permission.flags.Flags
import android.permissionui.cts.AppInteractionTestUtils.INTERACTOR_APP_APK_PATH
import android.permissionui.cts.AppInteractionTestUtils.INTERACTOR_APP_LABEL
import android.permissionui.cts.AppInteractionTestUtils.INTERACTOR_APP_PACKAGE_NAME
import android.permissionui.cts.AppInteractionTestUtils.TARGET_APP_APK_PATH
import android.permissionui.cts.AppInteractionTestUtils.TARGET_APP_LABEL
import android.permissionui.cts.AppInteractionTestUtils.TARGET_APP_PACKAGE_NAME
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

/** Tests the UI that displays the app interaction target access. */
@Ignore("b/539357676")
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.CINNAMON_BUN)
@RequiresFlagsEnabled(Flags.FLAG_APP_INTERACTION_ACCESS_CONTROL_ENABLED)
class TargetAccessTest : BaseUsePermissionTest() {
    @get:Rule val checkFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule()

    private lateinit var appInteractionManager: AppInteractionManager

    @Before
    fun setup() {
        assumeFalse(isAutomotive)
        assumeFalse(isTv)
        assumeFalse(isWatch)

        appInteractionManager = context.getSystemService(AppInteractionManager::class.java)!!

        installPackage(INTERACTOR_APP_APK_PATH)
        installPackage(TARGET_APP_APK_PATH)

        AppInteractionTestUtils.allowlistAppInteraction(
            context,
            INTERACTOR_APP_PACKAGE_NAME,
            TARGET_APP_PACKAGE_NAME,
        )

        setAppInteractionFlags(0, INTERACTOR_APP_PACKAGE_NAME, TARGET_APP_PACKAGE_NAME)
    }

    @After
    fun cleanup() {
        if (::appInteractionManager.isInitialized) {
            setAppInteractionFlags(0, INTERACTOR_APP_PACKAGE_NAME, TARGET_APP_PACKAGE_NAME)
        }

        AppInteractionTestUtils.clearAppInteractionAllowlist()
        uninstallPackage(INTERACTOR_APP_PACKAGE_NAME, requireSuccess = false)
        uninstallPackage(TARGET_APP_PACKAGE_NAME, requireSuccess = false)
    }

    @Test
    fun startActivityWithIntent_showTitle() {
        startAppInteractionTargetAccessActivity()

        try {
            findView(By.descContains(APP_INTERACTION_TARGET_ACCESS_TITLE), true)
        } finally {
            pressBack()
        }
    }

    @Test
    fun startActivityWithIntent_showTargetAppLabel() {
        startAppInteractionTargetAccessActivity()

        try {
            findView(By.textContains(TARGET_APP_LABEL), true)
        } finally {
            pressBack()
        }
    }

    @Test
    fun startActivityWithIntent_showSummary() {
        startAppInteractionTargetAccessActivity()

        try {
            findView(By.textContains(APP_INTERACTION_TARGET_ACCESS_SUMMARY), true)
        } finally {
            pressBack()
        }
    }

    @Test
    fun startActivityWithIntent_showFooter() {
        startAppInteractionTargetAccessActivity()

        try {
            findView(By.textContains(APP_INTERACTION_TARGET_ACCESS_FOOTER), true)
        } finally {
            pressBack()
        }
    }

    @Test
    fun clickInteractorApp_startsManageAccess() {
        startAppInteractionTargetAccessActivity()

        // Trigger grant/revoke access from setting entry
        try {
            doAndWaitForWindowTransition { click(By.textContains(INTERACTOR_APP_LABEL)) }

            // Manage Access title in collapsing toolbar requires descContains
            findView(By.descContains(APP_INTERACTION_MANAGE_ACCESS_TITLE), true)
        } finally {
            pressBack()
            pressBack()
        }
    }

    @Test
    fun interactorAppAddedAndRemoved_uiStateUpdated() {
        startAppInteractionTargetAccessActivity()

        try {
            // Verify interactor is shown initially
            findView(By.textContains(INTERACTOR_APP_LABEL), true)

            // Uninstall interactor and verify it's not shown
            uninstallPackage(INTERACTOR_APP_PACKAGE_NAME)
            eventually { findView(By.textContains(INTERACTOR_APP_LABEL), false) }

            // Install interactor and verify it's shown
            installPackage(INTERACTOR_APP_APK_PATH)
            eventually { findView(By.textContains(INTERACTOR_APP_LABEL), true) }
        } finally {
            pressBack()
        }
    }

    /** Starts activity with intent [ACTION_MANAGE_TARGET_ACCESS]. */
    private fun startAppInteractionTargetAccessActivity() {
        doAndWaitForWindowTransition {
            runWithShellPermissionIdentity {
                context.startActivity(
                    Intent(ACTION_MANAGE_TARGET_ACCESS).apply {
                        addFlags(FLAG_ACTIVITY_NEW_TASK)
                        putExtra(Intent.EXTRA_PACKAGE_NAME, TARGET_APP_PACKAGE_NAME)
                        putExtra(Intent.EXTRA_USER, Process.myUserHandle())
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
        private const val APP_INTERACTION_TARGET_ACCESS_TITLE = "Automation"
        private const val APP_INTERACTION_TARGET_ACCESS_SUMMARY =
            "Assistant apps can interact with CtsTargetApp\u2019s screen content to help you complete tasks"
        private const val APP_INTERACTION_TARGET_ACCESS_FOOTER =
            "Some types of automation may be restricted to your default digital assistant."

        private const val APP_INTERACTION_MANAGE_ACCESS_TITLE = "Access to $TARGET_APP_LABEL"
    }
}
