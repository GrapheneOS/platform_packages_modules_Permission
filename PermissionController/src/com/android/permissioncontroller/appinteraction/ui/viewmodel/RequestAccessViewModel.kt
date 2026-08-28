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

package com.android.permissioncontroller.appinteraction.ui.viewmodel

import android.app.Application
import android.os.Build
import android.os.Process
import androidx.annotation.RequiresApi
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.CreationExtras
import com.android.permissioncontroller.appinteraction.data.repository.AppInteractionRepository
import com.android.permissioncontroller.appinteraction.domain.model.v31.AppInteractionPackageInfo
import com.android.permissioncontroller.appinteraction.domain.usecase.GetAppInteractionPackageInfoUseCaseImpl
import com.android.permissioncontroller.appinteraction.domain.usecase.v31.GetAppInteractionPackageInfoUseCase
import com.android.permissioncontroller.pm.data.repository.v31.PackageRepository

/** ViewModel for RequestAccessFragment that loads package info (label and icon). */
class RequestAccessViewModel(
    application: Application,
    interactorPackageName: String,
    targetPackageName: String,
    getAppInteractionPackageInfoUseCase: GetAppInteractionPackageInfoUseCase,
) : AndroidViewModel(application) {
    val uiState: RequestAccessUiState? by lazy {
        val interactorPackageInfo =
            getAppInteractionPackageInfoUseCase(
                interactorPackageName,
                getApplication(),
                Process.myUserHandle(),
            )
        val targetPackageInfo =
            getAppInteractionPackageInfoUseCase(
                targetPackageName,
                getApplication(),
                Process.myUserHandle(),
            )

        if (interactorPackageInfo != null && targetPackageInfo != null) {
            RequestAccessUiState(interactorPackageInfo, targetPackageInfo)
        } else {
            null
        }
    }
}

/** The data class for UI state of RequestAppFunctionAccess dialog. */
data class RequestAccessUiState(
    val interactorPackageInfo: AppInteractionPackageInfo,
    val targetPackageInfo: AppInteractionPackageInfo,
)

@RequiresApi(Build.VERSION_CODES.CINNAMON_BUN)
class RequestAccessViewModelFactory(
    private val application: Application,
    private val interactorPackageName: String,
    private val targetPackageName: String,
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>, extras: CreationExtras): T {
        val appInteractionRepository = AppInteractionRepository.getInstance(application)
        val packageRepository = PackageRepository.createInstance(application)
        val getAppInteractionPackageInfoUseCase =
            GetAppInteractionPackageInfoUseCaseImpl(appInteractionRepository, packageRepository)
        return RequestAccessViewModel(
            application,
            interactorPackageName,
            targetPackageName,
            getAppInteractionPackageInfoUseCase,
        )
            as T
    }
}
