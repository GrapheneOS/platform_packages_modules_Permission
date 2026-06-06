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

package com.android.permissioncontroller.permission.utils

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.WallpaperManager
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import android.view.autofill.AutofillManager
import android.view.inputmethod.InputMethodManager

/**
 * Utility class to fetch the current set of enabled or selected system service packages. This
 * ensures that both the legacy LiveData-based UI and the modern synchronous UseCases use identical
 * logic for identifying active system components.
 */
object EnabledServicesUtils {
    // These constants are hidden APIs Settings.Secure framework.
    private const val SCREENSAVER_COMPONENTS = "screensaver_components"
    private const val VOICE_INTERACTION_SERVICE = "voice_interaction_service"
    private const val ENABLED_NOTIFICATION_LISTENERS = "enabled_notification_listeners"
    private const val DISABLED_PRINT_SERVICES = "disabled_print_services"

    /** @return Set of package names for enabled accessibility services. */
    fun getEnabledAccessibilityServices(context: Context): Set<String> {
        return context
            .getSystemService(AccessibilityManager::class.java)!!
            .getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
            .map { it.resolveInfo.componentInfo.packageName }
            .toSet()
    }

    /** @return Set of package names for enabled input methods (IMEs). */
    fun getEnabledInputMethods(context: Context): Set<String> {
        return context
            .getSystemService(InputMethodManager::class.java)!!
            .enabledInputMethodList
            .map { it.packageName }
            .toSet()
    }

    /** @return Set of package names for enabled notification listeners. */
    fun getEnabledNotificationListeners(context: Context): Set<String> {
        return getPackagesFromSecureSettings(context, ENABLED_NOTIFICATION_LISTENERS, ":")
    }

    /** @return The package name of the currently selected wallpaper service, or null if none. */
    fun getSelectedWallpaperService(context: Context): String? {
        return try {
            context.getSystemService(WallpaperManager::class.java)!!.wallpaperInfo?.packageName
        } catch (_: NullPointerException) {
            null
        }
    }

    /**
     * @return The package name of the currently selected voice interaction service, or null if
     *   none.
     */
    fun getSelectedVoiceInteractionService(context: Context): String? {
        return Settings.Secure.getString(context.contentResolver, VOICE_INTERACTION_SERVICE)
            ?.let(ComponentName::unflattenFromString)
            ?.packageName
    }

    /** @return The package name of the currently selected autofill service, or null if none. */
    fun getSelectedAutofillService(context: Context): String? {
        return context
            .getSystemService(AutofillManager::class.java)!!
            .autofillServiceComponentName
            ?.packageName
    }

    /** @return Set of package names for enabled dream services (screensavers). */
    fun getEnabledDreamServices(context: Context): Set<String> {
        return getPackagesFromSecureSettings(context, SCREENSAVER_COMPONENTS, ",")
    }

    /** @return Set of package names for active device admins. */
    fun getEnabledDeviceAdmins(context: Context): Set<String> {
        return context
            .getSystemService(DevicePolicyManager::class.java)!!
            .activeAdmins
            ?.map { it.packageName }
            ?.toSet() ?: emptySet()
    }

    /** @return Set of package names for disabled print services. */
    fun getDisabledPrintServices(context: Context): Set<String> {
        return getPackagesFromSecureSettings(context, DISABLED_PRINT_SERVICES, ":")
    }

    /** Helper to parse a list of package or component names from [Settings.Secure]. */
    private fun getPackagesFromSecureSettings(
        context: Context,
        settingName: String,
        delimiter: String,
    ): Set<String> {
        val settingValue =
            Settings.Secure.getString(context.contentResolver, settingName) ?: return emptySet()
        return settingValue
            .split(delimiter)
            .map { pkgOrComponent ->
                if ('/' in pkgOrComponent) {
                    ComponentName.unflattenFromString(pkgOrComponent)?.packageName ?: pkgOrComponent
                } else {
                    pkgOrComponent
                }
            }
            .toSet()
    }
}
