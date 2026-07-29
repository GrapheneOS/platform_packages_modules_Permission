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

package com.android.permissioncontroller.permission.ui.auto.dashboard

import android.app.Application
import android.content.Context
import android.os.Build
import android.text.format.DateFormat
import androidx.annotation.RequiresApi
import com.android.car.ui.preference.CarUiPreference
import com.android.permissioncontroller.appinteraction.domain.model.InteractorTimelineItem
import com.android.permissioncontroller.permission.utils.KotlinUtils

/** Preference that displays an interactor usage for an app. */
@RequiresApi(Build.VERSION_CODES.CINNAMON_BUN)
class AutoInteractorHistoryPreference(
    context: Context,
    historyPreferenceData: InteractorTimelineItem,
) : CarUiPreference(context) {

    init {
        title =
            KotlinUtils.getPackageLabel(
                context.applicationContext as Application,
                historyPreferenceData.targetPackageName,
                historyPreferenceData.user,
            )
        summary = DateFormat.getTimeFormat(context).format(historyPreferenceData.lastAccessTime)
        icon =
            KotlinUtils.getBadgedPackageIcon(
                context.applicationContext as Application,
                historyPreferenceData.targetPackageName,
                historyPreferenceData.user,
            )
        isSelectable = false
    }
}
