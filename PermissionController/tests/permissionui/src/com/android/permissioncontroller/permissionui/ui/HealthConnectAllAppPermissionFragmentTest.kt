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

package com.android.permissioncontroller.permissionui.ui

import android.content.Intent
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import com.android.compatibility.common.util.SystemUtil.eventually
import com.android.compatibility.common.util.SystemUtil.runWithShellPermissionIdentity
import com.android.compatibility.common.util.UiAutomatorUtils2.waitFindObject
import com.android.compatibility.common.util.UiAutomatorUtils2.waitFindObjectOrNull
import com.android.permissioncontroller.permissionui.wakeUpScreen
import org.junit.After
import org.junit.Assert.assertNull
import org.junit.Assume.assumeFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Simple tests for {@link AllAppPermissionsFragment} for Health Connect behaviors Currently, does
 * NOT run on TV.
 *
 * TODO(b/178576541): Adapt and run on TV. Run with: atest HealthConnectAllAppPermissionFragmentTest
 */
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.UPSIDE_DOWN_CAKE, codeName = "UpsideDownCake")
class HealthConnectAllAppPermissionFragmentTest : BasePermissionUiTest() {
    @Before fun assumeNotTelevision() = assumeFalse(isTelevision)

    @Before
    fun wakeScreenUp() {
        wakeUpScreen(targetContext)
    }

    @After
    fun uninstallTestApp() {
        uninstallTestApps()
    }

    @SdkSuppress(
        minSdkVersion = Build.VERSION_CODES.UPSIDE_DOWN_CAKE,
        maxSdkVersion = Build.VERSION_CODES.VANILLA_ICE_CREAM,
    )
    @Test
    fun usedHealthConnectPermissionsAreListed() {
        installTestAppThatUsesHealthConnectPermission()

        startManageAppPermissionsActivity()

        eventually {
            waitFindObject(By.text(HEALTH_CONNECT_LABEL))
            waitFindObject(By.text(HEALTH_CONNECT_PERMISSION_READ_FLOORS_CLIMBED_LABEL))
            waitFindObject(By.text(HEALTH_CONNECT_PERMISSION_READ_STEPS_LABEL))
        }
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.BAKLAVA, codeName = "Baklava")
    @Test
    fun usedHealthConnectPermissionsAreListed_healthFitnessBrand() {
        installTestAppThatUsesHealthConnectPermission()

        startManageAppPermissionsActivity()

        eventually {
            waitFindObject(By.text(HEALTH_FITNESS_LABEL))
            waitFindObject(By.text(HEALTH_CONNECT_PERMISSION_READ_FLOORS_CLIMBED_LABEL))
            waitFindObject(By.text(HEALTH_CONNECT_PERMISSION_READ_STEPS_LABEL))
        }
    }

    @SdkSuppress(
        minSdkVersion = Build.VERSION_CODES.UPSIDE_DOWN_CAKE,
        maxSdkVersion = Build.VERSION_CODES.VANILLA_ICE_CREAM,
    )
    @Test
    fun invalidUngrantedUsedHealthConnectPermissionsAreNotListed() {
        installInvalidTestAppThatUsesHealthConnectPermission()

        startManageAppPermissionsActivity()

        eventually {
            assertNull(waitFindObjectOrNull(By.text(HEALTH_CONNECT_LABEL), TIMEOUT_SHORT))
            assertNull(
                waitFindObjectOrNull(
                    By.text(HEALTH_CONNECT_PERMISSION_READ_FLOORS_CLIMBED_LABEL),
                    TIMEOUT_SHORT,
                )
            )
            assertNull(
                waitFindObjectOrNull(
                    By.text(HEALTH_CONNECT_PERMISSION_READ_STEPS_LABEL),
                    TIMEOUT_SHORT,
                )
            )
        }
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.BAKLAVA, codeName = "Baklava")
    @Test
    fun invalidUngrantedUsedHealthConnectPermissionsAreNotListed_healthFitnessBrand() {
        installInvalidTestAppThatUsesHealthConnectPermission()

        startManageAppPermissionsActivity()

        eventually {
            assertNull(waitFindObjectOrNull(By.text(HEALTH_FITNESS_LABEL), TIMEOUT_SHORT))
            assertNull(
                waitFindObjectOrNull(
                    By.text(HEALTH_CONNECT_PERMISSION_READ_FLOORS_CLIMBED_LABEL),
                    TIMEOUT_SHORT,
                )
            )
            assertNull(
                waitFindObjectOrNull(
                    By.text(HEALTH_CONNECT_PERMISSION_READ_STEPS_LABEL),
                    TIMEOUT_SHORT,
                )
            )
        }
    }

    private fun startManageAppPermissionsActivity() {
        uiDevice.performActionAndWait(
            {
                runWithShellPermissionIdentity {
                    instrumentationContext.startActivity(
                        Intent(Intent.ACTION_MANAGE_APP_PERMISSIONS).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK)
                            putExtra(Intent.EXTRA_PACKAGE_NAME, PERM_USER_PACKAGE)
                        }
                    )
                }
            },
            Until.newWindow(),
            TIMEOUT_SHORT,
        )

        waitFindObject(By.descContains(MORE_OPTIONS)).click()
        waitFindObject(By.text(ALL_PERMISSIONS)).click()
    }

    companion object {
        // Health connect label uses a non breaking space
        private const val HEALTH_CONNECT_LABEL = "Health\u00A0Connect"
        private const val HEALTH_FITNESS_LABEL = "Health, fitness and wellness"
        private const val HEALTH_CONNECT_PERMISSION_READ_FLOORS_CLIMBED =
            "android.permission.health.READ_FLOORS_CLIMBED"
        private const val HEALTH_CONNECT_PERMISSION_READ_FLOORS_CLIMBED_LABEL =
            "Read floors climbed"
        private const val HEALTH_CONNECT_PERMISSION_READ_STEPS_LABEL = "Read steps"

        private const val MORE_OPTIONS = "More options"
        private const val ALL_PERMISSIONS = "All permissions"

        private val TIMEOUT_SHORT = 500L
    }
}
