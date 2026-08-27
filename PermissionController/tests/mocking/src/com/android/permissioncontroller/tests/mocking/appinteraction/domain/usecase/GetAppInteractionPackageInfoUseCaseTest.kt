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

package com.android.permissioncontroller.tests.mocking.appinteraction.domain.usecase

import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Process
import android.platform.test.annotations.RequiresFlagsEnabled
import android.platform.test.flag.junit.DeviceFlagsValueProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import com.android.dx.mockito.inline.extended.ExtendedMockito
import com.android.permissioncontroller.PermissionControllerApplication
import com.android.permissioncontroller.R
import com.android.permissioncontroller.appinteraction.domain.model.v31.AppInteractionPackageInfo
import com.android.permissioncontroller.appinteraction.domain.usecase.GetAppInteractionPackageInfoUseCaseImpl
import com.android.permissioncontroller.tests.mocking.appinteraction.data.repository.FakeAppInteractionRepository
import com.android.permissioncontroller.tests.mocking.pm.data.repository.FakePackageRepository
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mock
import org.mockito.Mockito.`when` as whenever
import org.mockito.MockitoAnnotations
import org.mockito.MockitoSession
import org.mockito.quality.Strictness

/** Unit tests for [GetAppInteractionPackageInfoUseCaseImpl]. */
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.CINNAMON_BUN)
@RequiresFlagsEnabled(
    GetAppInteractionPackageInfoUseCaseTest.FLAG_APP_INTERACTION_ACCESS_CONTROL_ENABLED
)
class GetAppInteractionPackageInfoUseCaseTest {
    @get:Rule val checkFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule()

    @Mock private lateinit var application: PermissionControllerApplication
    @Mock private lateinit var packageIcon: Drawable
    @Mock private lateinit var deviceSettingsIcon: Drawable
    @Mock private lateinit var fallbackDeviceSettingsIcon: Drawable

    private lateinit var packagesAndIcons: Map<String, Drawable>

    private var mockitoSession: MockitoSession? = null

    @Before
    fun setup() {
        MockitoAnnotations.initMocks(this)
        mockitoSession =
            ExtendedMockito.mockitoSession()
                .mockStatic(PermissionControllerApplication::class.java)
                .strictness(Strictness.LENIENT)
                .startMocking()
        ExtendedMockito.doReturn(application).`when` { PermissionControllerApplication.get() }
        whenever(application.getString(R.string.device_assistance_title))
            .thenReturn(DEVICE_SETTINGS_LABEL)
        whenever(application.getDrawable(R.drawable.ic_app_interaction_target_device_settings))
            .thenReturn(fallbackDeviceSettingsIcon)

        packagesAndIcons =
            mapOf(
                TEST_PACKAGE_NAME to packageIcon,
                DEVICE_SETTINGS_PACKAGE_NAME to deviceSettingsIcon,
            )
    }

    @After
    fun finish() {
        mockitoSession?.finishMocking()
    }

    @Test
    fun getAppInteractionPackageInfo_returnsAppInteractionPackageInfo() = runTest {
        val expectedPackageInfo =
            AppInteractionPackageInfo(
                TEST_PACKAGE_NAME,
                TEST_LABEL,
                packageIcon,
                isDeviceAssistancePackage = false,
            )
        val useCase =
            GetAppInteractionPackageInfoUseCaseImpl(
                FakeAppInteractionRepository(),
                FakePackageRepository(
                    packagesAndLabels = packagesAndLabels,
                    packageIcons = packagesAndIcons,
                ),
            )
        val actualPackageInfo = useCase(TEST_PACKAGE_NAME, application, Process.myUserHandle())
        assertThat(actualPackageInfo).isEqualTo(expectedPackageInfo)
    }

    @Test
    fun getAppInteractionPackageInfo_returnsDeviceSettingsPackageInfo() = runTest {
        val expectedPackageInfo =
            AppInteractionPackageInfo(
                DEVICE_SETTINGS_PACKAGE_NAME,
                DEVICE_SETTINGS_LABEL,
                deviceSettingsIcon,
                isDeviceAssistancePackage = true,
            )
        val useCase =
            GetAppInteractionPackageInfoUseCaseImpl(
                FakeAppInteractionRepository(),
                FakePackageRepository(
                    packagesAndLabels = packagesAndLabels,
                    packageIcons = packagesAndIcons,
                    settingsPackageName = DEVICE_SETTINGS_PACKAGE_NAME,
                ),
            )
        val actualPackageInfo =
            useCase(DEVICE_SETTINGS_PACKAGE_NAME, application, Process.myUserHandle())
        assertThat(actualPackageInfo).isEqualTo(expectedPackageInfo)
    }

    @Test
    fun getAppInteractionPackageInfo_returnsDeviceAssistancePackageInfo() = runTest {
        val expectedPackageInfo =
            AppInteractionPackageInfo(
                ORIGINAL_DEVICE_SETTINGS_PACKAGE_NAME,
                DEVICE_SETTINGS_LABEL,
                deviceSettingsIcon,
                isDeviceAssistancePackage = true,
            )
        val useCase =
            GetAppInteractionPackageInfoUseCaseImpl(
                FakeAppInteractionRepository(
                    deviceAssistancePackageNames = listOf(ORIGINAL_DEVICE_SETTINGS_PACKAGE_NAME)
                ),
                FakePackageRepository(
                    packagesAndLabels = packagesAndLabels,
                    packageIcons = packagesAndIcons,
                    settingsPackageName = DEVICE_SETTINGS_PACKAGE_NAME,
                ),
            )
        val actualPackageInfo =
            useCase(ORIGINAL_DEVICE_SETTINGS_PACKAGE_NAME, application, Process.myUserHandle())
        assertThat(actualPackageInfo).isEqualTo(expectedPackageInfo)
    }

    @Test
    fun getAppInteractionPackageInfo_getSettingsPackageNameNull_returnsDeviceSettingsPackageInfo() =
        runTest {
            val expectedPackageInfo =
                AppInteractionPackageInfo(
                    DEVICE_SETTINGS_PACKAGE_NAME,
                    DEVICE_SETTINGS_LABEL,
                    fallbackDeviceSettingsIcon,
                    isDeviceAssistancePackage = true,
                )
            val useCase =
                GetAppInteractionPackageInfoUseCaseImpl(
                    FakeAppInteractionRepository(),
                    FakePackageRepository(
                        packagesAndLabels = packagesAndLabels,
                        packageIcons = packagesAndIcons,
                    ),
                )
            val actualPackageInfo =
                useCase(DEVICE_SETTINGS_PACKAGE_NAME, application, Process.myUserHandle())
            assertThat(actualPackageInfo).isEqualTo(expectedPackageInfo)
        }

    @Test
    fun getAppInteractionPackageInfo_getSettingsPackageIconNull_returnsDeviceSettingsPackageInfo() =
        runTest {
            val expectedPackageInfo =
                AppInteractionPackageInfo(
                    DEVICE_SETTINGS_PACKAGE_NAME,
                    DEVICE_SETTINGS_LABEL,
                    fallbackDeviceSettingsIcon,
                    isDeviceAssistancePackage = true,
                )
            val useCase =
                GetAppInteractionPackageInfoUseCaseImpl(
                    FakeAppInteractionRepository(),
                    FakePackageRepository(
                        packagesAndLabels = packagesAndLabels,
                        settingsPackageName = DEVICE_SETTINGS_PACKAGE_NAME,
                    ),
                )
            val actualPackageInfo =
                useCase(DEVICE_SETTINGS_PACKAGE_NAME, application, Process.myUserHandle())
            assertThat(actualPackageInfo).isEqualTo(expectedPackageInfo)
        }

    companion object {
        // Flag lib changes has caused issues with jarjar and now annotations require the jarjar
        // package prepended to the flag string
        const val FLAG_APP_INTERACTION_ACCESS_CONTROL_ENABLED =
            "com.android.permissioncontroller.jarjar.android.permission.flags.app_interaction_access_control_enabled"
        private const val TEST_PACKAGE_NAME = "test.interactor.package"
        private const val TEST_LABEL = "Test Interactor"
        private const val DEVICE_SETTINGS_PACKAGE_NAME = "android"
        private const val DEVICE_SETTINGS_LABEL = "Device Assistance"
        private const val ORIGINAL_DEVICE_SETTINGS_PACKAGE_NAME = "test.device.assistance.package"
        private val packagesAndLabels = mapOf(TEST_PACKAGE_NAME to TEST_LABEL)
    }
}
