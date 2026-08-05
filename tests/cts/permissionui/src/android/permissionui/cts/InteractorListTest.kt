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

import android.app.AppInteractionManager.ACTION_MANAGE_APP_INTERACTION_ACCESS
import android.content.Intent
import android.content.Intent.FLAG_ACTIVITY_NEW_TASK
import android.os.Build
import android.permission.flags.Flags
import android.permissionui.cts.AppInteractionTestUtils.INTERACTOR_APP_APK_PATH
import android.permissionui.cts.AppInteractionTestUtils.INTERACTOR_APP_LABEL
import android.permissionui.cts.AppInteractionTestUtils.INTERACTOR_APP_PACKAGE_NAME
import android.permissionui.cts.AppInteractionTestUtils.TARGET_APP_APK_PATH
import android.permissionui.cts.AppInteractionTestUtils.TARGET_APP_PACKAGE_NAME
import android.platform.test.annotations.RequiresFlagsEnabled
import android.platform.test.flag.junit.DeviceFlagsValueProvider
import androidx.test.filters.SdkSuppress
import androidx.test.uiautomator.By
import com.android.compatibility.common.util.SystemUtil.eventually
import com.android.compatibility.common.util.SystemUtil.runWithShellPermissionIdentity
import org.junit.After
import org.junit.Assume.assumeFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** Tests the UI that displays the app interaction interactors list. */
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.CINNAMON_BUN)
@RequiresFlagsEnabled(Flags.FLAG_APP_INTERACTION_ACCESS_CONTROL_ENABLED)
class InteractorListTest : BaseUsePermissionTest() {
    @get:Rule val checkFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule()

    @Before
    fun setup() {
        assumeFalse(isAutomotive)
        assumeFalse(isTv)
        assumeFalse(isWatch)

        installPackage(INTERACTOR_APP_APK_PATH)
        installPackage(TARGET_APP_APK_PATH)

        AppInteractionTestUtils.allowlistAppInteraction(
            context,
            INTERACTOR_APP_PACKAGE_NAME,
            TARGET_APP_PACKAGE_NAME,
        )
    }

    @After
    fun uninstallInteractorApp() {
        AppInteractionTestUtils.clearAppInteractionAllowlist()
        uninstallPackage(INTERACTOR_APP_PACKAGE_NAME, requireSuccess = false)
        uninstallPackage(TARGET_APP_PACKAGE_NAME, requireSuccess = false)
    }

    @Test
    fun startActivityWithIntent_showTitle() {
        startAppInteractionAgentListActivity()

        try {
            findView(By.descContains(APP_INTERACTION_INTERACTOR_LIST_TITLE), true)
        } finally {
            pressBack()
        }
    }

    @Test
    fun startActivityWithIntent_showSummary() {
        startAppInteractionAgentListActivity()

        try {
            findView(By.textContains(APP_INTERACTION_INTERACTOR_LIST_SUMMARY), true)
        } finally {
            pressBack()
        }
    }

    @Test
    fun startActivityWithIntent_dontShowInvalidInteractor() {
        AppInteractionTestUtils.clearAppInteractionAllowlist()
        startAppInteractionAgentListActivity()

        try {
            findView(By.textContains(INTERACTOR_APP_LABEL), false)
        } finally {
            pressBack()
        }
    }

    @Test
    fun startActivityWithIntent_showInteractor() {
        installPackage(INTERACTOR_APP_APK_PATH)
        startAppInteractionAgentListActivity()

        try {
            findView(By.textContains(INTERACTOR_APP_LABEL), true)
        } finally {
            pressBack()
        }
    }

    @Test
    fun interactorAppAddedAndRemoved_uiStateUpdated() {
        uninstallPackage(INTERACTOR_APP_PACKAGE_NAME)
        startAppInteractionAgentListActivity()

        try {
            // Verify interactor is not shown initially
            findView(By.textContains(INTERACTOR_APP_LABEL), false)

            // Install interactor and verify it's shown
            installPackage(INTERACTOR_APP_APK_PATH)

            eventually { findView(By.textContains(INTERACTOR_APP_LABEL), true) }

            // Uninstall interactor and verify it's not shown
            uninstallPackage(INTERACTOR_APP_PACKAGE_NAME)
            eventually { findView(By.textContains(INTERACTOR_APP_LABEL), false) }
        } finally {
            pressBack()
        }
    }

    /** Starts activity with intent [ACTION_MANAGE_APP_INTERACTION_ACCESS]. */
    private fun startAppInteractionAgentListActivity() {
        doAndWaitForWindowTransition {
            runWithShellPermissionIdentity {
                context.startActivity(
                    Intent(ACTION_MANAGE_APP_INTERACTION_ACCESS).apply {
                        addFlags(FLAG_ACTIVITY_NEW_TASK)
                    }
                )
            }
        }
    }

    companion object {
        private const val APP_INTERACTION_INTERACTOR_LIST_TITLE = "Agents"
        private const val APP_INTERACTION_INTERACTOR_LIST_SUMMARY =
            "Manage access for agents on this device"
    }
}
