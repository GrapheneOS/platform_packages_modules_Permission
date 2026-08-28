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

package com.android.permissioncontroller.appinteraction.domain.model.v31

import android.graphics.drawable.Drawable

/**
 * Model for an app interaction interactor or target package.
 *
 * @param packageName The package name of the app interaction interactor.
 * @param label The label of the app interaction interactor.
 * @param icon The icon of the app interaction interactor.
 */
data class AppInteractionPackageInfo(
    val packageName: String,
    val label: String,
    val icon: Drawable?,
    val isDeviceAssistancePackage: Boolean,
)
