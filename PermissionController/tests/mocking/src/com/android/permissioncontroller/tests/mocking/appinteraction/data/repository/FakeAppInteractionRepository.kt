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

package com.android.permissioncontroller.tests.mocking.appinteraction.data.repository

import android.app.AppInteractionAccessInfo
import android.app.AppInteractionManager.ACCESS_FLAG_USER_GRANTED
import android.app.AppInteractionManager.ACCESS_FLAG_USER_REVOKED
import android.app.OnAppInteractionAccessChangedListener
import android.content.Context
import android.net.Uri
import android.os.Parcel
import android.os.UserHandle
import com.android.permissioncontroller.appinteraction.data.repository.AppInteractionRepository
import com.android.permissioncontroller.appinteraction.domain.model.AccessHistory
import java.util.concurrent.Executor

class FakeAppInteractionRepository(
    private val accessHistory: List<AccessHistory> = emptyList(),
    private val deviceAssistancePackageNames: List<String> = emptyList(),
    private val interactors: List<String> = emptyList(),
    private val targets: List<String> = emptyList(),
    accessFlags: Map<Pair<String, String>, Int> = mutableMapOf(),
) : AppInteractionRepository {
    private val _accessFlags: MutableMap<Pair<String, String>, Int> = accessFlags.toMutableMap()
    private val listeners: MutableSet<OnAppInteractionAccessChangedListener> = mutableSetOf()

    override fun getInteractionHistoryUriAsUser(userHandle: UserHandle): Uri = Uri.EMPTY

    override fun getDeviceAssistancePackageNames(context: Context): List<String> =
        deviceAssistancePackageNames

    override suspend fun getAccessHistory(
        context: Context,
        userHandle: UserHandle,
    ): List<AccessHistory> = accessHistory

    override suspend fun getInteractorPackageNames(): List<String> = interactors

    override suspend fun getInteractorAccessFlags(packageName: String): Map<String, Int>? {
        if (!interactors.contains(packageName)) return null
        return _accessFlags.filterKeys { it.first == packageName }.mapKeys { it.key.second }
    }

    override fun getTargetAccessFlags(packageName: String): Map<String, Int>? {
        if (!targets.contains(packageName)) return null
        return _accessFlags.filterKeys { it.second == packageName }.mapKeys { it.key.first }
    }

    override suspend fun getAccessFlags(
        interactorPackageName: String,
        targetPackageName: String,
    ): Int = _accessFlags.getOrDefault(interactorPackageName to targetPackageName, 0)

    override suspend fun getAccessInfo(
        interactorPackageName: String,
        targetPackageName: String,
    ): AppInteractionAccessInfo? {
        val flags = _accessFlags.getOrDefault(interactorPackageName to targetPackageName, 0)
        val parcel =
            Parcel.obtain().apply {
                writeString(interactorPackageName)
                writeString(targetPackageName)
                writeBoolean(true)
                writeBoolean(true)
                writeInt(flags)
                setDataPosition(0)
            }

        return AppInteractionAccessInfo.CREATOR.createFromParcel(parcel).also { parcel.recycle() }
    }

    override suspend fun updateAccessFlags(
        interactorPackageName: String,
        targetPackageName: String,
        flagMask: Int,
        flags: Int,
    ) {
        _accessFlags[interactorPackageName to targetPackageName] = flagMask and flags
        notifyListeners()
    }

    override fun addAccessChangedListener(
        executor: Executor,
        listener: OnAppInteractionAccessChangedListener,
    ) {
        listeners.add(listener)
    }

    override fun removeAccessChangedListener(listener: OnAppInteractionAccessChangedListener) {
        listeners.remove(listener)
    }

    private fun notifyListeners() {
        listeners.forEach { listener -> listener.onAppInteractionAccessChanged(0) }
    }

    companion object {
        private const val FLAG_MASK = ACCESS_FLAG_USER_GRANTED or ACCESS_FLAG_USER_REVOKED
    }
}
