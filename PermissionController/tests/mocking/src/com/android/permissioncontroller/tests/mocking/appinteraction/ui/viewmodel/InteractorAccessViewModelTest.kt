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

import android.app.AppInteractionManager.ACCESS_FLAG_USER_GRANTED
import android.app.AppInteractionManager.ACCESS_FLAG_USER_REVOKED
import android.os.Build
import android.platform.test.annotations.RequiresFlagsEnabled
import android.platform.test.flag.junit.DeviceFlagsValueProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import com.android.dx.mockito.inline.extended.ExtendedMockito
import com.android.permissioncontroller.PermissionControllerApplication
import com.android.permissioncontroller.appinteraction.data.repository.AppInteractionRepository
import com.android.permissioncontroller.appinteraction.domain.usecase.GetAccessStateUseCase
import com.android.permissioncontroller.appinteraction.domain.usecase.UpdateAccessUseCase
import com.android.permissioncontroller.appinteraction.ui.viewmodel.InteractorAccessUiState
import com.android.permissioncontroller.appinteraction.ui.viewmodel.InteractorAccessViewModel
import com.android.permissioncontroller.common.model.Stateful
import com.android.permissioncontroller.pm.data.repository.v31.PackageRepository
import com.android.permissioncontroller.tests.mocking.appinteraction.data.repository.FakeAppInteractionRepository
import com.android.permissioncontroller.tests.mocking.coroutines.collectLastValue
import com.android.permissioncontroller.tests.mocking.pm.data.repository.FakePackageRepository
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
 * is [InteractorAccessViewModel]
 */
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.CINNAMON_BUN)
@RequiresFlagsEnabled(InteractorAccessViewModelTest.FLAG_APP_INTERACTION_ACCESS_CONTROL_ENABLED)
@RunWith(AndroidJUnit4::class)
class InteractorAccessViewModelTest {
    @get:Rule val checkFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule()

    @Mock private lateinit var application: PermissionControllerApplication

    private lateinit var appInteractionRepository: AppInteractionRepository
    private lateinit var packageRepository: PackageRepository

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
        whenever(application.applicationContext).thenReturn(application)
        whenever(application.mainExecutor).thenReturn(Mockito.mock(Executor::class.java))
        whenever(application.registerReceiverForAllUsers(any(), any(), any(), any()))
            .thenReturn(null)

        appInteractionRepository =
            FakeAppInteractionRepository(
                interactors = interactorPackageNames,
                targets = targetPackageNames,
                accessFlags = accessFlags,
            )
        packageRepository = FakePackageRepository()
    }

    @After
    fun finish() {
        mockitoSession?.finishMocking()
    }

    @Test
    fun validInteractorShown_invalidFlagTargetsAreRevoked() = runTest {
        val testInteractor = TEST_INTERACTOR_PACKAGE_NAME

        // Set appInteractionRepository with no accessFlags defined
        appInteractionRepository =
            FakeAppInteractionRepository(
                interactors = interactorPackageNames,
                targets = targetPackageNames,
            )

        val viewModel = getViewModel(testInteractor)
        val uiState = getInteractorAccessUiState(viewModel)

        assertTrue(uiState is Stateful.Success)
        // Correct Interactor returned
        assertThat(uiState.value!!.interactorPackageName).isEqualTo(testInteractor)

        // Correct Targets returned
        assertThat(uiState.value!!.allowedTargetPackageNames).isEmpty()
        assertThat(uiState.value!!.notAllowedTargetPackageNames)
            .containsExactlyElementsIn(
                listOf(
                    DEVICE_SETTINGS_TARGET_PACKAGE_NAME,
                    TEST_TARGET_PACKAGE_NAME,
                    TEST_TARGET_PACKAGE_NAME2,
                    TEST_TARGET_PACKAGE_NAME3,
                )
            )
    }

    @Test
    fun validInteractorShown_expectedTargets() = runTest {
        val testInteractor = TEST_INTERACTOR_PACKAGE_NAME
        val expectedAccessStates =
            accessFlags
                .filter { it.key.first == testInteractor }
                .mapValues { it.value == ACCESS_FLAG_USER_GRANTED }
        val expectedAllowedTargets =
            targetPackageNames
                .filter { expectedAccessStates.containsKey(testInteractor to it) }
                .filter { expectedAccessStates[testInteractor to it] == true }
        val expectedDeniedTargets =
            targetPackageNames
                .filter { expectedAccessStates.containsKey(testInteractor to it) }
                .filter { expectedAccessStates[testInteractor to it] == false }

        val viewModel = getViewModel(testInteractor)
        val uiState = getInteractorAccessUiState(viewModel)

        assertTrue(uiState is Stateful.Success)
        // Correct Interactor returned
        assertThat(uiState.value!!.interactorPackageName).isEqualTo(testInteractor)

        // Correct Targets returned
        assertThat(uiState.value!!.allowedTargetPackageNames)
            .containsExactlyElementsIn(expectedAllowedTargets)
        assertThat(uiState.value!!.notAllowedTargetPackageNames)
            .containsExactlyElementsIn(expectedDeniedTargets)
    }

    @Test
    fun onAccessStateUpdated() = runTest {
        val testTarget = TEST_TARGET_PACKAGE_NAME
        val viewModel = getViewModel(TEST_INTERACTOR_PACKAGE_NAME)
        val updateAccessUseCase = UpdateAccessUseCase(appInteractionRepository)

        updateAccessUseCase(
            TEST_INTERACTOR_PACKAGE_NAME,
            DEVICE_SETTINGS_TARGET_PACKAGE_NAME,
            false,
        )
        assertThat(
                getInteractorAccessUiState(viewModel).value!!.allowedTargetPackageNames.filter {
                    it == testTarget
                }
            )
            .contains(testTarget)
        assertThat(
                getInteractorAccessUiState(viewModel).value!!.notAllowedTargetPackageNames.filter {
                    it == testTarget
                }
            )
            .isEmpty()

        updateAccessUseCase(TEST_INTERACTOR_PACKAGE_NAME, DEVICE_SETTINGS_TARGET_PACKAGE_NAME, true)
        assertThat(
                getInteractorAccessUiState(viewModel).value!!.allowedTargetPackageNames.filter {
                    it == testTarget
                }
            )
            .contains(testTarget)
        assertThat(
                getInteractorAccessUiState(viewModel).value!!.notAllowedTargetPackageNames.filter {
                    it == testTarget
                }
            )
            .isEmpty()
    }

    private fun TestScope.getViewModel(interactorPackageName: String): InteractorAccessViewModel {
        return InteractorAccessViewModel(
            application,
            interactorPackageName,
            appInteractionRepository,
            GetAccessStateUseCase(appInteractionRepository),
            backgroundScope,
            StandardTestDispatcher(testScheduler),
        )
    }

    private fun TestScope.getInteractorAccessUiState(
        viewModel: InteractorAccessViewModel
    ): Stateful<InteractorAccessUiState> {
        val result by collectLastValue(viewModel.uiStateFlow)
        return result!!
    }

    companion object {
        // Flag lib changes has caused issues with jarjar and now annotations require the jarjar
        // package prepended to the flag string
        const val FLAG_APP_INTERACTION_ACCESS_CONTROL_ENABLED =
            "com.android.permissioncontroller.jarjar.android.permission.flags.app_interaction_access_control_enabled"

        private const val TEST_INTERACTOR_PACKAGE_NAME = "test.interactor.package"
        private const val TEST_INTERACTOR_PACKAGE_NAME2 = "test.interactor.package2"
        private const val DEVICE_SETTINGS_TARGET_PACKAGE_NAME = "android"
        private const val TEST_TARGET_PACKAGE_NAME = "test.target.package"
        private const val TEST_TARGET_PACKAGE_NAME2 = "test.target.package2"
        private const val TEST_TARGET_PACKAGE_NAME3 = "test.target.package3"
        private val interactorPackageNames =
            listOf(TEST_INTERACTOR_PACKAGE_NAME, TEST_INTERACTOR_PACKAGE_NAME2)
        private val targetPackageNames =
            listOf(
                DEVICE_SETTINGS_TARGET_PACKAGE_NAME,
                TEST_TARGET_PACKAGE_NAME,
                TEST_TARGET_PACKAGE_NAME2,
                TEST_TARGET_PACKAGE_NAME3,
            )
        private val accessFlags =
            mapOf(
                (TEST_INTERACTOR_PACKAGE_NAME to DEVICE_SETTINGS_TARGET_PACKAGE_NAME) to
                    ACCESS_FLAG_USER_GRANTED,
                (TEST_INTERACTOR_PACKAGE_NAME to TEST_TARGET_PACKAGE_NAME) to
                    ACCESS_FLAG_USER_GRANTED,
                (TEST_INTERACTOR_PACKAGE_NAME to TEST_TARGET_PACKAGE_NAME2) to
                    ACCESS_FLAG_USER_REVOKED,
                (TEST_INTERACTOR_PACKAGE_NAME to TEST_TARGET_PACKAGE_NAME3) to 0, // invalid
                (TEST_INTERACTOR_PACKAGE_NAME2 to DEVICE_SETTINGS_TARGET_PACKAGE_NAME) to
                    ACCESS_FLAG_USER_GRANTED,
                (TEST_INTERACTOR_PACKAGE_NAME2 to TEST_TARGET_PACKAGE_NAME) to
                    ACCESS_FLAG_USER_REVOKED,
                (TEST_INTERACTOR_PACKAGE_NAME2 to TEST_TARGET_PACKAGE_NAME2) to
                    ACCESS_FLAG_USER_GRANTED,
                (TEST_INTERACTOR_PACKAGE_NAME2 to TEST_TARGET_PACKAGE_NAME3) to 0, // invalid
            )
    }
}
