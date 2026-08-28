/*
 * Copyright (C) 2024 The Android Open Source Project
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

import android.app.AppOpsManager
import android.app.ecm.EnhancedConfirmationManager
import android.content.ContentProviderOperation
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Resources
import android.net.Uri
import android.os.Build
import android.os.Process
import android.os.UserManager
import android.permission.flags.Flags
import android.platform.test.annotations.AppModeFull
import android.platform.test.annotations.AsbSecurityTest
import android.platform.test.annotations.RequiresFlagsEnabled
import android.platform.test.flag.junit.CheckFlagsRule
import android.platform.test.flag.junit.DeviceFlagsValueProvider
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds
import android.provider.ContactsContract.Data
import android.provider.ContactsContract.RawContacts
import android.provider.Settings
import androidx.test.filters.SdkSuppress
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import com.android.compatibility.common.util.SystemUtil.callWithShellPermissionIdentity
import com.android.compatibility.common.util.SystemUtil.runWithShellPermissionIdentity
import org.junit.After
import org.junit.AfterClass
import org.junit.Assert
import org.junit.Assume
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test

/**
 * This test verifies the behavior of the Enhanced Confirmation Manager APIs that deal with unknown
 * callers
 */
@AppModeFull(reason = "Instant apps cannot install packages")
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.BAKLAVA, codeName = "Baklava")
@RequiresFlagsEnabled(Flags.FLAG_UNKNOWN_CALL_PACKAGE_INSTALL_BLOCKING_ENABLED)
// @CddTest(requirement = "TBD")
class EnhancedConfirmationInCallTest : BaseUsePermissionTest() {
    // Use lazy initialization so that context inherited from BasePermissionTest is guaranteed
    // to be initialized before system services are retrieved.
    private val ecm by lazy { context.getSystemService(EnhancedConfirmationManager::class.java)!! }
    private val aom by lazy { context.getSystemService(AppOpsManager::class.java)!! }
    private val addedContacts = mutableMapOf<String, List<Uri>>()
    private val phoneOnlyRestrictedSetting = AppOpsManager.OPSTR_REQUEST_INSTALL_PACKAGES
    private val phoneAndEcmRestrictedSetting = AppOpsManager.OPSTR_REQUEST_INSTALL_PACKAGES

    @JvmField
    @Rule
    val checkFlagsRule: CheckFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule()

    @Before
    fun assumeNotAutoTvOrHsum() {
        Assume.assumeFalse(isTv)
        Assume.assumeFalse(isAutomotive)
        // TODO b/408470449: remove once call extras are fixed
        Assume.assumeFalse(UserManager.isHeadlessSystemUserMode())
    }

    companion object {
        private lateinit var voipService: VoipCallHelper

        @JvmStatic
        @BeforeClass
        fun setupVoipService() {
            voipService = VoipCallHelper(context)
            voipService.registerPhoneAccount()
        }

        @JvmStatic
        @AfterClass
        fun tearDownVoipService() {
            voipService.removePhoneAccount()
        }

        const val CONTACT_DISPLAY_NAME = "Alice Bobson"
        const val NON_CONTACT_DISPLAY_NAME = "Eve McEve"
        const val CONTACT_PHONE_NUMBER = "8888888888"
        const val NON_CONTACT_PHONE_NUMBER = "1111111111"

        private const val IN_CALL_ECM_SETTINGS_SECURITY_PATCH_DATE = "2026-10-01"
        private const val UI_TIMEOUT_MS = 5000L
    }

    private fun addContact(displayName: String, phoneNumber: String) {
        runWithShellPermissionIdentity {
            val ops: ArrayList<ContentProviderOperation> = ArrayList()
            ops.add(
                ContentProviderOperation.newInsert(RawContacts.CONTENT_URI)
                    .withValue(RawContacts.ACCOUNT_TYPE, "test type")
                    .withValue(RawContacts.ACCOUNT_NAME, "test account")
                    .build()
            )
            ops.add(
                ContentProviderOperation.newInsert(Data.CONTENT_URI)
                    .withValueBackReference(Data.RAW_CONTACT_ID, 0)
                    .withValue(Data.MIMETYPE, CommonDataKinds.Phone.CONTENT_ITEM_TYPE)
                    .withValue(CommonDataKinds.StructuredName.DISPLAY_NAME, displayName)
                    .build()
            )
            ops.add(
                ContentProviderOperation.newInsert(Data.CONTENT_URI)
                    .withValueBackReference(Data.RAW_CONTACT_ID, 0)
                    .withValue(Data.MIMETYPE, CommonDataKinds.Phone.CONTENT_ITEM_TYPE)
                    .withValue(CommonDataKinds.Phone.NUMBER, phoneNumber)
                    .build()
            )
            val results = context.contentResolver.applyBatch(ContactsContract.AUTHORITY, ops)
            val resultsForDisplayName = mutableListOf<Uri>()
            results.forEach { resultsForDisplayName.add(it.uri!!) }
            addedContacts[displayName] = resultsForDisplayName
        }
    }

    private fun removeContact(displayName: String) {
        runWithShellPermissionIdentity {
            var totalRowsRemoved = 0
            for (data in addedContacts[displayName] ?: emptyList()) {
                totalRowsRemoved += context.contentResolver.delete(data, null)
            }
            // There are multiple contacts tables, and removing from the raw_contacts table
            // can cause row removals from the data table, so we may get some uris that don't
            // report a delete, but we should get at least one, and not more than the number of uris
            Assert.assertNotEquals(
                "Expected at least one contact row to be removed",
                0,
                totalRowsRemoved,
            )
            Assert.assertTrue(
                "Unexpectedly large number of contact rows removed",
                totalRowsRemoved <= (addedContacts[displayName]?.size ?: 0),
            )
            addedContacts.remove(displayName)
        }
    }

    @After
    fun tearDownInCall() {
        voipService.endCallAndWaitForInactive()
        addedContacts.keys.forEach { removeContact(it) }
        runWithShellPermissionIdentity {
            aom.setUidMode(
                AppOpsManager.OPSTR_ACCESS_RESTRICTED_SETTINGS,
                Process.myUid(),
                AppOpsManager.MODE_ALLOWED,
            )
            runCatching {
                val appUid = packageManager.getPackageUid(APP_PACKAGE_NAME, 0)
                aom.setMode(
                    AppOpsManager.OPSTR_REQUEST_INSTALL_PACKAGES,
                    appUid,
                    APP_PACKAGE_NAME,
                    AppOpsManager.MODE_DEFAULT,
                )
            }
        }
    }

    private fun isSettingRestricted(settingsIdentifier: String): Boolean {
        return callWithShellPermissionIdentity {
            ecm.isRestricted(context.packageName, settingsIdentifier)
        }
    }

    private fun areSettingsRestricted(): Boolean {
        return isSettingRestricted(phoneOnlyRestrictedSetting) &&
            isSettingRestricted(phoneAndEcmRestrictedSetting)
    }

    @Test
    fun testIncomingCall_NonContact() {
        voipService.createCallAndWaitForActive(NON_CONTACT_DISPLAY_NAME, NON_CONTACT_PHONE_NUMBER)
        Assert.assertTrue(areSettingsRestricted())
        voipService.endCallAndWaitForInactive()
        Assert.assertFalse(areSettingsRestricted())
    }

    @Test
    fun testIncomingCall_Contact_DisplayNameMatches_PhoneNotGiven() {
        addContact(CONTACT_DISPLAY_NAME, CONTACT_PHONE_NUMBER)
        // If no phone number is given, the display name will be checked
        voipService.createCallAndWaitForActive(CONTACT_DISPLAY_NAME, CONTACT_PHONE_NUMBER)
        Assert.assertFalse(areSettingsRestricted())
        voipService.endCallAndWaitForInactive()
        Assert.assertFalse(areSettingsRestricted())
    }

    @Test
    fun testIncomingCall_Contact_PhoneNumberMatches() {
        addContact(CONTACT_DISPLAY_NAME, CONTACT_PHONE_NUMBER)
        // If the phone number matches, the display name is not checked
        voipService.createCallAndWaitForActive(NON_CONTACT_DISPLAY_NAME, CONTACT_PHONE_NUMBER)
        Assert.assertFalse(areSettingsRestricted())
        voipService.endCallAndWaitForInactive()
        Assert.assertFalse(areSettingsRestricted())
    }

    @Test
    fun testCall_DoesntBecomeTrustedIfCallerAddedDuringCall() {
        val tempContactDisplay = "TEMP CONTACT"
        val tempContactPhone = "999-999-9999"
        voipService.createCallAndWaitForActive(tempContactDisplay, tempContactPhone)
        addContact(tempContactDisplay, tempContactPhone)
        // State should not be recomputed just because the contact is newly added
        Assert.assertTrue(areSettingsRestricted())
        voipService.endCallAndWaitForInactive()
        voipService.createCallAndWaitForActive(tempContactDisplay, tempContactPhone)
        // A new call should recognize our contact, and mark the call as trusted
        Assert.assertFalse(areSettingsRestricted())
    }

    @Test
    fun testCallOnlyRestrictedSetting_notRestrictedIfEcmSet() {
        // Set the current app to be restricted by ECM
        runWithShellPermissionIdentity {
            aom.setUidMode(
                AppOpsManager.OPSTR_ACCESS_RESTRICTED_SETTINGS,
                Process.myUid(),
                AppOpsManager.MODE_ERRORED,
            )
        }
        // The ecm and phone restricted setting is restricted
        Assert.assertFalse(isSettingRestricted(phoneOnlyRestrictedSetting))
        // But the phone only restriction is not
        Assert.assertFalse(isSettingRestricted(phoneAndEcmRestrictedSetting))
    }

    @Test
    @AsbSecurityTest(cveBugId = [524541248])
    fun testInstallUnknownApps_duringUnknownCall_showsRestrictedDialog() {
        Assume.assumeFalse("Skipping test: not supported on watch", isWatch)
        Assume.assumeTrue(
            "Skipping test: requires platform Settings fix from 26Q4 or later",
            hasSettingsInCallProtectionFix()
        )

        // Install the helper test app from the pushed APK, which will be cleaned up during teardown
        installPackage(APP_APK_PATH_LATEST)

        val appUid = packageManager.getPackageUid(APP_PACKAGE_NAME, 0)

        // Ensure OPSTR_REQUEST_INSTALL_PACKAGES starts in default (disabled) mode
        runWithShellPermissionIdentity {
            aom.setMode(
                AppOpsManager.OPSTR_REQUEST_INSTALL_PACKAGES,
                appUid,
                APP_PACKAGE_NAME,
                AppOpsManager.MODE_DEFAULT,
            )
        }

        // Start an active call with an untrusted (non-contact) caller
        voipService.createCallAndWaitForActive(NON_CONTACT_DISPLAY_NAME, NON_CONTACT_PHONE_NUMBER)

        launchInstallUnknownAppsSettings()

        Assert.assertFalse(
            "Setting should start in unallowed (OFF) state",
            isInstallUnknownAppsAllowed(),
        )

        // Attempting to enable the setting during call should be blocked, triggering the ECM dialog
        attemptSetInstallUnknownAppsAllowed(targetAllowed = true)
        verifyAndDismissEcmDialog()

        // Verify that AppOp was not granted
        val mode = callWithShellPermissionIdentity {
            aom.checkOpRawNoThrow(
                AppOpsManager.OPSTR_REQUEST_INSTALL_PACKAGES,
                appUid,
                APP_PACKAGE_NAME,
                /* attributionTag = */ null,
            )
        }
        Assert.assertNotEquals("AppOp should not be allowed", AppOpsManager.MODE_ALLOWED, mode)
    }

    @Test
    @AsbSecurityTest(cveBugId = [524541248])
    fun testInstallUnknownApps_duringUnknownCall_allowsTurnOff_blocksTurnOn() {
        Assume.assumeFalse("Skipping test: not supported on watch", isWatch)
        Assume.assumeTrue(
            "Skipping test: requires platform Settings fix from 26Q4 or later",
            hasSettingsInCallProtectionFix()
        )

        // Install the helper test app from the pushed APK
        installPackage(APP_APK_PATH_LATEST)

        val appUid = packageManager.getPackageUid(APP_PACKAGE_NAME, 0)

        // Ensure OPSTR_REQUEST_INSTALL_PACKAGES starts in allowed (enabled) mode for helper app
        runWithShellPermissionIdentity {
            aom.setMode(
                AppOpsManager.OPSTR_REQUEST_INSTALL_PACKAGES,
                appUid,
                APP_PACKAGE_NAME,
                AppOpsManager.MODE_ALLOWED,
            )
        }

        // Start an active call with an untrusted (non-contact) caller
        voipService.createCallAndWaitForActive(NON_CONTACT_DISPLAY_NAME, NON_CONTACT_PHONE_NUMBER)

        launchInstallUnknownAppsSettings()

        Assert.assertTrue(
            "Setting should start in allowed (ON) state",
            isInstallUnknownAppsAllowed(),
        )

        // Turning OFF should be permitted without triggering the ECM dialog
        attemptSetInstallUnknownAppsAllowed(targetAllowed = false)

        Assert.assertFalse(
            "Setting should change to unallowed (OFF) state",
            isInstallUnknownAppsAllowed(),
        )

        // Attempting to turn back ON during call should be blocked, triggering the ECM dialog
        attemptSetInstallUnknownAppsAllowed(targetAllowed = true)
        verifyAndDismissEcmDialog()

        // Verify that AppOp was not granted back
        val mode = callWithShellPermissionIdentity {
            aom.checkOpRawNoThrow(
                AppOpsManager.OPSTR_REQUEST_INSTALL_PACKAGES,
                appUid,
                APP_PACKAGE_NAME,
                /* attributionTag = */ null,
            )
        }
        Assert.assertNotEquals("AppOp should not be allowed", AppOpsManager.MODE_ALLOWED, mode)
    }

    /**
     * Checks whether the underlying platform contains the fix for in-call protected settings.
     *
     * Some test cases in this file requires bug fixes in the Settings app (platform-side).
     * This check is required because the Permission MTS/CTS can be run against platform builds
     * where the fix might not be present.
     */
    private fun hasSettingsInCallProtectionFix(): Boolean {
        // At least Android 17 QPR2 (26Q4)
        if (Build.VERSION.SDK_INT_FULL >= Build.VERSION_CODES_FULL.CINNAMON_BUN_2) {
            return true
        }

        // For earlier platform releases, verify the backported security patch date
        return Build.VERSION.SECURITY_PATCH.compareTo(IN_CALL_ECM_SETTINGS_SECURITY_PATCH_DATE) >= 0
    }

    /**
     * Launches the "Install unknown apps" settings page for the helper test package.
     */
    private fun launchInstallUnknownAppsSettings() {
        val intent =
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                data = Uri.parse("package:$APP_PACKAGE_NAME")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            }
        context.startActivity(intent)
    }

    /**
     * Verifies that the in-call restriction dialog appears on screen, and dismisses it.
     */
    private fun verifyAndDismissEcmDialog() {
        val dialogSelector =
            By.text(getPermissionControllerString("enhanced_confirmation_phone_state_dialog_title"))
        val dialogNode = uiDevice.wait(Until.findObject(dialogSelector), UI_TIMEOUT_MS)
        Assert.assertNotNull("Restricted Setting dialog was not shown during call", dialogNode)

        clickECMAlertDialogOKButton(waitForWindowTransition = false)
    }

    /**
     * UI presentation style for setting screens:
     * - [SWITCH]: Legacy View-based Settings UI using a toggle switch preference.
     * - [RADIO]: Modern Jetpack Compose SPA Settings UI using a 2-option Radio preference group.
     */
    private enum class SettingUiType {
        SWITCH,
        RADIO,
    }

    /**
     * Determines whether the active screen renders the legacy or the modern UI.
     */
    private fun detectSettingUiType(): SettingUiType {
        val switchTitle = getSettingsString("external_source_switch_title")
        val alwaysAllowText = getSettingsString("external_source_always_allow")
        val askText = getSettingsString("external_source_ask_every_time")

        // Wait for one of the recognized differentiating elements to show up on screen before proceeding
        val elementFound = uiDevice.wait({
            (switchTitle != null && it.hasObject(By.text(switchTitle))) ||
                (alwaysAllowText != null && it.hasObject(By.text(alwaysAllowText))) ||
                (askText != null && it.hasObject(By.text(askText))) ||
                findRestrictionOverlayButton() != null
        }, UI_TIMEOUT_MS) ?: false

        if (!elementFound) {
            throw AssertionError("Timed out waiting for Install unknown apps screen to load")
        }

        // Check for legacy View-based Switch UI ("Allow from this source")
        if (switchTitle != null && uiDevice.hasObject(By.text(switchTitle))) {
            return SettingUiType.SWITCH
        }

        // Check for Jetpack Compose Radio UI ("Always allow" / "Ask every time")
        val hasRadio =
            (alwaysAllowText != null && uiDevice.hasObject(By.text(alwaysAllowText))) ||
                (askText != null && uiDevice.hasObject(By.text(askText))) ||
                findRestrictionOverlayButton() != null
        if (hasRadio) {
            return SettingUiType.RADIO
        }

        throw AssertionError("Setting UI type cannot be determined on screen")
    }

    /**
     * Checks whether the "Install unknown apps" setting is in the allowed (ON) state.
     *
     * Restricted state is considered not allowed (OFF)
     */
    private fun isInstallUnknownAppsAllowed(): Boolean {
        return when (detectSettingUiType()) {
            SettingUiType.SWITCH -> isSwitchSettingAllowed()
            SettingUiType.RADIO -> isRadioSettingAllowed()
        }
    }

    /**
     * Taps the setting control in an attempt to change its state to [targetAllowed].
     */
    private fun attemptSetInstallUnknownAppsAllowed(targetAllowed: Boolean) {
        when (detectSettingUiType()) {
            SettingUiType.SWITCH -> toggleSwitchSetting(targetAllowed)
            SettingUiType.RADIO -> selectRadioSetting(targetAllowed)
        }
    }

    private fun isSwitchSettingAllowed(): Boolean {
        val switchNode = findPreferenceWidget("external_source_switch_title")
        return switchNode.isChecked || switchNode.isSelected
    }

    private fun toggleSwitchSetting(targetAllowed: Boolean) {
        val switchNode = findPreferenceWidget("external_source_switch_title")
        val currentAllowed = switchNode.isChecked || switchNode.isSelected
        Assert.assertNotEquals(
            "The toggle is already set to the desired state", currentAllowed, targetAllowed)
        switchNode.click()
        uiDevice.waitForIdle()
    }

    private fun isRadioSettingAllowed(): Boolean {
        // 1. If "Always allow" option is checked -> return true
        val alwaysAllowText = getSettingsString("external_source_always_allow")
        if (alwaysAllowText != null && uiDevice.hasObject(By.text(alwaysAllowText))) {
            val alwaysAllowNode = findPreferenceWidget("external_source_always_allow")
            if (alwaysAllowNode.isSelected || alwaysAllowNode.isChecked) {
                return true
            }
        }

        // 2. If "Ask every time" option is checked -> return false
        val askText = getSettingsString("external_source_ask_every_time")
        if (askText != null && uiDevice.hasObject(By.text(askText))) {
            val askNode = findPreferenceWidget("external_source_ask_every_time")
            if (askNode.isSelected || askNode.isChecked) {
                return false
            }
        }

        // 3. When the setting is restricted by ECM, "Ask every time" option is checked but the
        // entire preference group is wrapped in an overlay Button (RestrictionWrapper), hiding the
        // inner TextViews from the accessibility tree. The presence of this overlay button
        // is used as the indicator instead. -> return false
        if (findRestrictionOverlayButton() != null) {
            return false
        }

        throw AssertionError("Unable to determine the radio setting state on screen")
    }

    /**
     * Selects the radio setting option corresponding to [targetAllowed].
     */
    private fun selectRadioSetting(targetAllowed: Boolean) {
        val overlayButton = findRestrictionOverlayButton()
        if (overlayButton != null) {
            if (!targetAllowed) {
                throw AssertionError(
                    "Setting is already restricted (disabled) by ECM overlay; cannot set to false"
                )
            }
            // When the setting is restricted, tapping the overlay button triggers the ECM dialog
            overlayButton.click()
            uiDevice.waitForIdle()
            return
        }

        val currentAllowed = isRadioSettingAllowed()
        Assert.assertNotEquals(
            "The radio option is already set to the desired state", currentAllowed, targetAllowed)

        val radioNode = findPreferenceWidget(
            if (targetAllowed) {
                "external_source_always_allow"
            } else {
                "external_source_ask_every_time"
            }
        )
        radioNode.click()
        uiDevice.waitForIdle()
    }

    /**
     * Locates the transparent Button overlay representing the restricted state in the radio UI.
     *
     * In the modern settings UI (Jetpack Compose SPA), when restricted by ECM, a Box with
     * `Modifier.matchParentSize().clickable(role = Role.Button)` is layered on top of the radio
     * preferences to intercept clicks and trigger the ECM dialog.
     *
     * Because Compose merges semantics for `Role.Button`, this overlay is exposed to UI Automator
     * as an anonymous `android.widget.Button` (with no text and no content description) covering
     * the entire preference group.
     */
    private fun findRestrictionOverlayButton(): UiObject2? {
        val titleText = getSettingsString("install_other_apps") ?: return null
        val titleNode = uiDevice.findObject(By.text(titleText)) ?: return null
        val titleBottom = titleNode.visibleBounds.bottom

        val buttons = uiDevice.findObjects(By.clazz("android.widget.Button").clickable(true))
        return buttons.firstOrNull { btn ->
            val bounds = btn.visibleBounds
            // The overlay is positioned in the content area below the top app bar / title,
            // having no visible text label or accessible content description.
            bounds.top >= titleBottom &&
                btn.text.isNullOrEmpty() &&
                btn.contentDescription.isNullOrEmpty()
        }
    }

    /**
     * Locates the actionable preference control associated with [resName].
     *
     * In accessibility hierarchies (both legacy View and Jetpack Compose SPA), resolving a
     * preference by its text label initially finds the inner TextView rather than the toggle
     * switch or the radio button.
     *
     * This helper traverses up the parent container hierarchy to locate a checkable widget
     * (e.g. Switch, Radio button) for accurate state inspection, or falls back to a clickable
     * row container / text object.
     */
    private fun findPreferenceWidget(resName: String): UiObject2 {
        val text = getSettingsString(resName)
            ?: throw AssertionError("String resource '$resName' not found in Settings package")
        val textObj = uiDevice.wait(Until.findObject(By.text(text)), UI_TIMEOUT_MS)
            ?: throw AssertionError("Widget with text '$text' ($resName) not found on screen")

        var current: UiObject2? = textObj
        while (current != null) {
            // 1. Direct checkable (Compose toggleable/selectable row or RadioButton)
            if (current.isCheckable) {
                return current
            }
            // 2. Inner checkable child (AndroidX Switch, SwitchCompat, CompoundButton)
            val checkable = current.findObject(By.checkable(true))
            if (checkable != null) {
                return checkable
            }
            // 3. Clickable preference row boundary (stops traversal at the preference container,
            // preventing traversal into parent list containers like RecyclerView or LazyColumn)
            if (current.isClickable) {
                return current
            }
            current = current.parent
        }
        return textObj
    }

    private val settingsPackageName: String? by lazy {
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
            data = Uri.parse("package:$APP_PACKAGE_NAME")
        }.resolveActivity(packageManager)?.packageName
            ?: Intent(Settings.ACTION_SETTINGS).resolveActivity(packageManager)?.packageName
    }

    private val settingsResources: Resources? by lazy {
        settingsPackageName?.let { pkg ->
            try {
                packageManager.getResourcesForApplication(pkg)
            } catch (e: PackageManager.NameNotFoundException) {
                null
            }
        }
    }

    /**
     * Resolves a localized string resource dynamically from the Settings application package.
     *
     * Hardcoded strings break tests when run on non-English system locales. Since CTS test packages
     * cannot directly access internal R resources from other system applications at compile time,
     * this helper retrieves the Settings package's resources at runtime using its resource
     * identifier name.
     */
    private fun getSettingsString(resName: String): String? {
        val pkg = settingsPackageName ?: return null
        val res = settingsResources ?: return null
        val resId = res.getIdentifier(resName, "string", pkg)
        return if (resId != 0) res.getString(resId) else null
    }
}
