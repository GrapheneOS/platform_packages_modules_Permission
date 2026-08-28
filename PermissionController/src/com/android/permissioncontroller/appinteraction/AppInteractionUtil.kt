/*
 * Copyright 2025 The Android Open Source Project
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

package com.android.permissioncontroller.appinteraction

import android.app.AppInteractionManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.permission.flags.Flags
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.annotation.RequiresApi
import com.android.modules.utils.build.SdkLevel
import com.android.permissioncontroller.flags.Flags.automotivePrivacyDashboardAgentActivityEnabled
import com.android.permissioncontroller.flags.Flags.privacyDashboardAgentActivityEnabled
import com.android.role.controller.compat.BuildCompat

object AppInteractionUtil {

    @JvmStatic
    @RequiresApi(Build.VERSION_CODES.CINNAMON_BUN)
    fun isValidInteractor(packageName: String, context: Context): Boolean =
        Flags.appInteractionAccessControlEnabled() &&
            packageName in
                context
                    .getSystemService(AppInteractionManager::class.java)
                    .getInteractorPackageNames()

    @JvmStatic
    @RequiresApi(Build.VERSION_CODES.CINNAMON_BUN)
    fun isValidTarget(packageName: String, context: Context): Boolean =
        Flags.appInteractionAccessControlEnabled() &&
            context
                .getSystemService(AppInteractionManager::class.java)
                .getTargetAccessFlags(packageName) != null

    // This method must be in sync with
    // com.android.server.appinteraction.AppInteractionManagerService.isAppInteractionUserControlSupported
    @JvmStatic
    @ChecksSdkIntAtLeast(api = Build.VERSION_CODES_FULL.CINNAMON_BUN_2)
    fun isAppInteractionUiEnabled(context: Context): Boolean {
        val packageManager = context.packageManager
        return BuildCompat.SDK_INT_FULL >= Build.VERSION_CODES_FULL.CINNAMON_BUN_2 &&
            Flags.appInteractionAccessControlEnabled() &&
            !packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK) &&
            !packageManager.hasSystemFeature(PackageManager.FEATURE_AUTOMOTIVE) &&
            !packageManager.hasSystemFeature(PackageManager.FEATURE_WATCH)
    }

    @JvmStatic
    @ChecksSdkIntAtLeast(api = Build.VERSION_CODES.CINNAMON_BUN)
    fun isPrivacyDashboardAgentActivityEnabled(context: Context): Boolean {
        val packageManager = context.packageManager
        return SdkLevel.isAtLeastB() &&
            android.app.appfunctions.flags.Flags.enableAppInteractionApi() &&
            privacyDashboardAgentActivityEnabled() &&
            (!packageManager.hasSystemFeature(PackageManager.FEATURE_AUTOMOTIVE) ||
                automotivePrivacyDashboardAgentActivityEnabled()) &&
            !packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK) &&
            !packageManager.hasSystemFeature(PackageManager.FEATURE_WATCH)
    }
}
