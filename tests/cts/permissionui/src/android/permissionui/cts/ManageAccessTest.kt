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
package android.permissionui.cts

import android.app.AppInteractionManager
import android.app.AppInteractionManager.ACCESS_FLAG_MASK_ALL
import android.app.AppInteractionManager.ACCESS_FLAG_USER_GRANTED
import android.app.AppInteractionManager.ACCESS_FLAG_USER_REVOKED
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
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Before
import org.junit.Ignore
import org.junit.Rule
import org.junit.Test

/** Tests the UI that displays the app interaction manage access screen. */
@Ignore("b/539357676")
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.CINNAMON_BUN)
@RequiresFlagsEnabled(Flags.FLAG_APP_INTERACTION_ACCESS_CONTROL_ENABLED)
class ManageAccessTest : BaseUsePermissionTest() {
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
    fun startActivityWithIntent_showTitleAndHeaderSummary() {
        startAppInteractionManageAccessActivity()

        try {
            findView(By.textContains(INTERACTOR_APP_LABEL), true)
            findView(By.textContains(APP_INTERACTION_MANAGE_ACCESS_HEADER_SUMMARY), true)
        } finally {
            pressBack()
            pressBack()
        }
    }

    @Test
    fun startActivityWithIntent_showSelectorOptions() {
        startAppInteractionManageAccessActivity()

        try {
            findView(By.text(APP_INTERACTION_MANAGE_ACCESS_ALLOW), true)
            findView(By.text(APP_INTERACTION_MANAGE_ACCESS_ASK_EVERY_TIME), true)
            findView(By.text(APP_INTERACTION_MANAGE_ACCESS_DONT_ALLOW), true)
        } finally {
            pressBack()
            pressBack()
        }
    }

    @Test
    fun clickAllow_updatesAccessFlags() {
        startAppInteractionManageAccessActivity()

        try {
            click(By.text(APP_INTERACTION_MANAGE_ACCESS_ALLOW))

            eventually {
                val flags =
                    getAppInteractionFlags(INTERACTOR_APP_PACKAGE_NAME, TARGET_APP_PACKAGE_NAME)
                assertTrue((flags and ACCESS_FLAG_USER_GRANTED) != 0)
            }
        } finally {
            pressBack()
            pressBack()
        }
    }

    @Test
    fun clickDontAllow_updatesAccessFlags() {
        setAppInteractionFlags(
            ACCESS_FLAG_USER_GRANTED,
            INTERACTOR_APP_PACKAGE_NAME,
            TARGET_APP_PACKAGE_NAME,
        )
        startAppInteractionManageAccessActivity()

        try {
            click(By.text(APP_INTERACTION_MANAGE_ACCESS_DONT_ALLOW))

            eventually {
                val flags =
                    getAppInteractionFlags(INTERACTOR_APP_PACKAGE_NAME, TARGET_APP_PACKAGE_NAME)
                assertTrue((flags and ACCESS_FLAG_USER_REVOKED) != 0)
            }
        } finally {
            pressBack()
            pressBack()
        }
    }

    @Test
    fun clickHowItWorks_showsDetails() {
        startAppInteractionManageAccessActivity()

        try {
            click(By.text(APP_INTERACTION_MANAGE_ACCESS_HOW_IT_WORKS))

            findView(By.textContains("can automate $TARGET_APP_LABEL using:"), true)
        } finally {
            pressBack()
            pressBack()
        }
    }

    /** Starts activity for the Manage Access screen. */
    private fun startAppInteractionManageAccessActivity() {
        doAndWaitForWindowTransition {
            runWithShellPermissionIdentity {
                context.startActivity(
                    Intent(AppInteractionManager.ACTION_MANAGE_TARGET_ACCESS).apply {
                        addFlags(FLAG_ACTIVITY_NEW_TASK)
                        putExtra(Intent.EXTRA_PACKAGE_NAME, TARGET_APP_PACKAGE_NAME)
                        putExtra(
                            AppInteractionManager.EXTRA_TARGET_PACKAGE_NAME,
                            TARGET_APP_PACKAGE_NAME,
                        )
                        putExtra(Intent.EXTRA_USER, Process.myUserHandle())
                    }
                )
            }
        }
        doAndWaitForWindowTransition { click(By.textContains(INTERACTOR_APP_LABEL)) }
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

    private fun getAppInteractionFlags(
        interactorPackageName: String,
        targetPackageName: String,
    ): Int = callWithShellPermissionIdentity {
        appInteractionManager.getAccessFlags(interactorPackageName, targetPackageName)
    }

    companion object {
        private const val APP_INTERACTION_MANAGE_ACCESS_HEADER_SUMMARY =
            "Using automation on $TARGET_APP_LABEL"
        private const val APP_INTERACTION_MANAGE_ACCESS_ALLOW = "Allow"
        private const val APP_INTERACTION_MANAGE_ACCESS_ASK_EVERY_TIME = "Ask every time"
        private const val APP_INTERACTION_MANAGE_ACCESS_DONT_ALLOW = "Don\u2019t allow"
        private const val APP_INTERACTION_MANAGE_ACCESS_HOW_IT_WORKS = "How it works"
    }
}
