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
import android.os.UserHandle
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.CreationExtras
import com.android.permissioncontroller.appinteraction.data.repository.AppInteractionRepository
import com.android.permissioncontroller.appinteraction.data.repository.DefaultAssistantRepository
import com.android.permissioncontroller.appinteraction.domain.usecase.GetAccessStateUseCase
import com.android.permissioncontroller.appinteraction.domain.usecase.GetAccessStateUseCase.Companion.ACCESS_STATE_ALLOWED
import com.android.permissioncontroller.common.model.Stateful
import com.android.permissioncontroller.data.repository.v31.PackageChangeListener
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

class InteractorListViewModel(
    private val application: Application,
    private val user: UserHandle,
    private val appInteractionRepository: AppInteractionRepository,
    private val defaultAssistantRepository: DefaultAssistantRepository,
    private val getAccessStateUseCase: GetAccessStateUseCase,
    scope: CoroutineScope? = null,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
) : AndroidViewModel(application) {
    private val coroutineScope = scope ?: viewModelScope

    private val accessChangedListener = OnAppInteractionAccessChangedListener { refresh() }
    private val defaultAssistantChangedListener = { refresh() }
    private val packageChangeListener = PackageChangeListener(::refresh)

    // Backing property to avoid state updates from other classes
    private val _uiStateFlow = MutableStateFlow<Stateful<InteractorListUiState>>(Stateful.Loading())
    val uiStateFlow: StateFlow<Stateful<InteractorListUiState>> = _uiStateFlow

    init {
        appInteractionRepository.addAccessChangedListener(
            ContextCompat.getMainExecutor(application.applicationContext),
            accessChangedListener,
        )
        defaultAssistantRepository.addOnDefaultAssistantChangedListener(
            ContextCompat.getMainExecutor(application.applicationContext),
            defaultAssistantChangedListener,
            user,
        )
        packageChangeListener.register()
        refresh()
    }

    override fun onCleared() {
        appInteractionRepository.removeAccessChangedListener(accessChangedListener)
        defaultAssistantRepository.removeOnDefaultAssistantChangedListener(
            defaultAssistantChangedListener,
            user,
        )
        packageChangeListener.unregister()
    }

    private fun refresh() {
        coroutineScope.launch(dispatcher) {
            try {
                val defaultAssistant = defaultAssistantRepository.getDefaultAssistant(user)
                val interactorPackageNames = appInteractionRepository.getInteractorPackageNames()
                val deviceAssistancePackageNames =
                    appInteractionRepository.getDeviceAssistancePackageNames(application).toSet()
                val allowedTargetCount =
                    interactorPackageNames.associateWith { interactorPackageName ->
                        getAccessStateUseCase
                            .forInteractor(interactorPackageName)
                            .filterValues { it == ACCESS_STATE_ALLOWED }
                            .keys
                            .distinctBy {
                                if (
                                    it == AppInteractionRepository.DEVICE_ASSISTANCE_PACKAGE_NAME ||
                                        it in deviceAssistancePackageNames
                                ) {
                                    AppInteractionRepository.DEVICE_ASSISTANCE_PACKAGE_NAME
                                } else {
                                    it
                                }
                            }
                            .size
                    }
                _uiStateFlow.value =
                    Stateful.Success(createUiState(defaultAssistant, allowedTargetCount))
            } catch (e: Exception) {
                _uiStateFlow.value = Stateful.Failure(throwable = e)
            }
        }
    }

    private fun createUiState(
        defaultAssistant: String?,
        allowedTargetCount: Map<String, Int>,
    ): InteractorListUiState {
        val defaultInteractorsAllowedTargetCount = allowedTargetCount.filterKeys {
            it == defaultAssistant
        }
        val nonDefaultInteractorsAllowedTargetCount = allowedTargetCount.filterKeys {
            it != defaultAssistant
        }

        return InteractorListUiState(
            defaultInteractorsAllowedTargetCount,
            nonDefaultInteractorsAllowedTargetCount,
        )
    }
}

data class InteractorListUiState(
    val defaultInteractorsAllowedTargetCount: Map<String, Int> = emptyMap(),
    val nonDefaultInteractorsAllowedTargetCount: Map<String, Int> = emptyMap(),
)

/** Factory for [InteractorListViewModel]. */
class InteractorListViewModelFactory(
    private val application: Application,
    private val user: UserHandle,
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>, extras: CreationExtras): T {
        val appInteractionRepository = AppInteractionRepository.getInstance(application)
        val defaultAssistantRepository = DefaultAssistantRepository.getInstance(application)
        val getAccessStateUseCase = GetAccessStateUseCase(appInteractionRepository)
        return InteractorListViewModel(
            application,
            user,
            appInteractionRepository,
            defaultAssistantRepository,
            getAccessStateUseCase,
        )
            as T
    }
}
