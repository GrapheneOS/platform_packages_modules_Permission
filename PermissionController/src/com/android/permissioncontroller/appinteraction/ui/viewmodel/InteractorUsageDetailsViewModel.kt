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
import android.os.UserHandle
import androidx.annotation.RequiresApi
import androidx.annotation.VisibleForTesting
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.CreationExtras
import com.android.permissioncontroller.appinteraction.data.repository.AppInteractionRepository
import com.android.permissioncontroller.appinteraction.domain.model.InteractorTimelineItem
import com.android.permissioncontroller.appinteraction.domain.usecase.GetInteractorUsageDetailsUseCase
import com.android.permissioncontroller.appinteraction.domain.usecase.GetInteractorUsageDetailsUseCase.Companion.KEY_PAST_24_HOURS
import com.android.permissioncontroller.appinteraction.domain.usecase.GetInteractorUsageDetailsUseCase.Companion.KEY_PAST_7_DAYS
import com.android.permissioncontroller.common.model.Stateful
import com.android.permissioncontroller.pm.data.repository.v31.PackageRepository
import kotlin.String
import kotlin.collections.Map
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch

/** The ViewModel for the interactors timeline page. */
@RequiresApi(Build.VERSION_CODES_FULL.CINNAMON_BUN)
class InteractorUsageDetailsViewModel(
    app: Application,
    private val interactorPackageName: String,
    private val user: UserHandle,
    private val packageRepository: PackageRepository,
    private val getAppFunctionInteractorUsageDetailsUseCase: GetInteractorUsageDetailsUseCase,
    val state: SavedStateHandle = SavedStateHandle(emptyMap()),
    scope: CoroutineScope? = null,
    private val defaultDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : AndroidViewModel(app) {
    private val coroutineScope = scope ?: viewModelScope

    private val show7DaysFlow = MutableStateFlow(state[KEY_SHOULD_SHOW_7_DAYS] ?: false)

    fun getShow7Days(): Boolean = show7DaysFlow.value

    private val interactorUsageDetailsStateFlow =
        MutableStateFlow<Stateful<Map<String, List<InteractorTimelineItem>>>>(Stateful.Loading())

    init {
        coroutineScope.launch(defaultDispatcher) {
            try {
                val interactorUsageDetailsUseCase =
                    getAppFunctionInteractorUsageDetailsUseCase(
                        app.applicationContext,
                        interactorPackageName,
                        user,
                    )
                interactorUsageDetailsStateFlow.value =
                    Stateful.Success(interactorUsageDetailsUseCase)
            } catch (e: Exception) {
                interactorUsageDetailsStateFlow.value = Stateful.Failure(throwable = e)
            }
        }
    }

    @VisibleForTesting
    val interactorUsageDetailsUiDataFlow: Flow<InteractorUsageDetailsUiState> by lazy {
        combine(interactorUsageDetailsStateFlow, show7DaysFlow) {
                interactorUsageDetailsState,
                show7Days ->
                buildInteractorUsageDetailsUiState(interactorUsageDetailsState, show7Days)
            }
            .flowOn(defaultDispatcher)
    }

    private fun buildInteractorUsageDetailsUiState(
        interactorUsageDetailsState: Stateful<Map<String, List<InteractorTimelineItem>>>,
        show7Days: Boolean,
    ): InteractorUsageDetailsUiState {
        when (interactorUsageDetailsState) {
            is Stateful.Loading -> return InteractorUsageDetailsUiState.Loading
            is Stateful.Failure ->
                return InteractorUsageDetailsUiState.Failure(interactorUsageDetailsState.throwable)
            is Stateful.Success -> {
                val show7DaysKey =
                    if (show7Days) {
                        KEY_PAST_7_DAYS
                    } else {
                        KEY_PAST_24_HOURS
                    }
                val interactorUsageDetails = interactorUsageDetailsState.value[show7DaysKey]
                val agentTimelineItems = interactorUsageDetails ?: emptyList()
                return InteractorUsageDetailsUiState.Success(
                    packageRepository.getPackageUid(interactorPackageName, user),
                    interactorPackageName,
                    getSettingsPackageName(user)!!,
                    agentTimelineItems,
                    show7Days,
                )
            }
        }
    }

    fun updateShow7DaysToggle(show7Days: Boolean) {
        if (show7Days != state[KEY_SHOULD_SHOW_7_DAYS]) {
            state[KEY_SHOULD_SHOW_7_DAYS] = show7Days
        }
        show7DaysFlow.compareAndSet(!show7Days, show7Days)
    }

    /**
     * Returns the package name for the Settings App. See more in
     * [PackageRepository.getSettingsPackageName]
     */
    fun getSettingsPackageName(user: UserHandle): String? =
        packageRepository.getSettingsPackageName(user)

    companion object {
        private const val KEY_SHOULD_SHOW_7_DAYS = "show7Days"
    }
}

@RequiresApi(Build.VERSION_CODES_FULL.CINNAMON_BUN)
sealed class InteractorUsageDetailsUiState {
    data object Loading : InteractorUsageDetailsUiState()

    data class Failure(val throwable: Throwable) : InteractorUsageDetailsUiState()

    data class Success(
        val interactorUid: Int,
        val interactorPackageName: String,
        val settingsPackageName: String,
        val interactorTimelineItems: List<InteractorTimelineItem>,
        val show7Days: Boolean,
    ) : InteractorUsageDetailsUiState()
}

/** Factory for [InteractorUsageDetailsViewModel]. */
@RequiresApi(Build.VERSION_CODES_FULL.CINNAMON_BUN)
class InteractorUsageDetailsViewModelFactory(
    val app: Application,
    private val interactorPackageName: String,
    private val user: UserHandle,
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>, extras: CreationExtras): T {
        val packageRepository = PackageRepository.getInstance(app)
        val appInteractionRepository = AppInteractionRepository.getInstance(app)
        val useCase = GetInteractorUsageDetailsUseCase(appInteractionRepository, packageRepository)
        return InteractorUsageDetailsViewModel(
            app,
            interactorPackageName,
            user,
            packageRepository,
            useCase,
            extras.createSavedStateHandle(),
        )
            as T
    }
}
