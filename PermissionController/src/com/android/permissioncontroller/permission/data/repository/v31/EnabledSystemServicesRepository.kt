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

package com.android.permissioncontroller.permission.data.repository.v31

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.annotation.SuppressLint
import android.app.Application
import android.app.WallpaperManager
import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ComponentInfo
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.UserHandle
import android.printservice.PrintService
import android.provider.Settings
import android.service.autofill.AutofillService
import android.service.dreams.DreamService
import android.service.notification.NotificationListenerService
import android.service.voice.VoiceInteractionService
import android.service.wallpaper.WallpaperService
import android.view.accessibility.AccessibilityManager
import android.view.autofill.AutofillManager
import android.view.inputmethod.InputMethod
import android.view.inputmethod.InputMethodManager
import com.android.permissioncontroller.permission.utils.Utils
import com.android.permissioncontroller.permission.utils.componentInfo
import kotlin.concurrent.Volatile
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Repository interface to query user-enabled pluggable system services and components configured
 * via Settings or respective system managers.
 */
interface EnabledSystemServicesRepository {
    /**
     * Returns a combined set of package names for all active/enabled system services configured for
     * the given user.
     *
     * This includes packages for:
     * 1. Enabled Accessibility Services
     * 2. Enabled Input Methods (IMEs)
     * 3. Enabled Notification Listeners
     * 4. Currently selected Wallpaper Service
     * 5. Currently selected Voice Interaction Service
     * 6. Currently selected Autofill Service
     * 7. Enabled Dream Services (Screensavers)
     * 8. Active Print Services (excluding disabled print services)
     */
    suspend fun getActiveServicesPackages(user: UserHandle): Set<String>

    /**
     * Filters active device admin packages to only those containing valid enabled receiver or
     * service components requiring the BIND_DEVICE_ADMIN permission.
     */
    suspend fun getEnabledDeviceAdmins(user: UserHandle, activeAdminPkgs: Set<String>): Set<String>

    companion object {
        @Volatile private var instance: EnabledSystemServicesRepository? = null

        fun getInstance(app: Application): EnabledSystemServicesRepository =
            instance
                ?: synchronized(this) {
                    EnabledSystemServicesRepositoryImpl(app).also { instance = it }
                }
    }
}

@SuppressLint("MissingPermission", "NewApi")
class EnabledSystemServicesRepositoryImpl(
    private val app: Application,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
) : EnabledSystemServicesRepository {

    private suspend fun getEnabledAccessibilityServices(user: UserHandle): Set<String> =
        withContext(dispatcher) {
            val userContext = Utils.getUserContext(app, user)
            userContext
                .getSystemService(AccessibilityManager::class.java)!!
                .getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
                .map { it.resolveInfo.componentInfo.packageName }
                .toSet()
        }

    private suspend fun getEnabledInputMethods(user: UserHandle): Set<String> =
        withContext(dispatcher) {
            val userContext = Utils.getUserContext(app, user)
            userContext
                .getSystemService(InputMethodManager::class.java)!!
                .enabledInputMethodList
                .map { it.packageName }
                .toSet()
        }

    private suspend fun getEnabledNotificationListeners(user: UserHandle): Set<String> =
        withContext(dispatcher) {
            val userContext = Utils.getUserContext(app, user)
            getPackagesFromSecureSettings(userContext, ENABLED_NOTIFICATION_LISTENERS, ":")
        }

    private suspend fun getSelectedWallpaperService(user: UserHandle): String? =
        withContext(dispatcher) {
            val userContext = Utils.getUserContext(app, user)
            userContext.getSystemService(WallpaperManager::class.java)?.wallpaperInfo?.packageName
        }

    private suspend fun getSelectedVoiceInteractionService(user: UserHandle): String? =
        withContext(dispatcher) {
            val userContext = Utils.getUserContext(app, user)
            Settings.Secure.getString(userContext.contentResolver, VOICE_INTERACTION_SERVICE)
                ?.let(ComponentName::unflattenFromString)
                ?.packageName
        }

    private suspend fun getSelectedAutofillService(user: UserHandle): String? =
        withContext(dispatcher) {
            val userContext = Utils.getUserContext(app, user)
            userContext
                .getSystemService(AutofillManager::class.java)!!
                .autofillServiceComponentName
                ?.packageName
        }

    private suspend fun getEnabledDreamServices(user: UserHandle): Set<String> =
        withContext(dispatcher) {
            val userContext = Utils.getUserContext(app, user)
            getPackagesFromSecureSettings(userContext, SCREENSAVER_COMPONENTS, ",")
        }

    private suspend fun getDisabledPrintServices(user: UserHandle): Set<String> =
        withContext(dispatcher) {
            val userContext = Utils.getUserContext(app, user)
            getPackagesFromSecureSettings(userContext, DISABLED_PRINT_SERVICES, ":")
        }

    override suspend fun getActiveServicesPackages(user: UserHandle): Set<String> =
        withContext(dispatcher) {
            val userContext = Utils.getUserContext(app, user)
            val activePkgs = mutableSetOf<String>()

            // 1. Accessibility Services
            val enabledAccessibilityPkgs = getEnabledAccessibilityServices(user)
            activePkgs.addAll(
                queryAndFilterServices(
                    userContext,
                    AccessibilityService.SERVICE_INTERFACE,
                    Manifest.permission.BIND_ACCESSIBILITY_SERVICE,
                    enabledAccessibilityPkgs,
                )
            )

            // 2. Input Methods
            val enabledImePkgs = getEnabledInputMethods(user)
            activePkgs.addAll(
                queryAndFilterServices(
                    userContext,
                    InputMethod.SERVICE_INTERFACE,
                    Manifest.permission.BIND_INPUT_METHOD,
                    enabledImePkgs,
                )
            )

            // 3. Notification Listeners
            val enabledNotificationPkgs = getEnabledNotificationListeners(user)
            activePkgs.addAll(
                queryAndFilterServices(
                    userContext,
                    NotificationListenerService.SERVICE_INTERFACE,
                    Manifest.permission.BIND_NOTIFICATION_LISTENER_SERVICE,
                    enabledNotificationPkgs,
                )
            )

            // 4. Wallpaper
            val enabledWallpaperPkg = getSelectedWallpaperService(user)
            if (enabledWallpaperPkg != null) {
                activePkgs.addAll(
                    queryAndFilterServices(
                        userContext,
                        WallpaperService.SERVICE_INTERFACE,
                        Manifest.permission.BIND_WALLPAPER,
                        setOf(enabledWallpaperPkg),
                    )
                )
            }

            // 5. Voice Interaction
            val enabledVoicePkg = getSelectedVoiceInteractionService(user)
            if (enabledVoicePkg != null) {
                activePkgs.addAll(
                    queryAndFilterServices(
                        userContext,
                        VoiceInteractionService.SERVICE_INTERFACE,
                        Manifest.permission.BIND_VOICE_INTERACTION,
                        setOf(enabledVoicePkg),
                    )
                )
            }

            // 6. Autofill
            val enabledAutofillPkg = getSelectedAutofillService(user)
            if (enabledAutofillPkg != null) {
                activePkgs.addAll(
                    queryAndFilterServices(
                        userContext,
                        AutofillService.SERVICE_INTERFACE,
                        Manifest.permission.BIND_AUTOFILL_SERVICE,
                        setOf(enabledAutofillPkg),
                    )
                )
            }

            // 7. Dream Services
            val enabledDreamPkgs = getEnabledDreamServices(user)
            activePkgs.addAll(
                queryAndFilterServices(
                    userContext,
                    DreamService.SERVICE_INTERFACE,
                    Manifest.permission.BIND_DREAM_SERVICE,
                    enabledDreamPkgs,
                )
            )

            // 8. Print Services
            val disabledPrintPkgs = getDisabledPrintServices(user)
            userContext.packageManager
                .queryIntentServices(
                    Intent(PrintService.SERVICE_INTERFACE),
                    PackageManager.GET_SERVICES or PackageManager.GET_META_DATA,
                )
                .forEach { resolveInfo ->
                    if (
                        resolveInfo.serviceInfo?.permission ==
                            Manifest.permission.BIND_PRINT_SERVICE &&
                            resolveInfo.serviceInfo.packageName !in disabledPrintPkgs
                    ) {
                        activePkgs.add(resolveInfo.serviceInfo.packageName)
                    }
                }

            activePkgs
        }

    override suspend fun getEnabledDeviceAdmins(
        user: UserHandle,
        activeAdminPkgs: Set<String>,
    ): Set<String> =
        withContext(dispatcher) {
            if (activeAdminPkgs.isEmpty()) return@withContext emptySet()
            val userContext = Utils.getUserContext(app, user)

            // 1. Validate Broadcast Receivers (ACTION_DEVICE_ADMIN_ENABLED)
            val receiverPkgs =
                queryAndFilterReceivers(
                    userContext,
                    DeviceAdminReceiver.ACTION_DEVICE_ADMIN_ENABLED,
                    Manifest.permission.BIND_DEVICE_ADMIN,
                    activeAdminPkgs,
                )

            // 2. Validate Device Admin Services (ACTION_DEVICE_ADMIN_SERVICE)
            val servicePkgs =
                queryAndFilterServices(
                    userContext,
                    DevicePolicyManager.ACTION_DEVICE_ADMIN_SERVICE,
                    Manifest.permission.BIND_DEVICE_ADMIN,
                    activeAdminPkgs,
                )

            receiverPkgs + servicePkgs
        }

    private fun queryAndFilterServices(
        context: Context,
        action: String,
        permission: String,
        enabledPkgs: Set<String>,
    ): Set<String> {
        if (enabledPkgs.isEmpty()) return emptySet()
        val services =
            context.packageManager
                .queryIntentServices(
                    Intent(action),
                    PackageManager.GET_SERVICES or PackageManager.GET_META_DATA,
                )
                .mapNotNull { it.serviceInfo }
        return filterComponents(services, permission, enabledPkgs)
    }

    private fun queryAndFilterReceivers(
        context: Context,
        action: String,
        permission: String,
        enabledPkgs: Set<String>,
    ): Set<String> {
        if (enabledPkgs.isEmpty()) return emptySet()
        val receivers =
            context.packageManager
                .queryBroadcastReceivers(
                    Intent(action),
                    PackageManager.GET_RECEIVERS or PackageManager.GET_META_DATA,
                )
                .mapNotNull { it.activityInfo }
        return filterComponents(receivers, permission, enabledPkgs)
    }

    private fun filterComponents(
        components: List<ComponentInfo>,
        permission: String,
        enabledPkgs: Set<String>,
    ): Set<String> {
        return components
            .mapNotNull { componentInfo ->
                val componentPermission =
                    when (componentInfo) {
                        is ActivityInfo -> componentInfo.permission
                        is ServiceInfo -> componentInfo.permission
                        else -> null
                    }
                if (componentPermission == permission && componentInfo.packageName in enabledPkgs) {
                    componentInfo.packageName
                } else {
                    null
                }
            }
            .toSet()
    }

    private fun getPackagesFromSecureSettings(
        userContext: Context,
        settingName: String,
        delimiter: String,
    ): Set<String> {
        val settingValue =
            Settings.Secure.getString(userContext.contentResolver, settingName) ?: return emptySet()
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

    companion object {
        private const val SCREENSAVER_COMPONENTS = "screensaver_components"
        private const val VOICE_INTERACTION_SERVICE = "voice_interaction_service"
        private const val ENABLED_NOTIFICATION_LISTENERS = "enabled_notification_listeners"
        private const val DISABLED_PRINT_SERVICES = "disabled_print_services"
    }
}
