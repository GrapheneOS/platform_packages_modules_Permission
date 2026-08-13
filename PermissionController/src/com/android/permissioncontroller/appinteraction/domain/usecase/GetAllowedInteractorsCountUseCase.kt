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

package com.android.permissioncontroller.appinteraction.domain.usecase

import android.app.OnAppInteractionAccessChangedListener
import com.android.permissioncontroller.appinteraction.data.repository.AppInteractionRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

/** Use case exposing a continuous stream of the allowed interactors count. */
class GetAllowedInteractorsCountUseCase(
    private val repository: AppInteractionRepository,
    private val getAccessStateUseCase: GetAccessStateUseCase = GetAccessStateUseCase(repository),
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    /** Returns a Flow emitting the allowed count. */
    operator fun invoke(): Flow<Int> =
        getAccessChangeTriggerFlow()
            .map { calculateAllowedInteractorsCount() }
            .distinctUntilChanged()
            .flowOn(dispatcher)

    /** Returns a Flow emitting the allowed count for a specific target app. */
    operator fun invoke(targetPackageName: String): Flow<Int?> =
        getAccessChangeTriggerFlow()
            .map { calculateAllowedInteractorsCount(targetPackageName) }
            .distinctUntilChanged()
            .flowOn(dispatcher)

    private fun getAccessChangeTriggerFlow(): Flow<Unit> =
        callbackFlow {
                val listener = OnAppInteractionAccessChangedListener { trySend(Unit) }
                repository.addAccessChangedListener(Dispatchers.Default.asExecutor(), listener)
                trySend(Unit)
                awaitClose { repository.removeAccessChangedListener(listener) }
            }
            .conflate()

    private suspend fun calculateAllowedInteractorsCount(): Int {
        val interactors = repository.getInteractorPackageNames()
        return interactors.count { interactor ->
            val targets = repository.getTargetPackageNamesForInteractor(interactor)
            val states = getAccessStateUseCase(interactor, targets)
            states.containsValue(GetAccessStateUseCase.ACCESS_STATE_ALLOWED)
        }
    }

    private fun calculateAllowedInteractorsCount(targetPackageName: String): Int? {
        val targetFlags = repository.getTargetAccessFlags(targetPackageName) ?: return null
        return targetFlags.values.count {
            GetAccessStateUseCase.getAccessState(it) == GetAccessStateUseCase.ACCESS_STATE_ALLOWED
        }
    }
}
