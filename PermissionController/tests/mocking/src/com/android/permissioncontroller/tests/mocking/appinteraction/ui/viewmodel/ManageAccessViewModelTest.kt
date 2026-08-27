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
package com.android.permissioncontroller.tests.mocking.appinteraction.ui.viewmodel

import android.app.AppInteractionManager.ACCESS_FLAG_ONE_TIME
import android.app.AppInteractionManager.ACCESS_FLAG_USER_GRANTED
import android.app.AppInteractionManager.ACCESS_FLAG_USER_REVOKED
import android.os.Build
import android.os.Process
import android.os.UserHandle
import android.platform.test.annotations.RequiresFlagsEnabled
import android.platform.test.flag.junit.DeviceFlagsValueProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import com.android.dx.mockito.inline.extended.ExtendedMockito
import com.android.permissioncontroller.PermissionControllerApplication
import com.android.permissioncontroller.appinteraction.data.repository.AppInteractionRepository
import com.android.permissioncontroller.appinteraction.data.repository.DefaultAssistantRepository
import com.android.permissioncontroller.appinteraction.domain.usecase.GetAccessStateUseCase.Companion.ACCESS_STATE_ALLOWED
import com.android.permissioncontroller.appinteraction.domain.usecase.GetAccessStateUseCase.Companion.ACCESS_STATE_ASK_EVERY_TIME
import com.android.permissioncontroller.appinteraction.domain.usecase.GetAccessStateUseCase.Companion.ACCESS_STATE_NOT_ALLOWED
import com.android.permissioncontroller.appinteraction.domain.usecase.UpdateAccessUseCase
import com.android.permissioncontroller.appinteraction.ui.viewmodel.ManageAccessUiState
import com.android.permissioncontroller.appinteraction.ui.viewmodel.ManageAccessViewModel
import com.android.permissioncontroller.common.model.Stateful
import com.android.permissioncontroller.tests.mocking.appinteraction.data.repository.FakeAppInteractionRepository
import com.android.permissioncontroller.tests.mocking.appinteraction.data.repository.FakeDefaultAssistantRepository
import com.android.permissioncontroller.tests.mocking.coroutines.collectLastValue
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.Executor
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.Mock
import org.mockito.Mockito
import org.mockito.Mockito.`when` as whenever
import org.mockito.MockitoAnnotations
import org.mockito.MockitoSession
import org.mockito.quality.Strictness

/**
 * These unit tests are for app interaction interactor access implementation, the view model class
 * is [ManageAccessViewModel]
 */
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.CINNAMON_BUN)
@RequiresFlagsEnabled(ManageAccessViewModelTest.FLAG_APP_INTERACTION_ACCESS_CONTROL_ENABLED)
@RunWith(AndroidJUnit4::class)
class ManageAccessViewModelTest {
    @get:Rule val checkFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule()

    @Mock private lateinit var application: PermissionControllerApplication

    private lateinit var appInteractionRepository: AppInteractionRepository
    private lateinit var defaultAssistantRepository: DefaultAssistantRepository

    private var mockitoSession: MockitoSession? = null

    private val user: UserHandle = Process.myUserHandle()

    @Before
    fun setup() {
        MockitoAnnotations.initMocks(this)
        mockitoSession =
            ExtendedMockito.mockitoSession()
                .mockStatic(PermissionControllerApplication::class.java)
                .strictness(Strictness.LENIENT)
                .startMocking()
        ExtendedMockito.doReturn(application).`when` { PermissionControllerApplication.get() }
        whenever(application.applicationContext).thenReturn(application)
        whenever(application.mainExecutor).thenReturn(Mockito.mock(Executor::class.java))
        whenever(application.registerReceiverForAllUsers(any(), any(), any(), any()))
            .thenReturn(null)
    }

    @After
    fun finish() {
        mockitoSession?.finishMocking()
    }

    @Test
    fun testManageAccess_allowedAndDefaultAssistant() = runTest {
        val uiState =
            getUiState(
                interactor = TEST_INTERACTOR_PACKAGE_NAME,
                target = TEST_TARGET_PACKAGE_NAME,
                defaultAssistant = TEST_INTERACTOR_PACKAGE_NAME,
                accessFlags =
                    mapOf(
                        (TEST_INTERACTOR_PACKAGE_NAME to TEST_TARGET_PACKAGE_NAME) to
                            ACCESS_FLAG_USER_GRANTED
                    ),
            )

        assertTrue(uiState is Stateful.Success)
        assertThat(uiState.value!!.interactorPackageName).isEqualTo(TEST_INTERACTOR_PACKAGE_NAME)
        assertThat(uiState.value!!.targetPackageName).isEqualTo(TEST_TARGET_PACKAGE_NAME)
        assertThat(uiState.value!!.accessState).isEqualTo(ACCESS_STATE_ALLOWED)
        assertThat(uiState.value!!.isVisibleForAssistant).isTrue()
        assertThat(uiState.value!!.isDefaultAssistant).isTrue()
        assertThat(uiState.value!!.isAppFunctionSupported).isTrue()
        assertThat(uiState.value!!.isComputerControlSupported).isTrue()
    }

    @Test
    fun testManageAccess_revokedAndNotDefaultAssistant() = runTest {
        val uiState =
            getUiState(
                interactor = TEST_INTERACTOR_PACKAGE_NAME,
                target = DEVICE_SETTINGS_TARGET_PACKAGE_NAME,
                isVisibleForAssistant = false,
                defaultAssistant = "other.package",
                accessFlags =
                    mapOf(
                        (TEST_INTERACTOR_PACKAGE_NAME to DEVICE_SETTINGS_TARGET_PACKAGE_NAME) to
                            ACCESS_FLAG_USER_REVOKED
                    ),
            )

        assertTrue(uiState is Stateful.Success)
        assertThat(uiState.value!!.interactorPackageName).isEqualTo(TEST_INTERACTOR_PACKAGE_NAME)
        assertThat(uiState.value!!.targetPackageName).isEqualTo(DEVICE_SETTINGS_TARGET_PACKAGE_NAME)
        assertThat(uiState.value!!.accessState).isEqualTo(ACCESS_STATE_NOT_ALLOWED)
        assertThat(uiState.value!!.isVisibleForAssistant).isFalse()
        assertThat(uiState.value!!.isDefaultAssistant).isFalse()
    }

    @Test
    fun testManageAccess_oneTimeAccess() = runTest {
        val uiState =
            getUiState(
                interactor = TEST_INTERACTOR_PACKAGE_NAME,
                target = TEST_TARGET_PACKAGE_NAME,
                accessFlags =
                    mapOf(
                        (TEST_INTERACTOR_PACKAGE_NAME to TEST_TARGET_PACKAGE_NAME) to
                            ACCESS_FLAG_ONE_TIME
                    ),
            )

        assertTrue(uiState is Stateful.Success)
        assertThat(uiState.value!!.accessState).isEqualTo(ACCESS_STATE_ASK_EVERY_TIME)
    }

    @Test
    fun testUpdateAccessState() = runTest {
        defaultAssistantRepository =
            FakeDefaultAssistantRepository(defaultAssistant = TEST_INTERACTOR_PACKAGE_NAME)
        appInteractionRepository =
            FakeAppInteractionRepository(
                interactors = listOf(TEST_INTERACTOR_PACKAGE_NAME),
                targets = listOf(TEST_TARGET_PACKAGE_NAME),
                accessFlags =
                    mapOf(
                        (TEST_INTERACTOR_PACKAGE_NAME to TEST_TARGET_PACKAGE_NAME) to
                            ACCESS_FLAG_USER_GRANTED
                    ),
            )
        val viewModel = getViewModel(TEST_INTERACTOR_PACKAGE_NAME, TEST_TARGET_PACKAGE_NAME)

        viewModel.updateAccessState(ACCESS_STATE_NOT_ALLOWED)
        assertThat(getManageAccessUiState(viewModel).value?.accessState)
            .isEqualTo(ACCESS_STATE_NOT_ALLOWED)

        viewModel.updateAccessState(ACCESS_STATE_ALLOWED)
        assertThat(getManageAccessUiState(viewModel).value?.accessState)
            .isEqualTo(ACCESS_STATE_ALLOWED)

        viewModel.updateAccessState(ACCESS_STATE_ASK_EVERY_TIME)
        assertThat(getManageAccessUiState(viewModel).value?.accessState)
            .isEqualTo(ACCESS_STATE_ASK_EVERY_TIME)
    }

    private fun TestScope.getUiState(
        interactor: String = TEST_INTERACTOR_PACKAGE_NAME,
        target: String = TEST_TARGET_PACKAGE_NAME,
        isVisibleForAssistant: Boolean = true,
        defaultAssistant: String? = null,
        accessFlags: Map<Pair<String, String>, Int> = emptyMap(),
    ): Stateful<ManageAccessUiState> {
        defaultAssistantRepository =
            FakeDefaultAssistantRepository(isVisibleForAssistant, defaultAssistant)
        appInteractionRepository =
            FakeAppInteractionRepository(
                interactors = listOf(interactor),
                targets = listOf(target, DEVICE_SETTINGS_TARGET_PACKAGE_NAME),
                accessFlags = accessFlags,
            )
        val viewModel = getViewModel(interactor, target)
        return getManageAccessUiState(viewModel)
    }

    private fun TestScope.getViewModel(
        interactorPackageName: String,
        targetPackageName: String,
    ): ManageAccessViewModel {
        return ManageAccessViewModel(
            application,
            interactorPackageName,
            targetPackageName,
            user,
            appInteractionRepository,
            defaultAssistantRepository,
            UpdateAccessUseCase(appInteractionRepository),
            scope = backgroundScope,
            dispatcher = StandardTestDispatcher(testScheduler),
        )
    }

    private fun TestScope.getManageAccessUiState(
        viewModel: ManageAccessViewModel
    ): Stateful<ManageAccessUiState> {
        val result by collectLastValue(viewModel.uiStateFlow)
        return result!!
    }

    companion object {
        // Flag lib changes has caused issues with jarjar and now annotations require the jarjar
        // package prepended to the flag string
        const val FLAG_APP_INTERACTION_ACCESS_CONTROL_ENABLED =
            "com.android.permissioncontroller.jarjar.android.permission.flags.app_interaction_access_control_enabled"

        private const val TEST_INTERACTOR_PACKAGE_NAME = "test.interactor.package"
        private const val TEST_TARGET_PACKAGE_NAME = "test.target.package"
        private const val DEVICE_SETTINGS_TARGET_PACKAGE_NAME = "android"
    }
}
