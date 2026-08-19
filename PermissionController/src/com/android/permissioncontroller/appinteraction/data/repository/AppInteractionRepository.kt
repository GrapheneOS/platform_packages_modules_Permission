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

package com.android.permissioncontroller.appinteraction.data.repository

import android.app.AppInteractionAccessInfo
import android.app.AppInteractionContract
import android.app.AppInteractionManager
import android.app.Application
import android.app.OnAppInteractionAccessChangedListener
import android.content.ContentResolver
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.os.UserHandle
import android.permission.flags.Flags
import androidx.annotation.RequiresApi
import com.android.permissioncontroller.appinteraction.domain.model.AccessHistory
import java.util.concurrent.Executor
import kotlin.concurrent.Volatile
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The data repository layer for app interaction data. See also [AppInteractionContract]. */
@RequiresApi(Build.VERSION_CODES_FULL.CINNAMON_BUN)
interface AppInteractionRepository {
    /**
     * Returns the access history Uri from the App Interaction table for the user in the context.
     * See [AppInteractionContract#getInteractionHistoryUriAsUser] for more details.
     */
    fun getInteractionHistoryUriAsUser(userHandle: UserHandle): Uri

    /** Returns a list of package names of device assistance apps. */
    fun getDeviceAssistancePackageNames(context: Context): List<String>

    suspend fun getAccessHistory(context: Context, userHandle: UserHandle): List<AccessHistory>

    /**
     * Returns a list of all valid interactors. See
     * [AppInteractionManager#getInteractorPackageNames] for more details.
     */
    @RequiresApi(Build.VERSION_CODES_FULL.CINNAMON_BUN_2)
    suspend fun getInteractorPackageNames(): List<String>

    /**
     * Returns target access flags for an interactor. See
     * [AppInteractionManager#getInteractorAccessFlags] for more details.
     */
    @RequiresApi(Build.VERSION_CODES_FULL.CINNAMON_BUN_2)
    suspend fun getInteractorAccessFlags(packageName: String): Map<String, Int>?

    /** Returns a map of all interactors and their access flags for a given target package. */
    @RequiresApi(Build.VERSION_CODES_FULL.CINNAMON_BUN_2)
    fun getTargetAccessFlags(packageName: String): Map<String, Int>?

    /**
     * Get the app interaction access information for an interactor-target app pair, about how and
     * what access the interactor has for the target app.
     */
    @RequiresApi(Build.VERSION_CODES_FULL.CINNAMON_BUN_2)
    suspend fun getAccessInfo(
        interactorPackageName: String,
        targetPackageName: String,
    ): AppInteractionAccessInfo?

    /**
     * Returns the access flags for the given interactor and target package name. See
     * [AppInteractionManager#getAccessFlags] for more details.
     */
    @RequiresApi(Build.VERSION_CODES_FULL.CINNAMON_BUN_2)
    suspend fun getAccessFlags(interactorPackageName: String, targetPackageName: String): Int

    /**
     * Updates the access flags for the given interactor and target package name. See
     * [AppInteractionManager#updateAccessFlags] for more details.
     */
    @RequiresApi(Build.VERSION_CODES_FULL.CINNAMON_BUN_2)
    suspend fun updateAccessFlags(
        interactorPackageName: String,
        targetPackageName: String,
        flagMask: Int,
        flags: Int,
    )

    /**
     * Registers the provided [OnAppInteractionAccessChangedListener]. See
     * [AppInteractionManager#addAccessChangedListener] for more details.
     *
     * @param executor The executor to run the listener callbacks on
     * @param listener The listener to add
     */
    @RequiresApi(Build.VERSION_CODES_FULL.CINNAMON_BUN_2)
    fun addAccessChangedListener(
        executor: Executor,
        listener: OnAppInteractionAccessChangedListener,
    )

    /**
     * Unregisters the provided [OnAppInteractionAccessChangedListener]. See
     * [AppInteractionManager#removeAccessChangedListener] for more details.
     *
     * @param listener The listener to remove
     */
    @RequiresApi(Build.VERSION_CODES_FULL.CINNAMON_BUN_2)
    fun removeAccessChangedListener(listener: OnAppInteractionAccessChangedListener)

    companion object {
        @Volatile private var instance: AppInteractionRepository? = null

        /** Returns the singleton instance of [AppInteractionRepository]. */
        fun getInstance(application: Application): AppInteractionRepository =
            instance
                ?: synchronized(this) {
                    AppInteractionRepositoryImpl(application).also { instance = it }
                }

        const val DEVICE_SETTINGS_TARGET_PACKAGE_NAME = "android"
    }
}

/** Implementation of [AppInteractionRepository]. */
@RequiresApi(Build.VERSION_CODES_FULL.CINNAMON_BUN)
class AppInteractionRepositoryImpl(
    application: Application,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
) : AppInteractionRepository {
    override fun getInteractionHistoryUriAsUser(userHandle: UserHandle): Uri =
        AppInteractionContract.getInteractionHistoryUriAsUser(userHandle)

    override fun getDeviceAssistancePackageNames(context: Context): List<String> =
        AppInteractionContract.getDeviceAssistancePackageNames(context)

    override suspend fun getAccessHistory(
        context: Context,
        userHandle: UserHandle,
    ): List<AccessHistory> {
        val uri = getInteractionHistoryUriAsUser(userHandle)
        return queryAccessHistory(context.contentResolver, uri)
    }

    private val appInteractionManager: AppInteractionManager? =
        if (Flags.appInteractionAccessControlEnabled()) {
            application.getSystemService(AppInteractionManager::class.java)
        } else {
            null
        }

    @RequiresApi(Build.VERSION_CODES_FULL.CINNAMON_BUN_2)
    override suspend fun getInteractorPackageNames(): List<String> =
        withContext(dispatcher) { appInteractionManager?.interactorPackageNames ?: emptyList() }

    @RequiresApi(Build.VERSION_CODES_FULL.CINNAMON_BUN_2)
    override suspend fun getInteractorAccessFlags(packageName: String): Map<String, Int>? =
        withContext(dispatcher) { appInteractionManager?.getInteractorAccessFlags(packageName) }

    @RequiresApi(Build.VERSION_CODES_FULL.CINNAMON_BUN_2)
    override fun getTargetAccessFlags(packageName: String): Map<String, Int>? =
        appInteractionManager?.getTargetAccessFlags(packageName)

    @RequiresApi(Build.VERSION_CODES_FULL.CINNAMON_BUN_2)
    override suspend fun getAccessInfo(
        interactorPackageName: String,
        targetPackageName: String,
    ): AppInteractionAccessInfo? =
        withContext(dispatcher) {
            appInteractionManager?.getAccessInfo(interactorPackageName, targetPackageName)
        }

    @RequiresApi(Build.VERSION_CODES_FULL.CINNAMON_BUN_2)
    override suspend fun getAccessFlags(
        interactorPackageName: String,
        targetPackageName: String,
    ): Int =
        withContext(dispatcher) {
            // API returns 0 if the combination is not valid
            appInteractionManager?.getAccessFlags(interactorPackageName, targetPackageName) ?: 0
        }

    @RequiresApi(Build.VERSION_CODES_FULL.CINNAMON_BUN_2)
    override suspend fun updateAccessFlags(
        interactorPackageName: String,
        targetPackageName: String,
        flagMask: Int,
        flags: Int,
    ) {
        withContext(dispatcher) {
            appInteractionManager?.updateAccessFlags(
                interactorPackageName,
                targetPackageName,
                flagMask,
                flags,
            )
        }
    }

    @RequiresApi(Build.VERSION_CODES_FULL.CINNAMON_BUN_2)
    override fun addAccessChangedListener(
        executor: Executor,
        listener: OnAppInteractionAccessChangedListener,
    ) {
        appInteractionManager?.addAccessChangedListener(executor, listener)
    }

    @RequiresApi(Build.VERSION_CODES_FULL.CINNAMON_BUN_2)
    override fun removeAccessChangedListener(listener: OnAppInteractionAccessChangedListener) {
        appInteractionManager?.removeAccessChangedListener(listener)
    }

    private fun queryAccessHistory(
        contentResolver: ContentResolver,
        uri: Uri,
    ): List<AccessHistory> {
        return contentResolver.query(uri, null, null, null)?.use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    add(createAccessHistory(cursor))
                }
            }
        } ?: emptyList()
    }

    companion object {
        fun createAccessHistory(cursor: Cursor): AccessHistory {
            val targetPackageName =
                cursor.requireStringOrThrow(AppInteractionContract.COLUMN_TARGET_PACKAGE_NAME)

            return AccessHistory(
                interactorPackageName =
                    cursor.requireStringOrThrow(AppInteractionContract.COLUMN_AGENT_PACKAGE_NAME),
                targetPackageName = targetPackageName,
                interactionType =
                    cursor.getIntOrThrow(AppInteractionContract.COLUMN_INTERACTION_TYPE),
                customInteractionType =
                    cursor.getStringOrThrow(AppInteractionContract.COLUMN_CUSTOM_INTERACTION_TYPE),
                interactionUri =
                    cursor.getStringOrThrow(AppInteractionContract.COLUMN_INTERACTION_URI),
                accessTime = cursor.requireLongOrThrow(AppInteractionContract.COLUMN_ACCESS_TIME),
            )
        }
    }
}
