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
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.CreationExtras
import com.android.permissioncontroller.appinteraction.data.repository.AppInteractionRepository
import com.android.permissioncontroller.appinteraction.domain.usecase.GetAccessRequestStateUseCase
import com.android.permissioncontroller.appinteraction.domain.usecase.GetAccessRequestStateUseCase.Companion.APP_INTERACTION_UI_STATE_GRANTED
import com.android.permissioncontroller.appinteraction.domain.usecase.GetAccessRequestStateUseCase.Companion.APP_INTERACTION_UI_STATE_UNREQUESTABLE
import com.android.permissioncontroller.appinteraction.domain.usecase.UpdateAccessUseCase
import com.android.permissioncontroller.common.model.Stateful
import com.android.permissioncontroller.data.repository.v31.PackageChangeListener
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

class ManageAccessViewModel(
    application: Application,
    private val interactorPackageName: String,
    private val targetPackageName: String,
    private val appInteractionRepository: AppInteractionRepository,
    private val getAccessRequestStateUseCase: GetAccessRequestStateUseCase,
    private val updateAccessUseCase: UpdateAccessUseCase,
    scope: CoroutineScope? = null,
    val dispatcher: CoroutineDispatcher = Dispatchers.Default,
) : AndroidViewModel(application) {
    private val coroutineScope = scope ?: viewModelScope

    private val accessChangedListener = OnAppInteractionAccessChangedListener { refresh() }
    private val packageChangeListener = PackageChangeListener(::refresh)

    private val _uiStateFlow = MutableStateFlow<Stateful<ManageAccessUiState>>(Stateful.Loading())
    val uiStateFlow: StateFlow<Stateful<ManageAccessUiState>> = _uiStateFlow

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
                val grantState =
                    getAccessRequestStateUseCase(interactorPackageName, targetPackageName)
                _uiStateFlow.value =
                    if (grantState != APP_INTERACTION_UI_STATE_UNREQUESTABLE) {
                        Stateful.Success(
                            ManageAccessUiState(
                                interactorPackageName,
                                targetPackageName,
                                grantState == APP_INTERACTION_UI_STATE_GRANTED,
                            )
                        )
                    } else {
                        Stateful.Failure(
                            throwable =
                                IllegalArgumentException("APP_INTERACTION_UI_STATE_UNREQUESTABLE")
                        )
                    }
            } catch (e: Exception) {
                _uiStateFlow.value = Stateful.Failure(throwable = e)
            }
        }
    }

    fun updateAccessState(granted: Boolean) {
        coroutineScope.launch(dispatcher) {
            updateAccessUseCase(interactorPackageName, targetPackageName, granted)
        }
    }
}

/** The data class for UI state of ManageAccess screen. */
data class ManageAccessUiState(
    val interactorPackageName: String,
    val targetPackageName: String,
    val accessGranted: Boolean,
)

@RequiresApi(Build.VERSION_CODES.CINNAMON_BUN)
class ManageAccessViewModelFactory(
    private val application: Application,
    private val interactorPackageName: String,
    private val targetPackageName: String,
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>, extras: CreationExtras): T {
        val appInteractionRepository = AppInteractionRepository.getInstance(application)
        val getAccessRequestStateUseCase = GetAccessRequestStateUseCase(appInteractionRepository)
        val updateAccessUseCase = UpdateAccessUseCase(appInteractionRepository)
        return ManageAccessViewModel(
            application,
            interactorPackageName,
            targetPackageName,
            appInteractionRepository,
            getAccessRequestStateUseCase,
            updateAccessUseCase,
        )
            as T
    }
}
