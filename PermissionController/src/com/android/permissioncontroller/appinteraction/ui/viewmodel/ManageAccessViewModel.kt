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
import android.os.UserHandle
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.CreationExtras
import com.android.permissioncontroller.appinteraction.data.repository.AppInteractionRepository
import com.android.permissioncontroller.appinteraction.data.repository.DefaultAssistantRepository
import com.android.permissioncontroller.appinteraction.domain.usecase.GetAccessStateUseCase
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
    private val user: UserHandle,
    private val appInteractionRepository: AppInteractionRepository,
    private val defaultAssistantRepository: DefaultAssistantRepository,
    private val updateAccessUseCase: UpdateAccessUseCase,
    val state: SavedStateHandle = SavedStateHandle(emptyMap()),
    scope: CoroutineScope? = null,
    val dispatcher: CoroutineDispatcher = Dispatchers.Default,
) : AndroidViewModel(application) {
    private val coroutineScope = scope ?: viewModelScope

    private val accessChangedListener = OnAppInteractionAccessChangedListener { refresh() }
    private val defaultAssistantChangedListener = { refresh() }
    private val packageChangeListener = PackageChangeListener(::refresh)

    private val _uiStateFlow = MutableStateFlow<Stateful<ManageAccessUiState>>(Stateful.Loading())
    val uiStateFlow: StateFlow<Stateful<ManageAccessUiState>> = _uiStateFlow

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
                val accessInfo =
                    appInteractionRepository.getAccessInfo(
                        interactorPackageName,
                        targetPackageName,
                    )!!
                val isVisibleForAssistant =
                    defaultAssistantRepository.isVisibleForAssistant(
                        interactorPackageName,
                        user,
                    )
                val defaultAssistant = defaultAssistantRepository.getDefaultAssistant(user)
                _uiStateFlow.value =
                    Stateful.Success(
                        ManageAccessUiState(
                            interactorPackageName,
                            targetPackageName,
                            GetAccessStateUseCase.getAccessState(accessInfo.accessFlags),
                            accessInfo.isAppFunctionSupported,
                            accessInfo.isComputerControlSupported,
                            isVisibleForAssistant,
                            interactorPackageName == defaultAssistant,
                            state[KEY_HOW_IT_WORKS_EXPANDED] ?: false,
                            state[KEY_DEFAULT_ASSISTANT_BANNER_DISMISSED] ?: false,
                        )
                    )
            } catch (e: Exception) {
                _uiStateFlow.value = Stateful.Failure(throwable = e)
            }
        }
    }

    fun updateAccessState(accessState: Int) {
        coroutineScope.launch(dispatcher) {
            updateAccessUseCase(interactorPackageName, targetPackageName, accessState)
        }
    }

    fun isHowItWorkExpanded(): Boolean =
        (_uiStateFlow.value as? Stateful.Success)?.value?.isHowItWorksExpanded ?: false

    fun setHowItWorksExpanded(toExpand: Boolean) {
        if (toExpand != state[KEY_HOW_IT_WORKS_EXPANDED]) {
            state[KEY_HOW_IT_WORKS_EXPANDED] = toExpand
        }
        refresh()
    }

    fun isDefaultAssistantBannerDismissed(): Boolean =
        (_uiStateFlow.value as? Stateful.Success)?.value?.isDefaultAssistantBannerDismissed ?: false

    fun dismissDefaultAssistantBanner() {
        state[KEY_DEFAULT_ASSISTANT_BANNER_DISMISSED] = true
        refresh()
    }

    companion object {
        private val KEY_HOW_IT_WORKS_EXPANDED =
            ManageAccessViewModel::class.java.name + ".state.HOW_IT_WORKS_EXPANDED"
        private val KEY_DEFAULT_ASSISTANT_BANNER_DISMISSED =
            ManageAccessViewModel::class.java.name + ".state.DEFAULT_ASSISTANT_BANNER_DISMISSED"
    }
}

/** The data class for UI state of ManageAccess screen. */
data class ManageAccessUiState(
    val interactorPackageName: String,
    val targetPackageName: String,
    val accessState: Int,
    val isAppFunctionSupported: Boolean,
    val isComputerControlSupported: Boolean,
    val isVisibleForAssistant: Boolean,
    val isDefaultAssistant: Boolean,
    val isHowItWorksExpanded: Boolean,
    val isDefaultAssistantBannerDismissed: Boolean,
)

@RequiresApi(Build.VERSION_CODES.CINNAMON_BUN)
class ManageAccessViewModelFactory(
    private val application: Application,
    private val interactorPackageName: String,
    private val targetPackageName: String,
    private val user: UserHandle,
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>, extras: CreationExtras): T {
        val appInteractionRepository = AppInteractionRepository.getInstance(application)
        val defaultAssistantRepository = DefaultAssistantRepository.getInstance(application)
        val updateAccessUseCase = UpdateAccessUseCase(appInteractionRepository)
        return ManageAccessViewModel(
            application,
            interactorPackageName,
            targetPackageName,
            user,
            appInteractionRepository,
            defaultAssistantRepository,
            updateAccessUseCase,
        )
            as T
    }
}
