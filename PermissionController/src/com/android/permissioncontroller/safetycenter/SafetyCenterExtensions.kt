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

package com.android.permissioncontroller.safetycenter

import android.os.Build
import android.safetycenter.SafetyCenterManager
import android.safetycenter.SafetyEvent
import android.safetycenter.SafetySourceData
import android.util.Log
import androidx.annotation.RequiresApi

private const val LOG_TAG = "SafetyCenterExtensions"

/** Tries to set safety source data, but catches potential exceptions. */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
fun SafetyCenterManager.trySetSafetySourceData(
    safetySourceId: String,
    safetySourceData: SafetySourceData?,
    safetyEvent: SafetyEvent,
) {
    try {
        setSafetySourceData(safetySourceId, safetySourceData, safetyEvent)
    } catch (e: IllegalArgumentException) {
        Log.w(LOG_TAG, "Failed to send data to Safety Center for $safetySourceId", e)
    } catch (e: Exception) {
        Log.e(
            LOG_TAG,
            "Unexpected exception while sending data to Safety Center for $safetySourceId",
            e,
        )
    }
}
