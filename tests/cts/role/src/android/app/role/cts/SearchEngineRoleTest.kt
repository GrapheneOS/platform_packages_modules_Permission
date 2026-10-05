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

package android.app.role.cts

import android.app.Activity
import android.app.SearchManager
import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.UserHandle
import android.os.allowlist.AllowlistManager
import android.permission.flags.Flags
import android.platform.test.annotations.AppModeFull
import android.platform.test.annotations.RequiresFlagsEnabled
import android.platform.test.flag.junit.DeviceFlagsValueProvider
import android.provider.Settings
import android.util.Pair
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.ActivityTestRule
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import com.android.bedstead.harrier.BedsteadJUnit4
import com.android.bedstead.harrier.annotations.RequireFeature
import com.android.bedstead.harrier.annotations.RequireNotAutomotive
import com.android.bedstead.harrier.annotations.RequireNotWatch
import com.android.compatibility.common.util.DisableAnimationRule
import com.android.compatibility.common.util.FreezeRotationRule
import com.android.compatibility.common.util.SystemUtil.callWithShellPermissionIdentity
import com.android.compatibility.common.util.SystemUtil.eventually
import com.android.compatibility.common.util.SystemUtil.runShellCommand
import com.android.compatibility.common.util.SystemUtil.runShellCommandOrThrow
import com.android.compatibility.common.util.SystemUtil.runWithShellPermissionIdentity
import com.android.compatibility.common.util.UiAutomatorUtils2
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Ignore
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Tests for Search Engine Role */
@RunWith(BedsteadJUnit4::class)
@AppModeFull(reason = "Instant apps cannot access RoleManager")
@RequireNotAutomotive(reason = "Search engine role is not supported on Automotive")
@RequireNotWatch(reason = "Search engine role is not supported on Wear")
@RequireFeature(PackageManager.FEATURE_APP_WIDGETS)
@RequiresFlagsEnabled(Flags.FLAG_SEARCH_ENGINE_ROLE_ENABLED)
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.CINNAMON_BUN, codeName = "CinnamonBun")
class SearchEngineRoleTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.context
    private val roleManager = context.getSystemService(RoleManager::class.java)!!
    private lateinit var searchManager: SearchManager
    private val userId = UserHandle.myUserId()

    private var originalRoleHolder: String? = null
    private var originalSetupSearchEngine: String? = null
    private var originalRoleAvailable = false
    private var originalChoiceScreenBlockEnabled = 0

    @get:Rule val checkFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule()
    @get:Rule val disableAnimationRule = DisableAnimationRule()
    @get:Rule val freezeRotationRule = FreezeRotationRule()
    @get:Rule val activityRule = ActivityTestRule(WaitForResultActivity::class.java)

    @Before
    fun setUp() {
        assumeTrue(RoleManagerUtil.isCddCompliantScreenSize())
        installApps()
        wakeUpScreen()

        searchManager = context.getSystemService(SearchManager::class.java)!!
        runWithShellPermissionIdentity {
            originalRoleAvailable = searchManager.isSearchEngineRoleAvailable
            originalSetupSearchEngine = searchManager.userSetupSearchEngineRoleHolder
            originalRoleHolder = roleManager.getRoleHolders(SEARCH_ENGINE_ROLE).firstOrNull()
            originalChoiceScreenBlockEnabled =
                Settings.Secure.getInt(context.contentResolver, CHOICE_SCREEN_BLOCK_ENABLED, 0)

            searchManager.isSearchEngineRoleAvailable = true
            eventually { assertThat(roleManager.isRoleAvailable(SEARCH_ENGINE_ROLE)).isTrue() }

            searchManager.userSetupSearchEngineRoleHolder = null
            runShellCommand("cmd role clear-role-holders --user $userId $SEARCH_ENGINE_ROLE")
        }
    }

    @After
    fun tearDown() {
        if (!RoleManagerUtil.isCddCompliantScreenSize()) {
            return
        }
        pressBack()
        clearPackageData(APP_PACKAGE_NAME)
        runWithShellPermissionIdentity {
            searchManager.isSearchEngineRoleAvailable = originalRoleAvailable
            searchManager.userSetupSearchEngineRoleHolder = originalSetupSearchEngine
            Settings.Secure.putInt(
                context.contentResolver,
                CHOICE_SCREEN_BLOCK_ENABLED,
                originalChoiceScreenBlockEnabled,
            )
            if (originalRoleHolder != null) {
                runShellCommand(
                    "cmd role add-role-holder --user $userId $SEARCH_ENGINE_ROLE $originalRoleHolder"
                )
            } else {
                runShellCommand("cmd role clear-role-holders --user $userId $SEARCH_ENGINE_ROLE")
            }
        }
        runShellCommand(
            "cmd allowlist clear-shell-allowlist ${AllowlistManager.ALLOWLIST_ID_SEARCH_ENGINE}"
        )
        uninstallApps()
    }

    @Test
    fun isRoleAvailable_whenSearchEngineRoleNotAvailable_returnsFalse() {
        runWithShellPermissionIdentity {
            searchManager.isSearchEngineRoleAvailable = false
            eventually { assertThat(roleManager.isRoleAvailable(SEARCH_ENGINE_ROLE)).isFalse() }
        }
    }

    @Test
    fun addRoleHolder_whenNotAllowlisted_fails() {
        assertThrows(AssertionError::class.java) {
            runShellCommandOrThrow(
                "cmd role add-role-holder --user $userId $SEARCH_ENGINE_ROLE $APP_PACKAGE_NAME"
            )
        }
    }

    @Test
    fun addRoleHolder_whenAllowlistedAndHasSearchBoxWidget_succeeds() {
        allowlistApp(APP_PACKAGE_NAME)

        runShellCommandOrThrow(
            "cmd role add-role-holder --user $userId $SEARCH_ENGINE_ROLE $APP_PACKAGE_NAME"
        )

        assertRoleHolder(SEARCH_ENGINE_ROLE, APP_PACKAGE_NAME, true)
    }

    @Test
    fun addRoleHolder_whenAllowlistedButNoSearchBoxWidget_fails() {
        allowlistApp(UNQUALIFIED_APP_PACKAGE_NAME)

        assertThrows(AssertionError::class.java) {
            runShellCommandOrThrow(
                "cmd role add-role-holder --user $userId $SEARCH_ENGINE_ROLE $UNQUALIFIED_APP_PACKAGE_NAME"
            )
        }
    }

    @Test
    fun setUserSetupSearchEngineRoleHolder_bypassesQualificationAndGrantsRole() {
        runWithShellPermissionIdentity {
            searchManager.userSetupSearchEngineRoleHolder = UNQUALIFIED_APP_PACKAGE_NAME
        }

        assertRoleHolder(SEARCH_ENGINE_ROLE, UNQUALIFIED_APP_PACKAGE_NAME, true)
    }

    @Test
    fun availabilityChangedToFalse_revokesRoleHolder() {
        runWithShellPermissionIdentity {
            searchManager.userSetupSearchEngineRoleHolder = APP_PACKAGE_NAME
        }
        assertRoleHolder(SEARCH_ENGINE_ROLE, APP_PACKAGE_NAME, true)

        runWithShellPermissionIdentity { searchManager.isSearchEngineRoleAvailable = false }
        assertRoleHolder(SEARCH_ENGINE_ROLE, APP_PACKAGE_NAME, false)
    }

    @Test
    fun searchEngineRoleEnabled_whenUserSetupSearchEngineRoleHolderSet_grantsRoleToDefaultHolder() {
        runWithShellPermissionIdentity { searchManager.isSearchEngineRoleAvailable = false }
        eventually {
            val isAvailable = callWithShellPermissionIdentity {
                roleManager.isRoleAvailable(SEARCH_ENGINE_ROLE)
            }
            assertThat(isAvailable).isFalse()
        }

        runWithShellPermissionIdentity {
            searchManager.userSetupSearchEngineRoleHolder = UNQUALIFIED_APP_PACKAGE_NAME
            searchManager.isSearchEngineRoleAvailable = true
        }

        eventually {
            val isAvailable = callWithShellPermissionIdentity {
                roleManager.isRoleAvailable(SEARCH_ENGINE_ROLE)
            }
            assertThat(isAvailable).isTrue()
            val holders = callWithShellPermissionIdentity {
                roleManager.getRoleHolders(SEARCH_ENGINE_ROLE)
            }
            assertThat(holders).containsExactly(UNQUALIFIED_APP_PACKAGE_NAME)
        }
    }

    @Ignore("b/537147402")
    @Test
    fun allowlistChanged_whenRoleHolderNotAllowlisted_revokesRoleHolder() {
        allowlistApp(APP_PACKAGE_NAME)

        runShellCommandOrThrow(
            "cmd role add-role-holder --user $userId $SEARCH_ENGINE_ROLE $APP_PACKAGE_NAME"
        )
        assertRoleHolder(SEARCH_ENGINE_ROLE, APP_PACKAGE_NAME, true)

        runShellCommandOrThrow(
            "cmd allowlist clear-shell-allowlist ${AllowlistManager.ALLOWLIST_ID_SEARCH_ENGINE}"
        )
        assertRoleHolder(SEARCH_ENGINE_ROLE, APP_PACKAGE_NAME, false)
    }

    @Test
    fun requestRole_clickNotNow_returnsResultCanceled() {
        allowlistApp(APP_PACKAGE_NAME)

        requestRole()
        UiAutomatorUtils2.waitFindObject(NEGATIVE_BUTTON_SELECTOR).click()
        val result = waitForResult()

        assertThat(result.first).isEqualTo(Activity.RESULT_CANCELED)
        assertRoleHolder(SEARCH_ENGINE_ROLE, APP_PACKAGE_NAME, false)
    }

    @Test
    fun requestRole_goToSettingsAndSelectApp_returnsResultOk() {
        allowlistApp(APP_PACKAGE_NAME)

        requestRole()
        UiAutomatorUtils2.waitFindObject(POSITIVE_BUTTON_SELECTOR).click()

        UiAutomatorUtils2.waitFindObject(APP_LABEL_SELECTOR).click()
        assertRoleHolder(SEARCH_ENGINE_ROLE, APP_PACKAGE_NAME, true)
        pressBack()

        val result = waitForResult()
        assertThat(result.first).isEqualTo(Activity.RESULT_OK)
    }

    @Test
    fun requestRole_goToSettingsAndPressBack_returnsResultCanceled() {
        allowlistApp(APP_PACKAGE_NAME)

        requestRole()
        UiAutomatorUtils2.waitFindObject(POSITIVE_BUTTON_SELECTOR).click()

        // In Settings, press back without selecting the requesting app
        pressBack()

        val result = waitForResult()
        assertThat(result.first).isEqualTo(Activity.RESULT_CANCELED)
        assertRoleHolder(SEARCH_ENGINE_ROLE, APP_PACKAGE_NAME, false)
    }

    @Test
    fun requestRole_denyWithDontAskAgain_deniedAutomaticallyNextTime() {
        allowlistApp(APP_PACKAGE_NAME)

        requestRole()
        UiAutomatorUtils2.waitFindObject(NEGATIVE_BUTTON_SELECTOR).click()
        waitForResult()

        requestRole()
        UiAutomatorUtils2.waitFindObject(DONT_ASK_AGAIN_TOGGLE_SELECTOR).click()
        UiAutomatorUtils2.waitFindObject(NEGATIVE_BUTTON_SELECTOR).click()
        val result = waitForResult()
        assertThat(result.first).isEqualTo(Activity.RESULT_CANCELED)

        requestRole()
        val autoDeniedResult = waitForResult()
        assertThat(autoDeniedResult.first).isEqualTo(Activity.RESULT_CANCELED)
    }

    @Test
    fun searchEngineSettings_whenChoiceScreenBlockDisabled_showsSearchProviderList() {
        allowlistApp(APP_PACKAGE_NAME)
        setChoiceScreenBlockEnabled(false)

        launchSearchEngineSettings()

        UiAutomatorUtils2.waitFindObject(APP_LABEL_SELECTOR)
    }

    @Test
    fun searchEngineSettings_whenChoiceScreenBlockEnabledAndNoChoiceScreen_showsSearchProviderList() {
        // The choice screen is owned by a preinstalled application that is not part of AOSP. If no
        // choice screen handler exists, we will show the default search engine app screen.
        assumeTrue(getChoiceScreenHandler() == null)
        allowlistApp(APP_PACKAGE_NAME)
        setChoiceScreenBlockEnabled(true)

        launchSearchEngineSettings()

        UiAutomatorUtils2.waitFindObject(APP_LABEL_SELECTOR)
    }

    @Test
    fun searchEngineSettings_whenChoiceScreenBlockEnabledAndChoiceScreenPresent_isBlocked() {
        // Only runs where a preinstalled application declares the choice screen, which is the
        // configuration the blocking experience exists for.
        assumeTrue(getChoiceScreenHandler() != null)
        allowlistApp(APP_PACKAGE_NAME)
        setChoiceScreenBlockEnabled(true)

        launchSearchEngineSettings()

        // The user should be sent to the choice screen, which doesn't have APP_PACKAGE_NAME in the
        // list.
        val providerListShown =
            UiAutomatorUtils2.getUiDevice()
                .wait(Until.hasObject(APP_LABEL_SELECTOR), PROVIDER_LIST_TIMEOUT_MILLIS)
        assertThat(providerListShown).isFalse()
    }

    private fun setChoiceScreenBlockEnabled(enabled: Boolean) {
        runWithShellPermissionIdentity {
            Settings.Secure.putInt(
                context.contentResolver,
                CHOICE_SCREEN_BLOCK_ENABLED,
                if (enabled) 1 else 0,
            )
        }
    }

    /** Returns the preinstalled activity handling the choice screen, or `null` if there is none. */
    private fun getChoiceScreenHandler(): ComponentName? {
        val resolveInfos =
            context.packageManager.queryIntentActivities(
                Intent(INTENT_ACTION_CHOICE_SCREEN),
                PackageManager.MATCH_SYSTEM_ONLY,
            )
        return resolveInfos.firstOrNull()?.activityInfo?.let {
            ComponentName(it.packageName, it.name)
        }
    }

    private fun launchSearchEngineSettings() {
        runShellCommandOrThrow(
            "am start --user $userId -a ${Settings.ACTION_DEFAULT_SEARCH_ENGINE_SETTINGS}"
        )
        UiAutomatorUtils2.getUiDevice().waitForIdle()
    }

    private fun allowlistApp(packageName: String) {
        runShellCommandOrThrow(
            "cmd allowlist add-packages-with-metadata ${AllowlistManager.ALLOWLIST_ID_SEARCH_ENGINE} $packageName"
        )
    }

    private fun assertRoleHolder(
        roleName: String,
        packageName: String,
        shouldBeRoleHolder: Boolean,
    ) {
        eventually {
            val holders = callWithShellPermissionIdentity { roleManager.getRoleHolders(roleName) }
            if (shouldBeRoleHolder) {
                assertThat(holders).contains(packageName)
            } else {
                assertThat(holders).doesNotContain(packageName)
            }
        }
    }

    private fun requestRole(roleName: String = SEARCH_ENGINE_ROLE) {
        val intent =
            Intent()
                .setComponent(ComponentName(APP_PACKAGE_NAME, APP_REQUEST_ROLE_ACTIVITY_NAME))
                .putExtra(Intent.EXTRA_ROLE_NAME, roleName)
        activityRule.activity.startActivityToWaitForResult(intent)
    }

    private fun waitForResult(): Pair<Int?, Intent?> {
        return activityRule.activity.waitForActivityResult(TIMEOUT_MILLIS)
    }

    private fun pressBack() {
        UiAutomatorUtils2.getUiDevice().pressBack()
        UiAutomatorUtils2.getUiDevice().waitForIdle()
    }

    private fun wakeUpScreen() {
        runShellCommand("input keyevent KEYCODE_WAKEUP")
    }

    private fun clearPackageData(packageName: String) {
        runShellCommand("pm clear --user $userId $packageName")
    }

    private fun installApps() {
        assertThat(
                runShellCommandOrThrow("pm install -r --user $userId $UNQUALIFIED_APP_APK_PATH")
                    .trim()
            )
            .isEqualTo("Success")
        assertThat(runShellCommandOrThrow("pm install -r --user $userId $APP_APK_PATH").trim())
            .isEqualTo("Success")
    }

    private fun uninstallApps() {
        assertThat(
                runShellCommandOrThrow("pm uninstall --user $userId $UNQUALIFIED_APP_PACKAGE_NAME")
                    .trim()
            )
            .isEqualTo("Success")
        assertThat(runShellCommandOrThrow("pm uninstall --user $userId $APP_PACKAGE_NAME").trim())
            .isEqualTo("Success")
    }

    companion object {
        private const val TIMEOUT_MILLIS = 15_000L
        private const val UNQUALIFIED_APP_APK_PATH =
            "/data/local/tmp/cts-role/CtsRoleTestAppClone.apk"
        private const val UNQUALIFIED_APP_PACKAGE_NAME = "android.app.role.cts.appClone"
        private const val APP_APK_PATH = "/data/local/tmp/cts-role/CtsRoleTestApp.apk"
        private const val APP_PACKAGE_NAME = "android.app.role.cts.app"
        private const val APP_LABEL = "CtsRoleTestApp"
        private const val APP_REQUEST_ROLE_ACTIVITY_NAME = "$APP_PACKAGE_NAME.RequestRoleActivity"
        private const val SEARCH_ENGINE_ROLE = RoleManager.ROLE_SEARCH_ENGINE

        private const val PROVIDER_LIST_TIMEOUT_MILLIS = 5_000L
        private const val CHOICE_SCREEN_BLOCK_ENABLED = "search_engine_choice_screen_block_enabled"
        private const val INTENT_ACTION_CHOICE_SCREEN = "android.search.action.CHOICE_SCREEN"

        private val POSITIVE_BUTTON_SELECTOR = By.res("android:id/button1")
        private val NEGATIVE_BUTTON_SELECTOR = By.res("android:id/button2")
        private val DONT_ASK_AGAIN_TOGGLE_SELECTOR =
            By.res("com.android.permissioncontroller:id/dont_ask_again")
        private val APP_LABEL_SELECTOR = By.text(APP_LABEL)
    }
}
