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

import android.os.Build
import android.platform.test.annotations.RequiresFlagsEnabled
import android.platform.test.flag.junit.DeviceFlagsValueProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import com.android.dx.mockito.inline.extended.ExtendedMockito
import com.android.permissioncontroller.PermissionControllerApplication
import com.android.permissioncontroller.appinteraction.data.repository.AppInteractionRepository
import com.android.permissioncontroller.appinteraction.ui.viewmodel.InteractorListUiState
import com.android.permissioncontroller.appinteraction.ui.viewmodel.InteractorListViewModel
import com.android.permissioncontroller.common.model.Stateful
import com.android.permissioncontroller.tests.mocking.appinteraction.data.repository.FakeAppInteractionRepository
import com.android.permissioncontroller.tests.mocking.coroutines.collectLastValue
import com.google.common.truth.Truth.assertThat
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
    private var mockitoSession: MockitoSession? = null

    private lateinit var appInteractionRepository: AppInteractionRepository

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
        whenever(application.registerReceiverForAllUsers(any(), any(), any(), any()))
            .thenReturn(null)

        appInteractionRepository =
            FakeAppInteractionRepository(interactors = interactorPackageNames)
    }

    @After
    fun finish() {
        mockitoSession?.finishMocking()
    }

    @Test
    fun allInteractorsShown() = runTest {
        val expectedInteractors = interactorPackageNames

        val viewModel = getViewModel()
        val uiState = getInteractorListUiState(viewModel)

        assertTrue(uiState is Stateful.Success)
        assertThat(uiState.value!!.interactorPackageNames)
            .containsExactlyElementsIn(expectedInteractors)
    }

    private fun TestScope.getViewModel(): InteractorListViewModel {
        return InteractorListViewModel(
            application,
            appInteractionRepository,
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

        private const val TEST_INTERACTOR_PACKAGE_NAME = "test.interactor.package"
        private const val TEST_INTERACTOR_PACKAGE_NAME2 = "test.interactor.package2"
        private val interactorPackageNames =
            listOf(TEST_INTERACTOR_PACKAGE_NAME, TEST_INTERACTOR_PACKAGE_NAME2)
    }
}
