/*
 * Copyright (C) 2023 The Android Open Source Project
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

import android.Manifest
import android.app.Instrumentation
import android.app.UiAutomation
import android.app.compat.CompatChanges
import android.content.AttributionSource
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Resources
import android.hardware.camera2.CameraManager
import android.os.Build
import android.os.Process
import android.os.SystemClock
import android.os.SystemProperties
import android.permission.PermissionManager
import android.permission.cts.MtsIgnore
import android.platform.test.annotations.AsbSecurityTest
import android.platform.test.rule.ScreenRecordRule
import android.provider.DeviceConfig
import android.provider.Settings
import android.server.wm.WindowManagerStateHelper
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.test.filters.FlakyTest
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.UiSelector
import androidx.test.uiautomator.Until
import com.android.compatibility.common.util.CddTest
import com.android.compatibility.common.util.DisableAnimationRule
import com.android.compatibility.common.util.FeatureUtil
import com.android.compatibility.common.util.SystemUtil.callWithShellPermissionIdentity
import com.android.compatibility.common.util.SystemUtil.eventually
import com.android.compatibility.common.util.SystemUtil.runShellCommand
import com.android.compatibility.common.util.SystemUtil.runShellCommandOrThrow
import com.android.compatibility.common.util.SystemUtil.runWithShellPermissionIdentity
import com.android.compatibility.common.util.UiAutomatorUtils2
import com.android.compatibility.common.util.UiAutomatorUtils2.assertWithUiDump
import com.android.compatibility.common.util.UserHelper
import com.android.modules.utils.build.SdkLevel
import com.android.sts.common.util.StsExtraBusinessLogicTestCase
import java.util.regex.Pattern
import org.junit.After
import org.junit.Assert
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

private const val APK_PATH =
    "/data/local/tmp/cts-permissionui/CtsAppThatAccessesMicAndCameraPermission.apk"
private const val APP_LABEL = "CtsCameraMicAccess"
private const val APP_PKG = "android.permissionui.cts.appthataccessescameraandmic"
private const val SHELL_PKG = "com.android.shell"
private const val USE_CAMERA = "use_camera"
private const val USE_MICROPHONE = "use_microphone"
private const val USE_HOTWORD = "use_hotword"
private const val FINISH_EARLY = "finish_early"
private const val USE_INTENT_ACTION = "test.action.USE_CAMERA_OR_MIC"
private const val PRIVACY_CHIP_ID = "com.android.systemui:id/privacy_chip"
private const val XR_PRIVACY_CHIP_BUTTON_ID = "com.android.systemui:id/privacy_indicator_button"
private const val PRIVACY_ITEM_ID = "com.android.systemui:id/privacy_item"
private const val INDICATORS_FLAG = "camera_mic_icons_enabled"
private const val WEAR_MIC_LABEL = "Microphone"
private const val PERMISSION_INDICATORS_NOT_PRESENT = 162547999L
private const val IDLE_TIMEOUT_MILLIS: Long = 2000
private const val TIMEOUT_MILLIS: Long = 20000
private const val TV_MIC_INDICATOR_WINDOW_TITLE = "MicrophoneCaptureIndicator"
private const val MIC_LABEL_NAME = "microphone_toggle_label_qs"
private const val CAMERA_LABEL_NAME = "camera_toggle_label_qs"
private val HOTWORD_DETECTION_SERVICE_REQUIRED =
    SystemProperties.getBoolean("ro.hotword.detection_service_required", false)

@SdkSuppress(minSdkVersion = Build.VERSION_CODES.S, codeName = "S")
@ScreenRecordRule.ScreenRecord
@FlakyTest
class CameraMicIndicatorsPermissionTest : StsExtraBusinessLogicTestCase {
    private val instrumentation: Instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context = instrumentation.context
    private val uiAutomation: UiAutomation = instrumentation.uiAutomation
    private val uiDevice: UiDevice = UiDevice.getInstance(instrumentation)
    private val packageManager: PackageManager = context.packageManager
    private val permissionManager: PermissionManager =
        context.getSystemService(PermissionManager::class.java)!!

    private val isTv = packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
    private val isCar = packageManager.hasSystemFeature(PackageManager.FEATURE_AUTOMOTIVE)
    private val isWatch = packageManager.hasSystemFeature(PackageManager.FEATURE_WATCH)
    private val originalCameraLabel =
        packageManager
            .getPermissionGroupInfo(Manifest.permission_group.CAMERA, 0)
            .loadLabel(packageManager)
            .toString()
    private val originalMicLabel =
        packageManager
            .getPermissionGroupInfo(Manifest.permission_group.MICROPHONE, 0)
            .loadLabel(packageManager)
            .toString()
    private val cameraLabel = originalCameraLabel.lowercase()
    private val micLabel = originalMicLabel.lowercase()
    private var screenTimeoutBeforeTest: Long = 0L
    private val windowManagerStateHelper = WindowManagerStateHelper()
    private lateinit var carMicPrivacyChipId: String
    private lateinit var carCameraPrivacyChipId: String

    @get:Rule val disableAnimationRule = DisableAnimationRule()

    @get:Rule val screenRecordRule = ScreenRecordRule(false, false)

    constructor() : super()

    companion object {
        private const val AUTO_MIC_INDICATOR_DISMISSAL_TIMEOUT_MS = 30_000L
        const val SAFETY_CENTER_ENABLED = "safety_center_is_enabled"
        const val DELAY_MILLIS = 3000L
        private val TAG = CameraMicIndicatorsPermissionTest::class.java.simpleName
    }

    private val safetyCenterEnabled = callWithShellPermissionIdentity {
        DeviceConfig.getString(
            DeviceConfig.NAMESPACE_PRIVACY,
            SAFETY_CENTER_ENABLED,
            false.toString(),
        )!!
    }

    private val expandedPrivacyIndicatorsEnabled = callWithShellPermissionIdentity {
        DeviceConfig.getBoolean(
            DeviceConfig.NAMESPACE_SYSTEMUI,
            "com.android.systemui.expanded_privacy_indicators_on_large_screen",
            false,
        )
    }

    private fun uninstall() {
        val output = runShellCommand("pm uninstall $APP_PKG").trim()
        assertEquals("Success", output)
    }

    private fun install() {
        val output = runShellCommandOrThrow("pm install -g $APK_PATH").trim()
        assertEquals("Success", output)
    }

    @Before
    fun setUp() {
        // Skip the tests as Camera and Mic are not supported for visible background users.
        assumeFalse(isCar && UserHelper(context).isVisibleBackgroundUser())
        runWithShellPermissionIdentity {
            screenTimeoutBeforeTest =
                Settings.System.getLong(context.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT)
            Settings.System.putLong(
                context.contentResolver,
                Settings.System.SCREEN_OFF_TIMEOUT,
                1800000L,
            )
        }

        uiDevice.wakeUp()
        runShellCommand(instrumentation, "wm dismiss-keyguard")
        windowManagerStateHelper.waitAndAssertKeyguardGone()
        uiDevice.wait(Until.findObject(By.text("Close")), 1500)?.click()
        // If the change Id is not present, then isChangeEnabled will return true. To bypass this,
        // the change is set to "false" if present.
        assumeFalse(
            "feature not present on this device",
            callWithShellPermissionIdentity {
                CompatChanges.isChangeEnabled(PERMISSION_INDICATORS_NOT_PRESENT, Process.SYSTEM_UID)
            },
        )
        install()
    }

    @After
    fun tearDown() {
        // Skip the tests as Camera and Mic are not supported for visible background users.
        if (isCar && UserHelper(context).isVisibleBackgroundUser()) {
            return
        }
        uninstall()
        if (isCar) {
            // Deselect the indicator since it persists otherwise
            pressBack()
        }
        eventually(
            { assertIndicatorsShown(false, false, false) },
            AUTO_MIC_INDICATOR_DISMISSAL_TIMEOUT_MS,
        )
        runWithShellPermissionIdentity {
            Settings.System.putLong(
                context.contentResolver,
                Settings.System.SCREEN_OFF_TIMEOUT,
                screenTimeoutBeforeTest,
            )
        }
        changeSafetyCenterFlag(safetyCenterEnabled)
        if (!isTv) {
            pressBack()
            pressBack()
        }
        pressHome()
        pressHome()
    }

    private fun openApp(
        useMic: Boolean,
        useCamera: Boolean,
        useHotword: Boolean,
        finishEarly: Boolean = false,
    ) {
        context.startActivity(
            Intent(USE_INTENT_ACTION).apply {
                putExtra(USE_CAMERA, useCamera)
                putExtra(USE_MICROPHONE, useMic)
                putExtra(USE_HOTWORD, useHotword)
                putExtra(FINISH_EARLY, finishEarly)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        )
    }

    @Test
    @CddTest(requirement = "9.8.2/H-5-1,T-5-1,A-2-1")
    fun testCameraIndicator() {
        // If camera is not available skip the test
        assumeTrue(packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY))
        val manager = context.getSystemService(CameraManager::class.java)!!
        assumeTrue(manager.cameraIdList.isNotEmpty())
        changeSafetyCenterFlag(false.toString())
        assumeSafetyCenterDisabled()
        testCameraAndMicIndicator(useMic = false, useCamera = true)
    }

    @Test
    @CddTest(requirement = "9.8.2/H-4-1,T-4-1,A-1-1")
    fun testMicIndicator() {
        changeSafetyCenterFlag(false.toString())
        assumeSafetyCenterDisabled()
        testCameraAndMicIndicator(useMic = true, useCamera = false)
    }

    @Test
    @AsbSecurityTest(cveBugId = [258672042])
    @MtsIgnore(bugId = 351903707)
    fun testMicIndicatorWithManualFinishOpStillShows() {
        testCameraAndMicIndicator(
            useMic = true,
            useCamera = false,
            finishEarly = true,
            safetyCenterEnabled = getSafetyCenterEnabled(),
        )
    }

    @Test
    @CddTest(requirement = "9.8.2/H-4-1,T-4-1,A-1-1")
    fun testHotwordIndicatorBehavior() {
        changeSafetyCenterFlag(false.toString())
        assumeSafetyCenterDisabled()
        testCameraAndMicIndicator(useMic = false, useCamera = false, useHotword = true)
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.TIRAMISU, codeName = "Tiramisu")
    fun testChainUsageWithOtherUsage() {
        // TV has only the mic icon
        assumeFalse(isTv)
        // Car has separate panels for mic and camera for now.
        // TODO(b/218788634): enable this test for car once the new camera indicator is implemented.
        assumeFalse(isCar)
        // If camera is not available skip the test
        assumeTrue(packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY))
        changeSafetyCenterFlag(false.toString())
        assumeSafetyCenterDisabled()
        testCameraAndMicIndicator(useMic = false, useCamera = true, chainUsage = true)
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.TIRAMISU, codeName = "Tiramisu")
    fun testSafetyCenterCameraIndicator() {
        assumeFalse(isTv)
        assumeFalse(isCar)
        val manager = context.getSystemService(CameraManager::class.java)!!
        assumeTrue(manager.cameraIdList.isNotEmpty())
        changeSafetyCenterFlag(true.toString())
        assumeSafetyCenterEnabled()
        testCameraAndMicIndicator(useMic = false, useCamera = true, safetyCenterEnabled = true)
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.TIRAMISU, codeName = "Tiramisu")
    fun testSafetyCenterMicIndicator() {
        assumeFalse(isTv)
        assumeFalse(isCar)
        changeSafetyCenterFlag(true.toString())
        assumeSafetyCenterEnabled()
        testCameraAndMicIndicator(useMic = true, useCamera = false, safetyCenterEnabled = true)
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.TIRAMISU, codeName = "Tiramisu")
    fun testSafetyCenterHotwordIndicatorBehavior() {
        assumeFalse(isTv)
        assumeFalse(isCar)
        assumeTrue(HOTWORD_DETECTION_SERVICE_REQUIRED)
        changeSafetyCenterFlag(true.toString())
        assumeSafetyCenterEnabled()
        testCameraAndMicIndicator(
            useMic = false,
            useCamera = false,
            useHotword = true,
            safetyCenterEnabled = true,
        )
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.TIRAMISU, codeName = "Tiramisu")
    fun testSafetyCenterChainUsageWithOtherUsage() {
        assumeFalse(isTv)
        assumeFalse(isCar)
        changeSafetyCenterFlag(true.toString())
        assumeSafetyCenterEnabled()
        testCameraAndMicIndicator(
            useMic = false,
            useCamera = true,
            chainUsage = true,
            safetyCenterEnabled = true,
        )
    }

    private fun testCameraAndMicIndicator(
        useMic: Boolean,
        useCamera: Boolean,
        useHotword: Boolean = false,
        chainUsage: Boolean = false,
        safetyCenterEnabled: Boolean = false,
        finishEarly: Boolean = false,
    ) {
        Log.d(
            TAG,
            "testCameraAndMicIndicator useMic=$useMic useCamera=$useCamera " +
                "safetyCenterEnabled=$safetyCenterEnabled finishEarly=$finishEarly",
        )
        // If camera is not available skip the test
        if (useCamera) {
            assumeTrue(packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY))
        }

        // The Privacy Indicator on Desktop looks differently.
        // TODO(477033488): Update the test to support the Desktop Privacy Indicator.
        assumeFalse("Desktop AV controls popup feature enabled", expandedPrivacyIndicatorsEnabled)
        var chainAttribution: AttributionSource? = null
        openApp(useMic, useCamera, useHotword, finishEarly)
        try {
            eventually {
                val appView =
                    if (isWatch) {
                        // Title is disabled by default on watch apps
                        uiDevice.findObject(UiSelector().packageName(APP_PKG))
                    } else {
                        uiDevice.findObject(UiSelector().textContains(APP_LABEL))
                    }

                assertWithUiDump {
                    assertTrue("View with text $APP_LABEL not found", appView.exists())
                }
            }
            if (chainUsage) {
                chainAttribution = createChainAttribution()
                runWithShellPermissionIdentity {
                    val ret =
                        permissionManager.checkPermissionForStartDataDelivery(
                            Manifest.permission.RECORD_AUDIO,
                            chainAttribution!!,
                            "",
                        )
                    assertEquals(PermissionManager.PERMISSION_GRANTED, ret)
                }
            }

            Log.d(TAG, "assert to make sure Indicators are displayed")
            assertIndicatorsShown(useMic, useCamera, useHotword, chainUsage, safetyCenterEnabled)

            if (finishEarly) {
                // Assert that the indicator doesn't go away
                var failed = false
                try {
                    // Check if the indicator has gone away. This will throw an exception if the
                    // indicator is still present
                    Log.d(TAG, "checking on indicators again")
                    assertIndicatorsShown(false, false, false)
                    Log.d(TAG, "indicators are gone")
                    // If we successfully asserted that the indicator went away, fail the test
                    failed = true
                } catch (t: Throwable) {
                    Log.d(TAG, "indicators are continuing to show")
                    // expected
                }
                if (failed) {
                    assertWithUiDump { Assert.fail("Expected the indicator to remain present") }
                }
            }
        } finally {
            if (chainAttribution != null) {
                runWithShellPermissionIdentity {
                    permissionManager.finishDataDelivery(
                        Manifest.permission.RECORD_AUDIO,
                        chainAttribution,
                    )
                }
            }
        }
    }

    private fun assertIndicatorsShown(
        useMic: Boolean,
        useCamera: Boolean,
        useHotword: Boolean = false,
        chainUsage: Boolean = false,
        safetyCenterEnabled: Boolean = false,
    ) {
        if (isTv) {
            assertTvIndicatorsShown(useMic, useCamera, useHotword)
        } else if (isCar) {
            assertCarIndicatorsShown(useMic, useCamera, useHotword, chainUsage)
        } else if (isWatch) {
            assertWatchIndicatorsShown(useMic, useCamera, useHotword)
        } else if (FeatureUtil.isXrHeadset()) {
            assertXrIndicatorsShown(useMic, useCamera, useHotword, chainUsage)
        } else {
            uiDevice.openQuickSettings()
            val micInUse =
                if (SdkLevel.isAtLeastU() && HOTWORD_DETECTION_SERVICE_REQUIRED) {
                    useMic || useHotword
                } else {
                    useMic
                }
            if (!micInUse && !useCamera) {
                // We're asserting the indicator is gone. Wait up to IDLE_TIMEOUT after the quick
                // settings is opened to see if we find the indicator, so we don't automatically
                // assert the indicator is gone, just because we didn't open quick settings fast
                // enough.
                UiAutomatorUtils2.waitFindObjectOrNull(By.res(PRIVACY_CHIP_ID), IDLE_TIMEOUT_MILLIS)
            }
            assertPrivacyChipAndIndicatorsPresent(
                micInUse,
                useCamera,
                chainUsage,
                safetyCenterEnabled,
            )
            uiDevice.pressBack()
        }
    }

    private fun assertWatchIndicatorsShown(
        useMic: Boolean,
        useCamera: Boolean,
        useHotword: Boolean,
    ) {
        if (useMic || useHotword || (!useMic && !useCamera && !useHotword)) {
            val iconView = UiAutomatorUtils2.waitFindObjectOrNull(By.descContains(WEAR_MIC_LABEL))
            if (useMic) {
                assertNotNull("Did not find mic chip", iconView)
            } else {
                assertNull("Found mic chip, but did not expect to", iconView)
                // waitFindObject leaves the watch on the notification screen
                pressBack()
            }
        }
    }

    private fun assertTvIndicatorsShown(useMic: Boolean, useCamera: Boolean, useHotword: Boolean) {
        if (useMic || useHotword || (!useMic && !useCamera && !useHotword)) {
            eventually {
                val found =
                    WindowManagerStateHelper().waitFor(
                        "Waiting for the mic indicator window to come up"
                    ) {
                        it.containsWindow(TV_MIC_INDICATOR_WINDOW_TITLE) &&
                            it.isWindowVisible(TV_MIC_INDICATOR_WINDOW_TITLE)
                    }
                if (useMic) {
                    assertTrue("Did not find chip", found)
                } else {
                    assertFalse("Found chip, but did not expect to", found)
                }
            }
        }
        if (useCamera) {
            // There is no camera indicator on TVs.
        }
    }

    private fun assertCarIndicatorsShown(
        useMic: Boolean,
        useCamera: Boolean,
        useHotword: Boolean,
        chainUsage: Boolean,
    ) {
        eventually {
            // Ensure the privacy chip is present (or not)
            carMicPrivacyChipId = context.getString(R.string.car_mic_privacy_chip_id)
            carCameraPrivacyChipId = context.getString(R.string.car_camera_privacy_chip_id)
            var micPrivacyChip = uiDevice.findObject(By.res(carMicPrivacyChipId))
            var cameraPrivacyChip = uiDevice.findObject(By.res(carCameraPrivacyChipId))
            if (useMic) {
                assertNotNull("Did not find mic chip", micPrivacyChip)
                // Click to chip to show the panel.
                micPrivacyChip.click()
            } else if (useCamera) {
                assertNotNull("Did not find camera chip", cameraPrivacyChip)
                // Click to chip to show the panel.
                cameraPrivacyChip.click()
            } else {
                assertNull("Found mic chip, but did not expect to", micPrivacyChip)
                assertNull("Found camera chip, but did not expect to", cameraPrivacyChip)
            }
        }

        eventually {
            if (chainUsage) {
                // Not applicable for car
                assertChainMicAndOtherCameraUsed(false)
                return@eventually
            }
            if (useMic) {
                // There should be a mic privacy panel after mic privacy chip is clicked
                val micLabelView = uiDevice.findObject(UiSelector().textContains(micLabel))
                assertTrue("View with text $micLabel not found", micLabelView.exists())
                val appView = uiDevice.findObject(UiSelector().textContains(APP_LABEL))
                assertTrue("View with text $APP_LABEL not found", appView.exists())
            } else if (useCamera) {
                // There should be a camera privacy panel after camera privacy chip is clicked
                val cameraLabelView = uiDevice.findObject(UiSelector().textContains(cameraLabel))
                assertTrue("View with text $cameraLabel not found", cameraLabelView.exists())
                val appView = uiDevice.findObject(UiSelector().textContains(APP_LABEL))
                assertTrue("View with text $APP_LABEL not found", appView.exists())
            } else {
                // There should be no privacy panel when using hot word
                val micLabelView = uiDevice.findObject(UiSelector().textContains(micLabel))
                assertFalse(
                    "View with text $micLabel found, but did not expect to",
                    micLabelView.exists(),
                )
                val cameraLabelView = uiDevice.findObject(UiSelector().textContains(cameraLabel))
                assertFalse(
                    "View with text $cameraLabel found, but did not expect to",
                    cameraLabelView.exists(),
                )
                val appView = uiDevice.findObject(UiSelector().textContains(APP_LABEL))
                assertFalse(
                    "View with text $APP_LABEL found, but did not expect to",
                    appView.exists(),
                )
            }
        }
    }

    private fun assertXrIndicatorsShown(
        useMic: Boolean,
        useCamera: Boolean,
        useHotword: Boolean,
        chainUsage: Boolean,
    ) {
        // Ensure the privacy chip is present
        if (useCamera || useMic) {
            eventually {
                val privacyChip =
                    UiAutomatorUtils2.waitFindObjectOrNull(By.res(XR_PRIVACY_CHIP_BUTTON_ID))
                assertNotNull("view with id $PRIVACY_CHIP_ID not found", privacyChip)
                privacyChip.click()
            }
        } else {
            val privacyChip =
                UiAutomatorUtils2.waitFindObjectOrNull(By.res(XR_PRIVACY_CHIP_BUTTON_ID))
            assertNull("Expected not to find view with id $PRIVACY_CHIP_ID", privacyChip)
            return
        }

        eventually {
            if (chainUsage) {
                assertChainMicAndOtherCameraUsed(false)
                return@eventually
            }
            if (useMic) {
                val iconView = waitFindObject(By.descContains(micLabel))
                assertNotNull("View with description '$micLabel' not found", iconView)
            }
            if (useCamera) {
                val iconView = waitFindObject(By.descContains(cameraLabel))
                assertNotNull("View with description '$cameraLabel' not found", iconView)
            }
            var appView = waitFindObject(By.textContains(APP_LABEL))
            assertNotNull("View with text $APP_LABEL not found", appView)
        }
    }

    private fun assertPrivacyChipAndIndicatorsPresent(
        useMic: Boolean,
        useCamera: Boolean,
        chainUsage: Boolean,
        safetyCenterEnabled: Boolean = false,
    ) {
        // Ensure the privacy chip is present
        if (useCamera || useMic) {
            eventually {
                val privacyChip = UiAutomatorUtils2.waitFindObjectOrNull(By.res(PRIVACY_CHIP_ID))
                assertWithUiDump {
                    assertNotNull("view with id $PRIVACY_CHIP_ID not found", privacyChip)
                }
                privacyChip.click()
            }
        } else {
            Log.d(TAG, "waiting for PRIVACY_CHIP_ID to disappear")
            assertWithUiDump { UiAutomatorUtils2.waitUntilObjectGone(By.res(PRIVACY_CHIP_ID)) }
            return
        }

        eventually {
            if (chainUsage) {
                assertChainMicAndOtherCameraUsed(safetyCenterEnabled)
                return@eventually
            }
            if (useMic) {
                if (safetyCenterEnabled) {
                    assertSafetyCenterMicViewNotNull()
                } else {
                    val iconView = waitFindObject(By.descContains(micLabel))
                    assertWithUiDump {
                        assertNotNull("View with description '$micLabel' not found", iconView)
                    }
                }
            }
            if (useCamera) {
                if (safetyCenterEnabled) {
                    assertSafetyCenterCameraViewNotNull()
                } else {
                    val iconView = waitFindObject(By.descContains(cameraLabel))
                    assertWithUiDump {
                        assertNotNull("View with description '$cameraLabel' not found", iconView)
                    }
                }
            }
            var appView = waitFindObject(By.textContains(APP_LABEL))
            assertWithUiDump { assertNotNull("View with text $APP_LABEL not found", appView) }
        }
        uiDevice.pressBack()
    }

    private fun createChainAttribution(): AttributionSource? {
        var attrSource: AttributionSource? = null
        runWithShellPermissionIdentity {
            try {
                val appUid = packageManager.getPackageUid(APP_PKG, 0)
                val childAttribution = AttributionSource(appUid, APP_PKG, null)
                val attribution =
                    AttributionSource(
                        Process.myUid(),
                        context.packageName,
                        null,
                        null,
                        permissionManager.registerAttributionSource(childAttribution),
                    )
                attrSource = permissionManager.registerAttributionSource(attribution)
            } catch (e: PackageManager.NameNotFoundException) {
                Assert.fail("Expected to find a UID for $APP_LABEL")
            }
        }
        return attrSource
    }

    private fun assertChainMicAndOtherCameraUsed(safetyCenterEnabled: Boolean) {
        val shellLabel =
            try {
                context.packageManager
                    .getApplicationInfo(SHELL_PKG, 0)
                    .loadLabel(context.packageManager)
                    .toString()
            } catch (e: PackageManager.NameNotFoundException) {
                "Did not find shell package"
            }

        if (safetyCenterEnabled) {
            assertSafetyCenterMicViewNotNull()
            assertSafetyCenterCameraViewNotNull()
            var shellView = waitFindObject(By.textContains(shellLabel))
            assertNotNull("View with text $shellLabel not found", shellView)
        } else {
            val usageViews = uiDevice.findObjects(By.res(PRIVACY_ITEM_ID))
            assertEquals("Expected two usage views", 2, usageViews.size)

            var appViewCount = 0
            var shellViewCount = 0
            for (privacyItem in usageViews) {
                val privacyItemText = privacyItem.getText() ?: ""
                if (
                    privacyItemText.contains(APP_LABEL) ||
                        privacyItem.findObjects(By.textContains(APP_LABEL)).size > 0
                ) {
                    appViewCount++
                }
                if (
                    privacyItemText.contains(shellLabel) ||
                        privacyItem.findObjects(By.textContains(shellLabel)).size > 0
                ) {
                    shellViewCount++
                }
            }

            assertEquals("Expected two $APP_LABEL view", 2, appViewCount)
            assertEquals("Expected only one shell view", 1, shellViewCount)
        }
    }

    private fun pressBack() {
        uiDevice.pressBack()
    }

    private fun pressHome() {
        uiDevice.pressHome()
    }

    private fun changeSafetyCenterFlag(safetyCenterEnabled: String) {
        runWithShellPermissionIdentity {
            DeviceConfig.setProperty(
                DeviceConfig.NAMESPACE_PRIVACY,
                SAFETY_CENTER_ENABLED,
                safetyCenterEnabled,
                false,
            )
        }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun assumeSafetyCenterEnabled() {
        assumeTrue(getSafetyCenterEnabled())
    }

    private fun assumeSafetyCenterDisabled() {
        assumeFalse(getSafetyCenterEnabled())
    }

    private fun getSafetyCenterEnabled(): Boolean {
        if (!SdkLevel.isAtLeastT()) {
            // Safety Center does not exist below T.
            return false
        }
        val systemResources = Resources.getSystem()
        val resId = systemResources.getIdentifier("config_enableSafetyCenter", "bool", "android")
        val safetyCenterSupported = context.getResources().getBoolean(resId)
        if (!SdkLevel.isAtLeastU()) {
            // On T, Safety Center is controlled by the DeviceConfig flag.
            return safetyCenterSupported && safetyCenterEnabled.toBoolean()
        }
        // On UDC+, Safety Center is no longer controlled by DeviceConfig.
        // The only way it can be disabled is if the OEM suppresses it at the
        // config level using config_enableSafetyCenter.
        return safetyCenterSupported
    }

    protected fun waitFindObject(selector: BySelector): UiObject2? {
        return findObjectWithRetry({ t -> UiAutomatorUtils2.waitFindObject(selector, t) })
    }

    private fun findObjectWithRetry(
        automatorMethod: (timeoutMillis: Long) -> UiObject2?,
        timeoutMillis: Long = TIMEOUT_MILLIS,
    ): UiObject2? {
        val startTime = SystemClock.elapsedRealtime()
        return try {
            automatorMethod(timeoutMillis)
        } catch (e: StaleObjectException) {
            val remainingTime = timeoutMillis - (SystemClock.elapsedRealtime() - startTime)
            if (remainingTime <= 0) {
                throw e
            }
            automatorMethod(remainingTime)
        }
    }

    private fun getPermissionControllerString(resourceName: String): String {
        val permissionControllerPkg = context.packageManager.permissionControllerPackageName
        try {
            val permissionControllerContext =
                context.createPackageContext(permissionControllerPkg, 0)
            val resourceId =
                permissionControllerContext.resources.getIdentifier(
                    resourceName,
                    "string",
                    "com.android.permissioncontroller",
                )
            return permissionControllerContext.getString(resourceId)
        } catch (e: PackageManager.NameNotFoundException) {
            throw RuntimeException(e)
        }
    }

    private fun assertSafetyCenterMicViewNotNull() {
        val safetyCenterMicLabel = getPermissionControllerString(MIC_LABEL_NAME)
        val micView =
            waitFindObject(By.descContains(micLabel))
                ?: waitFindObject(byOneOfText(originalMicLabel, safetyCenterMicLabel))
        assertNotNull(
            "View with text '$originalMicLabel' or '$safetyCenterMicLabel' not found",
            micView,
        )
    }

    private fun assertSafetyCenterCameraViewNotNull() {
        val safetyCenterCameraLabel = getPermissionControllerString(CAMERA_LABEL_NAME)
        val cameraView =
            waitFindObject(By.descContains(cameraLabel))
                ?: waitFindObject(byOneOfText(originalCameraLabel, safetyCenterCameraLabel))
        assertNotNull(
            "View with text '$originalCameraLabel' or '$safetyCenterCameraLabel' not found",
            cameraView,
        )
    }

    private fun byOneOfText(vararg textValues: String) =
        By.text(Pattern.compile(textValues.joinToString(separator = "|") { Pattern.quote(it) }))
}
