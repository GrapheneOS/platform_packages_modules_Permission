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
import android.app.OnAppInteractionAccessChangedListener
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.CreationExtras
import com.android.permissioncontroller.appinteraction.data.repository.AppInteractionRepository
import com.android.permissioncontroller.appinteraction.domain.usecase.GetAccessStateUseCase
import com.android.permissioncontroller.appinteraction.domain.usecase.GetAccessStateUseCase.Companion.ACCESS_STATE_ALLOWED
import com.android.permissioncontroller.appinteraction.domain.usecase.GetAccessStateUseCase.Companion.ACCESS_STATE_NOT_ALLOWED
import com.android.permissioncontroller.common.model.Stateful
import com.android.permissioncontroller.data.repository.v31.PackageChangeListener
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

class TargetAccessViewModel(
    application: Application,
    private val targetPackageName: String,
    private val appInteractionRepository: AppInteractionRepository,
    private val getAccessStateUseCase: GetAccessStateUseCase,
    scope: CoroutineScope? = null,
    val dispatcher: CoroutineDispatcher = Dispatchers.Default,
) : AndroidViewModel(application) {
    private val coroutineScope = scope ?: viewModelScope

    private val accessChangedListener = OnAppInteractionAccessChangedListener { refresh() }
    private val packageChangeListener = PackageChangeListener(::refresh)

    // Backing property to avoid state updates from other classes
    private val _uiStateFlow = MutableStateFlow<Stateful<TargetAccessUiState>>(Stateful.Loading())
    val uiStateFlow: StateFlow<Stateful<TargetAccessUiState>> = _uiStateFlow

    init {
        appInteractionRepository.addAccessChangedListener(
            ContextCompat.getMainExecutor(application.applicationContext),
            accessChangedListener,
        )
        packageChangeListener.register()
        refresh()
    }

    override fun onCleared() {
        appInteractionRepository.removeAccessChangedListener(accessChangedListener)
        packageChangeListener.unregister()
    }

    private fun refresh() {
        coroutineScope.launch(dispatcher) {
            try {
                val interactorPackageNames = appInteractionRepository.getInteractorPackageNames()
                val accessStates = getAccessStateUseCase(interactorPackageNames, targetPackageName)
                _uiStateFlow.value =
                    Stateful.Success(createTargetAccessUiState(targetPackageName, accessStates))
            } catch (e: Exception) {
                _uiStateFlow.value = Stateful.Failure(throwable = e)
            }
        }
    }

    private fun createTargetAccessUiState(
        targetPackageName: String,
        accessStates: Map<String, Int> = emptyMap(),
    ): TargetAccessUiState {
        val allowedInteractorPackageNames =
            accessStates
                .filter { (_, accessState) -> accessState == ACCESS_STATE_ALLOWED }
                .keys
                .toList()
        val notAllowedInteractorPackageNames =
            accessStates
                .filter { (_, accessState) -> accessState == ACCESS_STATE_NOT_ALLOWED }
                .keys
                .toList()
        return TargetAccessUiState(
            targetPackageName,
            allowedInteractorPackageNames,
            notAllowedInteractorPackageNames,
        )
    }
}

data class TargetAccessUiState(
    val targetPackageName: String,
    val allowedInteractorPackageNames: List<String> = emptyList(),
    val notAllowedInteractorPackageNames: List<String> = emptyList(),
)

/** Factory for [TargetAccessViewModel]. */
class TargetAccessViewModelFactory(
    private val application: Application,
    private val targetPackageName: String,
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>, extras: CreationExtras): T {
        val appInteractionRepository = AppInteractionRepository.getInstance(application)
        val getAccessStateUseCase = GetAccessStateUseCase(appInteractionRepository)
        return TargetAccessViewModel(
            application,
            targetPackageName,
            appInteractionRepository,
            getAccessStateUseCase,
        )
            as T
    }
}
