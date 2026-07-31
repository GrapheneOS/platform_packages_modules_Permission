/*
 * Copyright 2026 The Android Open Source Project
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
package com.android.permissioncontroller.wear.permission.components.material3

import androidx.compose.runtime.Composable
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback

/** Haptic feedback utilities for Wear OS Permission components. */

/** A no-op [HapticFeedback] used to suppress haptics for interactive disabled-like controls. */
internal object NoHapticFeedback : HapticFeedback {
    override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
        // No-op: Suppress tactile haptics
    }
}

/**
 * Returns [NoHapticFeedback] when this toggle style is
 * [WearPermissionToggleControlStyle.DisabledLike], otherwise returns the active
 * [LocalHapticFeedback].
 */
@Composable
internal fun WearPermissionToggleControlStyle.hapticFeedback(): HapticFeedback =
    if (this == WearPermissionToggleControlStyle.DisabledLike) {
        NoHapticFeedback
    } else {
        LocalHapticFeedback.current
    }

/**
 * Returns [NoHapticFeedback] when this button style is [WearPermissionButtonStyle.DisabledLike],
 * otherwise returns the active [LocalHapticFeedback].
 */
@Composable
internal fun WearPermissionButtonStyle.hapticFeedback(): HapticFeedback =
    if (this == WearPermissionButtonStyle.DisabledLike) {
        NoHapticFeedback
    } else {
        LocalHapticFeedback.current
    }
