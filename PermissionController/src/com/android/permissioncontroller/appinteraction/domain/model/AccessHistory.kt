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

package com.android.permissioncontroller.appinteraction.domain.model

import android.os.Build
import androidx.annotation.RequiresApi

/**
 * Model for App Interaction access history
 *
 * @param interactorPackageName The package name of the interactor app
 * @param targetPackageName The package name of the target app
 * @param interactionType The type of interaction that triggered the function call
 * @param customInteractionType The custom interaction type
 * @param interactionUri A URI linking to the original interaction context
 * @param accessTime The timestamp (in milliseconds) when the app interaction was accessed
 */
@RequiresApi(Build.VERSION_CODES_FULL.CINNAMON_BUN)
data class AccessHistory(
    val interactorPackageName: String,
    val targetPackageName: String,
    val interactionType: Int?,
    val customInteractionType: String?,
    val interactionUri: String?,
    val accessTime: Long,
)
