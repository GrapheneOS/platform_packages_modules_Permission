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
import com.android.permissioncontroller.appinteraction.ui.viewmodel.TargetAccessUiState
import com.android.permissioncontroller.appinteraction.ui.viewmodel.TargetAccessViewModel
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
 * is [TargetAccessViewModel]
 */
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.CINNAMON_BUN)
@RequiresFlagsEnabled(TargetAccessViewModelTest.FLAG_APP_INTERACTION_ACCESS_CONTROL_ENABLED)
@RunWith(AndroidJUnit4::class)
class TargetAccessViewModelTest {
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
    fun validTargetShown_invalidFlagInteractorsAreRevoked() = runTest {
        val testTarget = TEST_TARGET_PACKAGE_NAME

        // Set appInteractionRepository with no accessFlags defined
        appInteractionRepository =
            FakeAppInteractionRepository(
                interactors = interactorPackageNames,
                targets = targetPackageNames,
            )

        val viewModel = getViewModel(testTarget)
        val uiState = getTargetAccessUiState(viewModel)

        assertTrue(uiState is Stateful.Success)
        // Correct Target returned
        assertThat(uiState.value!!.targetPackageName).isEqualTo(testTarget)

        // Correct Interactors returned
        assertThat(uiState.value!!.allowedInteractorPackageNames).isEmpty()
        assertThat(uiState.value!!.notAllowedInteractorPackageNames)
            .containsExactlyElementsIn(
                listOf(
                    TEST_INTERACTOR_PACKAGE_NAME,
                    TEST_INTERACTOR_PACKAGE_NAME2,
                    TEST_INTERACTOR_PACKAGE_NAME3,
                )
            )
    }

    @Test
    fun validTargetShown_expectedAppInteractors() = runTest {
        val testTarget = TEST_TARGET_PACKAGE_NAME
        val expectedAccessStates =
            accessFlags
                .filter { it.key.second == testTarget }
                .mapValues { it.value == ACCESS_FLAG_USER_GRANTED }
        val expectedAllowedInteractors =
            interactorPackageNames
                .filter { expectedAccessStates.containsKey(it to testTarget) }
                .filter { expectedAccessStates[it to testTarget] == true }
        val expectedDeniedInteractors =
            interactorPackageNames
                .filter { expectedAccessStates.containsKey(it to testTarget) }
                .filter { expectedAccessStates[it to testTarget] == false }

        val viewModel = getViewModel(testTarget)
        val uiState = getTargetAccessUiState(viewModel)

        assertTrue(uiState is Stateful.Success)
        // Correct Target returned
        assertThat(uiState.value!!.targetPackageName).isEqualTo(testTarget)

        // Correct Targets returned
        assertThat(uiState.value!!.allowedInteractorPackageNames)
            .containsExactlyElementsIn(expectedAllowedInteractors)
        assertThat(uiState.value!!.notAllowedInteractorPackageNames)
            .containsExactlyElementsIn(expectedDeniedInteractors)
    }

    @Test
    fun onAccessStateUpdated() = runTest {
        val testInteractor = TEST_INTERACTOR_PACKAGE_NAME
        val viewModel = getViewModel(TEST_TARGET_PACKAGE_NAME)
        val updateAccessUseCase = UpdateAccessUseCase(appInteractionRepository)

        updateAccessUseCase(TEST_INTERACTOR_PACKAGE_NAME, TEST_TARGET_PACKAGE_NAME, false)
        assertThat(
                getTargetAccessUiState(viewModel).value!!.allowedInteractorPackageNames.filter {
                    it == testInteractor
                }
            )
            .isEmpty()
        assertThat(
                getTargetAccessUiState(viewModel).value!!.notAllowedInteractorPackageNames.filter {
                    it == testInteractor
                }
            )
            .contains(testInteractor)

        updateAccessUseCase(TEST_INTERACTOR_PACKAGE_NAME, TEST_TARGET_PACKAGE_NAME, true)
        assertThat(
                getTargetAccessUiState(viewModel).value!!.allowedInteractorPackageNames.filter {
                    it == testInteractor
                }
            )
            .contains(testInteractor)
        assertThat(
                getTargetAccessUiState(viewModel).value!!.notAllowedInteractorPackageNames.filter {
                    it == testInteractor
                }
            )
            .isEmpty()
    }

    private fun TestScope.getViewModel(interactorPackageName: String): TargetAccessViewModel {
        return TargetAccessViewModel(
            application,
            interactorPackageName,
            appInteractionRepository,
            GetAccessStateUseCase(appInteractionRepository),
            backgroundScope,
            StandardTestDispatcher(testScheduler),
        )
    }

    private fun TestScope.getTargetAccessUiState(
        viewModel: TargetAccessViewModel
    ): Stateful<TargetAccessUiState> {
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
        private const val TEST_INTERACTOR_PACKAGE_NAME3 = "test.interactor.package3"
        private const val TEST_TARGET_PACKAGE_NAME = "test.target.package"
        private const val TEST_TARGET_PACKAGE_NAME2 = "test.target.package2"
        private val interactorPackageNames =
            listOf(
                TEST_INTERACTOR_PACKAGE_NAME,
                TEST_INTERACTOR_PACKAGE_NAME2,
                TEST_INTERACTOR_PACKAGE_NAME3,
            )
        private val targetPackageNames = listOf(TEST_TARGET_PACKAGE_NAME, TEST_TARGET_PACKAGE_NAME2)
        private val accessFlags =
            mapOf(
                (TEST_INTERACTOR_PACKAGE_NAME to TEST_TARGET_PACKAGE_NAME) to
                    ACCESS_FLAG_USER_GRANTED,
                (TEST_INTERACTOR_PACKAGE_NAME to TEST_TARGET_PACKAGE_NAME2) to
                    ACCESS_FLAG_USER_GRANTED,
                (TEST_INTERACTOR_PACKAGE_NAME2 to TEST_TARGET_PACKAGE_NAME) to
                    ACCESS_FLAG_USER_REVOKED,
                (TEST_INTERACTOR_PACKAGE_NAME2 to TEST_TARGET_PACKAGE_NAME2) to
                    ACCESS_FLAG_USER_REVOKED,
                (TEST_INTERACTOR_PACKAGE_NAME3 to TEST_TARGET_PACKAGE_NAME) to 0, // invalid
                (TEST_INTERACTOR_PACKAGE_NAME3 to TEST_TARGET_PACKAGE_NAME2) to 0, // invalid
            )
    }
}
