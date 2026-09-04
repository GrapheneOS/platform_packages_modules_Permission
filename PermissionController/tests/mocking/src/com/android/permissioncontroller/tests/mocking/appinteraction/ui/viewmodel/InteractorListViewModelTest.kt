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
import com.android.permissioncontroller.appinteraction.domain.usecase.GetAccessStateUseCase
import com.android.permissioncontroller.appinteraction.ui.viewmodel.InteractorListUiState
import com.android.permissioncontroller.appinteraction.ui.viewmodel.InteractorListViewModel
import com.android.permissioncontroller.common.model.Stateful
import com.android.permissioncontroller.pm.data.repository.v31.PackageRepository
import com.android.permissioncontroller.tests.mocking.appinteraction.data.repository.FakeAppInteractionRepository
import com.android.permissioncontroller.tests.mocking.appinteraction.data.repository.FakeDefaultAssistantRepository
import com.android.permissioncontroller.tests.mocking.coroutines.collectLastValue
import com.android.permissioncontroller.tests.mocking.pm.data.repository.FakePackageRepository
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.Executor
import kotlin.collections.mapOf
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
 * These unit tests are for app interaction interactor list implementation, the view model class is
 * [InteractorListViewModel]
 */
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.CINNAMON_BUN)
@RequiresFlagsEnabled(InteractorListViewModelTest.FLAG_APP_INTERACTION_ACCESS_CONTROL_ENABLED)
@RunWith(AndroidJUnit4::class)
class InteractorListViewModelTest {
    @get:Rule val checkFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule()

    @Mock private lateinit var application: PermissionControllerApplication

    private lateinit var appInteractionRepository: AppInteractionRepository
    private lateinit var defaultAssistantRepository: DefaultAssistantRepository
    private lateinit var packageRepository: PackageRepository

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

        packageRepository = FakePackageRepository()
    }

    @After
    fun finish() {
        mockitoSession?.finishMocking()
    }

    @Test
    fun testInteractorList_defaultAssistantExists() = runTest {
        val uiState =
            getUiState(
                interactors = listOf(INTERACTOR_PACKAGE_NAME),
                defaultAssistant = INTERACTOR_PACKAGE_NAME,
                accessFlags =
                    mapOf(
                        (INTERACTOR_PACKAGE_NAME to TARGET_PACKAGE_NAME) to ACCESS_FLAG_USER_GRANTED
                    ),
            )

        assertTrue(uiState is Stateful.Success)
        assertThat(uiState.value!!.defaultInteractorsAllowedTargetCount)
            .containsExactly(INTERACTOR_PACKAGE_NAME, 1)
        assertThat(uiState.value!!.nonDefaultInteractorsAllowedTargetCount).isEmpty()
    }

    @Test
    fun testInteractorList_nonDefaultAssistantsExist() = runTest {
        val uiState =
            getUiState(
                accessFlags =
                    mapOf(
                        (INTERACTOR_PACKAGE_NAME to TARGET_PACKAGE_NAME) to
                            ACCESS_FLAG_USER_GRANTED,
                        (INTERACTOR_PACKAGE_NAME to TARGET_PACKAGE_NAME_2) to
                            ACCESS_FLAG_USER_GRANTED,
                        (INTERACTOR_PACKAGE_NAME_2 to TARGET_PACKAGE_NAME) to ACCESS_FLAG_ONE_TIME,
                        (INTERACTOR_PACKAGE_NAME_3 to TARGET_PACKAGE_NAME) to
                            ACCESS_FLAG_USER_REVOKED,
                    )
            )

        assertTrue(uiState is Stateful.Success)
        assertThat(uiState.value!!.defaultInteractorsAllowedTargetCount).isEmpty()
        assertThat(uiState.value!!.nonDefaultInteractorsAllowedTargetCount)
            .containsExactlyEntriesIn(
                mapOf(
                    INTERACTOR_PACKAGE_NAME to 2,
                    INTERACTOR_PACKAGE_NAME_2 to 0,
                    INTERACTOR_PACKAGE_NAME_3 to 0,
                )
            )
    }

    @Test
    fun testInteractorList_successfullyShowMultipleCategories() = runTest {
        val uiState =
            getUiState(
                defaultAssistant = INTERACTOR_PACKAGE_NAME,
                accessFlags =
                    mapOf(
                        (INTERACTOR_PACKAGE_NAME to TARGET_PACKAGE_NAME) to
                            ACCESS_FLAG_USER_GRANTED,
                        (INTERACTOR_PACKAGE_NAME_2 to TARGET_PACKAGE_NAME) to
                            ACCESS_FLAG_USER_GRANTED,
                        (INTERACTOR_PACKAGE_NAME_2 to TARGET_PACKAGE_NAME_2) to
                            ACCESS_FLAG_USER_GRANTED,
                        (INTERACTOR_PACKAGE_NAME_3 to TARGET_PACKAGE_NAME) to
                            ACCESS_FLAG_USER_REVOKED,
                    ),
            )

        assertTrue(uiState is Stateful.Success)
        assertThat(uiState.value!!.defaultInteractorsAllowedTargetCount)
            .containsExactly(INTERACTOR_PACKAGE_NAME, 1)
        assertThat(uiState.value!!.nonDefaultInteractorsAllowedTargetCount)
            .containsExactlyEntriesIn(
                mapOf(INTERACTOR_PACKAGE_NAME_2 to 2, INTERACTOR_PACKAGE_NAME_3 to 0)
            )
    }

    @Test
    fun testInteractorList_invalidFlagIsNotAllowed() = runTest {
        val uiState =
            getUiState(
                interactors = listOf(INTERACTOR_PACKAGE_NAME),
                accessFlags = mapOf((INTERACTOR_PACKAGE_NAME to TARGET_PACKAGE_NAME) to 0),
            )

        assertTrue(uiState is Stateful.Success)
        assertThat(uiState.value!!.defaultInteractorsAllowedTargetCount).isEmpty()
        assertThat(uiState.value!!.nonDefaultInteractorsAllowedTargetCount)
            .containsExactly(INTERACTOR_PACKAGE_NAME, 0)
    }

    @Test
    fun testInteractorList_deviceAssistanceTargetsAreGrouped() = runTest {
        val uiState =
            getUiState(
                interactors = listOf(INTERACTOR_PACKAGE_NAME),
                accessFlags =
                    mapOf(
                        (INTERACTOR_PACKAGE_NAME to TARGET_PACKAGE_NAME) to
                            ACCESS_FLAG_USER_GRANTED,
                        (INTERACTOR_PACKAGE_NAME to DEVICE_ASSISTANCE_PACKAGE_NAME) to
                            ACCESS_FLAG_USER_GRANTED,
                        (INTERACTOR_PACKAGE_NAME to DEVICE_ASSISTANCE_PACKAGE_NAME_2) to
                            ACCESS_FLAG_USER_GRANTED,
                    ),
                deviceAssistancePackageNames =
                    listOf(DEVICE_ASSISTANCE_PACKAGE_NAME, DEVICE_ASSISTANCE_PACKAGE_NAME_2),
            )

        assertTrue(uiState is Stateful.Success)
        assertThat(uiState.value!!.defaultInteractorsAllowedTargetCount).isEmpty()
        assertThat(uiState.value!!.nonDefaultInteractorsAllowedTargetCount)
            .containsExactly(INTERACTOR_PACKAGE_NAME, 2)
    }

    @Test
    fun testInteractorList_deviceAssistanceDefaultPackageIsGrouped() = runTest {
        val uiState =
            getUiState(
                interactors = listOf(INTERACTOR_PACKAGE_NAME),
                accessFlags =
                    mapOf(
                        (INTERACTOR_PACKAGE_NAME to
                            AppInteractionRepository.DEVICE_ASSISTANCE_PACKAGE_NAME) to
                            ACCESS_FLAG_USER_GRANTED,
                        (INTERACTOR_PACKAGE_NAME to DEVICE_ASSISTANCE_PACKAGE_NAME) to
                            ACCESS_FLAG_USER_GRANTED,
                    ),
                deviceAssistancePackageNames = listOf(DEVICE_ASSISTANCE_PACKAGE_NAME),
            )

        assertTrue(uiState is Stateful.Success)
        assertThat(uiState.value!!.defaultInteractorsAllowedTargetCount).isEmpty()
        assertThat(uiState.value!!.nonDefaultInteractorsAllowedTargetCount)
            .containsExactly(INTERACTOR_PACKAGE_NAME, 1)
    }

    private fun TestScope.getUiState(
        interactors: List<String> = interactorPackageNames,
        defaultAssistant: String? = null,
        accessFlags: Map<Pair<String, String>, Int> = emptyMap(),
        deviceAssistancePackageNames: List<String> = emptyList(),
    ): Stateful<InteractorListUiState> {
        defaultAssistantRepository =
            FakeDefaultAssistantRepository(defaultAssistant = defaultAssistant)
        appInteractionRepository =
            FakeAppInteractionRepository(
                interactors = interactors,
                targets = targetPackageNames,
                accessFlags = accessFlags,
                deviceAssistancePackageNames = deviceAssistancePackageNames,
            )
        val viewModel = getViewModel()
        return getInteractorListUiState(viewModel)
    }

    private fun TestScope.getViewModel(): InteractorListViewModel {
        return InteractorListViewModel(
            application,
            user,
            appInteractionRepository,
            defaultAssistantRepository,
            GetAccessStateUseCase(appInteractionRepository),
            backgroundScope,
            StandardTestDispatcher(testScheduler),
        )
    }

    private fun TestScope.getInteractorListUiState(
        viewModel: InteractorListViewModel
    ): Stateful<InteractorListUiState> {
        val result by collectLastValue(viewModel.uiStateFlow)
        return result!!
    }

    companion object {
        // Flag lib changes has caused issues with jarjar and now annotations require the jarjar
        // package prepended to the flag string
        const val FLAG_APP_INTERACTION_ACCESS_CONTROL_ENABLED =
            "com.android.permissioncontroller.jarjar.android.permission.flags.app_interaction_access_control_enabled"

        private const val INTERACTOR_PACKAGE_NAME = "test.interactor.package"
        private const val INTERACTOR_PACKAGE_NAME_2 = "test.interactor.package2"
        private const val INTERACTOR_PACKAGE_NAME_3 = "test.interactor.package3"
        private const val TARGET_PACKAGE_NAME = "test.target.package"
        private const val TARGET_PACKAGE_NAME_2 = "test.target.package2"
        private const val DEVICE_ASSISTANCE_PACKAGE_NAME = "test.device.assistance.package"
        private const val DEVICE_ASSISTANCE_PACKAGE_NAME_2 = "test.device.assistance.package2"
        private val interactorPackageNames =
            listOf(INTERACTOR_PACKAGE_NAME, INTERACTOR_PACKAGE_NAME_2, INTERACTOR_PACKAGE_NAME_3)
        private val targetPackageNames = listOf(TARGET_PACKAGE_NAME, TARGET_PACKAGE_NAME_2)
    }
}
