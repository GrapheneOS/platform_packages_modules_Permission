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
import com.android.permissioncontroller.appinteraction.domain.usecase.GetAccessStateUseCase.Companion.ACCESS_STATE_ASK_EVERY_TIME
import com.android.permissioncontroller.appinteraction.domain.usecase.GetAccessStateUseCase.Companion.ACCESS_STATE_NOT_ALLOWED
import com.android.permissioncontroller.common.model.Stateful
import com.android.permissioncontroller.data.repository.v31.PackageChangeListener
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

class InteractorAccessViewModel(
    application: Application,
    private val interactorPackageName: String,
    private val appInteractionRepository: AppInteractionRepository,
    private val getAccessStateUseCase: GetAccessStateUseCase,
    scope: CoroutineScope? = null,
    val dispatcher: CoroutineDispatcher = Dispatchers.Default,
) : AndroidViewModel(application) {
    private val coroutineScope = scope ?: viewModelScope

    private val accessChangedListener = OnAppInteractionAccessChangedListener { refresh() }
    private val packageChangeListener = PackageChangeListener(::refresh)

    // Backing property to avoid state updates from other classes
    private val _uiStateFlow =
        MutableStateFlow<Stateful<InteractorAccessUiState>>(Stateful.Loading())
    val uiStateFlow: StateFlow<Stateful<InteractorAccessUiState>> = _uiStateFlow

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
                val targetPackageNames =
                    appInteractionRepository.getTargetPackageNamesForInteractor(
                        interactorPackageName
                    )
                val accessStates = getAccessStateUseCase(interactorPackageName, targetPackageNames)
                _uiStateFlow.value =
                    Stateful.Success(
                        createInteractorAccessUiState(interactorPackageName, accessStates)
                    )
            } catch (e: Exception) {
                _uiStateFlow.value = Stateful.Failure(throwable = e)
            }
        }
    }

    private fun createInteractorAccessUiState(
        interactorPackageName: String,
        accessStates: Map<String, Int> = emptyMap(),
    ): InteractorAccessUiState {
        val allowedTargets = mutableListOf<String>()
        val askEveryTimeTargets = mutableListOf<String>()
        val notAllowedTargets = mutableListOf<String>()
        accessStates.forEach { (targetPackageName, accessState) ->
            when (accessState) {
                ACCESS_STATE_ALLOWED -> allowedTargets.add(targetPackageName)
                ACCESS_STATE_ASK_EVERY_TIME -> askEveryTimeTargets.add(targetPackageName)
                ACCESS_STATE_NOT_ALLOWED -> notAllowedTargets.add(targetPackageName)
            }
        }

        return InteractorAccessUiState(
            interactorPackageName,
            allowedTargets,
            askEveryTimeTargets,
            notAllowedTargets,
        )
    }
}

data class InteractorAccessUiState(
    val interactorPackageName: String,
    val allowedTargetPackageNames: List<String> = emptyList(),
    val askEveryTimeTargetPackageNames: List<String> = emptyList(),
    val notAllowedTargetPackageNames: List<String> = emptyList(),
)

/** Factory for [InteractorAccessViewModel]. */
class InteractorAccessViewModelFactory(
    private val application: Application,
    private val interactorPackageName: String,
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>, extras: CreationExtras): T {
        val appInteractionRepository = AppInteractionRepository.getInstance(application)
        val getAccessStateUseCase = GetAccessStateUseCase(appInteractionRepository)
        return InteractorAccessViewModel(
            application,
            interactorPackageName,
            appInteractionRepository,
            getAccessStateUseCase,
        )
            as T
    }
}
