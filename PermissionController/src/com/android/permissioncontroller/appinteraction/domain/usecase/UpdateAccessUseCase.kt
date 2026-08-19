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

import android.app.AppInteractionManager.ACCESS_FLAG_ONE_TIME
import android.app.AppInteractionManager.ACCESS_FLAG_OTHER_GRANTED
import android.app.AppInteractionManager.ACCESS_FLAG_OTHER_REVOKED
import android.app.AppInteractionManager.ACCESS_FLAG_UNREQUESTABLE
import android.app.AppInteractionManager.ACCESS_FLAG_USER_GRANTED
import android.app.AppInteractionManager.ACCESS_FLAG_USER_REVOKED
import com.android.permissioncontroller.appinteraction.data.repository.AppInteractionRepository
import com.android.permissioncontroller.appinteraction.domain.usecase.GetAccessStateUseCase.Companion.ACCESS_STATE_ALLOWED
import com.android.permissioncontroller.appinteraction.domain.usecase.GetAccessStateUseCase.Companion.ACCESS_STATE_ASK_EVERY_TIME
import com.android.permissioncontroller.appinteraction.domain.usecase.GetAccessStateUseCase.Companion.ACCESS_STATE_NOT_ALLOWED

/**
 * This use case updates access state for a specified interactor and target packages.
 *
 * @param appInteractionRepository The repository to use to get the app function interactors.
 */
class UpdateAccessUseCase(private val appInteractionRepository: AppInteractionRepository) {
    suspend operator fun invoke(
        interactorPackageName: String,
        targetPackageName: String,
        accessState: Int,
    ) =
        when (accessState) {
            ACCESS_STATE_ALLOWED ->
                appInteractionRepository.updateAccessFlags(
                    interactorPackageName,
                    targetPackageName,
                    ACCESS_FLAG_OTHER_REVOKED or
                        ACCESS_FLAG_USER_GRANTED or
                        ACCESS_FLAG_USER_REVOKED or
                        ACCESS_FLAG_ONE_TIME or
                        ACCESS_FLAG_UNREQUESTABLE,
                    ACCESS_FLAG_USER_GRANTED,
                )
            ACCESS_STATE_ASK_EVERY_TIME ->
                appInteractionRepository.updateAccessFlags(
                    interactorPackageName,
                    targetPackageName,
                    ACCESS_FLAG_OTHER_GRANTED or
                        ACCESS_FLAG_USER_GRANTED or
                        ACCESS_FLAG_USER_REVOKED or
                        ACCESS_FLAG_ONE_TIME or
                        ACCESS_FLAG_UNREQUESTABLE,
                    ACCESS_FLAG_USER_REVOKED or ACCESS_FLAG_ONE_TIME,
                )
            ACCESS_STATE_NOT_ALLOWED ->
                appInteractionRepository.updateAccessFlags(
                    interactorPackageName,
                    targetPackageName,
                    ACCESS_FLAG_OTHER_GRANTED or
                        ACCESS_FLAG_USER_GRANTED or
                        ACCESS_FLAG_USER_REVOKED or
                        ACCESS_FLAG_ONE_TIME,
                    ACCESS_FLAG_USER_REVOKED,
                )
            else -> error("Unknown access state $accessState")
        }
}
