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

package com.android.permissioncontroller.tests.mocking.appinteraction.ui.viewmodel

import android.app.Application
import android.os.Process
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.android.permissioncontroller.appinteraction.domain.model.v31.AppInteractionPackageInfo
import com.android.permissioncontroller.appinteraction.domain.usecase.v31.GetAppInteractionPackageInfoUseCase
import com.android.permissioncontroller.appinteraction.ui.viewmodel.RequestAccessViewModel
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mock
import org.mockito.Mockito.`when` as whenever
import org.mockito.junit.MockitoJUnit
import org.mockito.junit.MockitoRule

/** Unit tests for [RequestAccessViewModel]. */
@RunWith(AndroidJUnit4::class)
class RequestAccessViewModelTest {
    @get:Rule val mockitoRule: MockitoRule = MockitoJUnit.rule()

    @Mock private lateinit var application: Application
    @Mock
    private lateinit var getAppInteractionPackageInfoUseCase: GetAppInteractionPackageInfoUseCase

    @Test
    fun getUiState_validPackages_returnsExpectedState() {
        val interactorInfo =
            AppInteractionPackageInfo(
                INTERACTOR_PACKAGE_NAME,
                INTERACTOR_LABEL,
                null,
                isDeviceAssistancePackage = false,
            )
        val targetInfo =
            AppInteractionPackageInfo(
                TARGET_PACKAGE_NAME,
                TARGET_LABEL,
                null,
                isDeviceAssistancePackage = false,
            )

        whenever(
                getAppInteractionPackageInfoUseCase(
                    INTERACTOR_PACKAGE_NAME,
                    application,
                    Process.myUserHandle(),
                )
            )
            .thenReturn(interactorInfo)
        whenever(
                getAppInteractionPackageInfoUseCase(
                    TARGET_PACKAGE_NAME,
                    application,
                    Process.myUserHandle(),
                )
            )
            .thenReturn(targetInfo)

        val viewModel =
            RequestAccessViewModel(
                application,
                INTERACTOR_PACKAGE_NAME,
                TARGET_PACKAGE_NAME,
                getAppInteractionPackageInfoUseCase,
            )

        val uiState = viewModel.uiState
        assertThat(uiState).isNotNull()
        assertThat(uiState!!.interactorPackageInfo.label).isEqualTo(INTERACTOR_LABEL)
        assertThat(uiState.targetPackageInfo.label).isEqualTo(TARGET_LABEL)
    }

    @Test
    fun getUiState_missingPackage_returnsNull() {
        whenever(
                getAppInteractionPackageInfoUseCase(
                    INTERACTOR_PACKAGE_NAME,
                    application,
                    Process.myUserHandle(),
                )
            )
            .thenReturn(null)

        val viewModel =
            RequestAccessViewModel(
                application,
                INTERACTOR_PACKAGE_NAME,
                TARGET_PACKAGE_NAME,
                getAppInteractionPackageInfoUseCase,
            )

        val uiState = viewModel.uiState
        assertThat(uiState).isNull()
    }

    companion object {
        private const val INTERACTOR_PACKAGE_NAME = "test.interactor.package"
        private const val TARGET_PACKAGE_NAME = "test.target.package"
        private const val INTERACTOR_LABEL = "Test Interactor"
        private const val TARGET_LABEL = "Test Target"
    }
}
