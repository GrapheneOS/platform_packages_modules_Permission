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
package com.android.permissioncontroller.appinteraction.domain.usecase

import android.app.AppInteractionManager.ACCESS_FLAG_USER_GRANTED
import android.app.AppInteractionManager.ACCESS_FLAG_USER_REVOKED
import com.android.permissioncontroller.appinteraction.data.repository.AppInteractionRepository

/**
 * This use case gets a map of access request states for a specified interactor and target packages.
 *
 * <p> Filters out [ACCESS_REQUEST_STATE_UNREQUESTABLE] and maps [ACCESS_REQUEST_STATE_GRANTED] and
 * [ACCESS_REQUEST_STATE_DENIED] to true and false respectively
 *
 * @param appInteractionRepository The repository to use to get the app function interactors.
 */
class GetAccessRequestStateUseCase(private val appInteractionRepository: AppInteractionRepository) {
    suspend operator fun invoke(
        interactorPackageName: String,
        targetPackageNames: List<String>,
    ): Map<String, Boolean> {
        val interactorTargetAccessMap = mutableMapOf<String, Boolean>()
        for (targetPackageName in targetPackageNames) {
            val accessRequestState =
                getAppInteractionUiState(
                    appInteractionRepository.getAccessFlags(
                        interactorPackageName,
                        targetPackageName,
                    )
                )
            if (accessRequestState == APP_INTERACTION_UI_STATE_UNREQUESTABLE) {
                continue
            }
            interactorTargetAccessMap[targetPackageName] =
                accessRequestState == APP_INTERACTION_UI_STATE_GRANTED
        }
        return interactorTargetAccessMap
    }

    suspend operator fun invoke(
        interactorPackageNames: List<String>,
        targetPackageName: String,
    ): Map<String, Boolean> {
        val interactorTargetAccessMap = mutableMapOf<String, Boolean>()
        for (interactorPackageName in interactorPackageNames) {
            val accessRequestState =
                getAppInteractionUiState(
                    appInteractionRepository.getAccessFlags(
                        interactorPackageName,
                        targetPackageName,
                    )
                )
            if (accessRequestState == APP_INTERACTION_UI_STATE_UNREQUESTABLE) {
                continue
            }
            interactorTargetAccessMap[interactorPackageName] =
                accessRequestState == APP_INTERACTION_UI_STATE_GRANTED
        }
        return interactorTargetAccessMap
    }

    suspend operator fun invoke(interactorPackageName: String, targetPackageName: String): Int =
        getAppInteractionUiState(
            appInteractionRepository.getAccessFlags(interactorPackageName, targetPackageName)
        )

    private fun getAppInteractionUiState(accessFlag: Int): Int {
        // TODO (b/526719903): This is just a placeholder logic. Add the UI state logic as needed
        // when working on b/526719903.
        if (accessFlag and ACCESS_FLAG_USER_GRANTED != 0) {
            return APP_INTERACTION_UI_STATE_GRANTED
        }
        if (accessFlag and ACCESS_FLAG_USER_REVOKED != 0) {
            return APP_INTERACTION_UI_STATE_DENIED
        }
        return APP_INTERACTION_UI_STATE_UNREQUESTABLE
    }

    companion object {
        const val APP_INTERACTION_UI_STATE_DENIED = 0
        const val APP_INTERACTION_UI_STATE_GRANTED = 1
        const val APP_INTERACTION_UI_STATE_UNREQUESTABLE = 2
    }
}
