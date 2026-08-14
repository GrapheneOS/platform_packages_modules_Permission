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

import android.annotation.SuppressLint
import android.app.AppInteractionManager.ACCESS_FLAG_COMPAT_GRANTED
import android.app.AppInteractionManager.ACCESS_FLAG_ONE_TIME
import android.app.AppInteractionManager.ACCESS_FLAG_OTHER_GRANTED
import android.app.AppInteractionManager.ACCESS_FLAG_OTHER_REVOKED
import android.app.AppInteractionManager.ACCESS_FLAG_UPGRADE_GRANTED
import android.app.AppInteractionManager.ACCESS_FLAG_USER_GRANTED
import android.app.AppInteractionManager.ACCESS_FLAG_USER_REVOKED
import com.android.permissioncontroller.appinteraction.data.repository.AppInteractionRepository

/**
 * This use case gets a map of access states for a specified interactor and target packages.
 *
 * @param appInteractionRepository The repository to use to get the interactors.
 */
class GetAccessStateUseCase(private val appInteractionRepository: AppInteractionRepository) {
    suspend operator fun invoke(
        interactorPackageName: String,
        targetPackageNames: List<String>,
    ): Map<String, Int> = targetPackageNames.associateWith { targetPackageName ->
        getAccessState(
            appInteractionRepository.getAccessFlags(interactorPackageName, targetPackageName)
        )
    }

    suspend operator fun invoke(
        interactorPackageNames: List<String>,
        targetPackageName: String,
    ): Map<String, Int> = interactorPackageNames.associateWith { interactorPackageName ->
        getAccessState(
            appInteractionRepository.getAccessFlags(interactorPackageName, targetPackageName)
        )
    }

    suspend operator fun invoke(interactorPackageName: String, targetPackageName: String): Int =
        getAccessState(
            appInteractionRepository.getAccessFlags(interactorPackageName, targetPackageName)
        )

    operator fun invoke(accessFlag: Int): Int = getAccessState(accessFlag)

    companion object {
        const val ACCESS_STATE_ALLOWED = 0
        const val ACCESS_STATE_ASK_EVERY_TIME = 1
        const val ACCESS_STATE_NOT_ALLOWED = 2

        private const val ACCESS_FLAG_MASK_DEFAULT_GRANTED =
            ACCESS_FLAG_UPGRADE_GRANTED or ACCESS_FLAG_COMPAT_GRANTED

        @JvmStatic
        @SuppressLint("FlaggedApi")
        fun getAccessState(accessFlag: Int): Int =
            when {
                accessFlag and ACCESS_FLAG_OTHER_GRANTED != 0 -> ACCESS_STATE_ALLOWED
                accessFlag and ACCESS_FLAG_OTHER_REVOKED != 0 -> ACCESS_STATE_NOT_ALLOWED
                accessFlag and ACCESS_FLAG_USER_GRANTED != 0 -> ACCESS_STATE_ALLOWED
                accessFlag and ACCESS_FLAG_USER_REVOKED != 0 -> ACCESS_STATE_NOT_ALLOWED
                accessFlag and ACCESS_FLAG_MASK_DEFAULT_GRANTED != 0 -> ACCESS_STATE_ALLOWED
                accessFlag and ACCESS_FLAG_ONE_TIME != 0 -> ACCESS_STATE_ASK_EVERY_TIME
                else -> ACCESS_STATE_NOT_ALLOWED
            }
    }
}
