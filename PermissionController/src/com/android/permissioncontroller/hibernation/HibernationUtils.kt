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

package com.android.permissioncontroller.hibernation

import android.annotation.SuppressLint
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.UserHandle
import android.util.Log
import com.android.modules.utils.build.SdkLevel
import com.android.permissioncontroller.DumpableLog
import com.android.permissioncontroller.permission.data.repository.UsageStatsRepository
import com.android.permissioncontroller.permission.domain.model.AppUsageStats
import com.android.permissioncontroller.permission.utils.Utils
import com.android.permissioncontroller.pm.data.repository.v31.PackageRepository
import com.android.permissioncontroller.user.data.repository.v31.UserRepository

private const val LOG_TAG = "HibernationUtils"

private val HIBERNATION_EXEMPT_SYSTEM_PACKAGES =
    setOf(
        "app.attestation.auditor",
        "app.grapheneos.apps",
        "app.seamlessupdate.client",
    )

internal fun isHibernationExemptSystemPackage(packageName: String, applicationFlags: Int): Boolean =
    applicationFlags and ApplicationInfo.FLAG_SYSTEM != 0 &&
        packageName in HIBERNATION_EXEMPT_SYSTEM_PACKAGES

/** Shared utility functions for hibernation and unused apps calculations. */
internal suspend fun isUserExempted(
    user: UserHandle,
    userRepository: UserRepository,
    isTelevision: Boolean,
): Boolean {
    if (!userRepository.isUserUnlocked(user)) {
        if (Log.isLoggable(LOG_TAG, Log.DEBUG)) {
            DumpableLog.d(LOG_TAG, "Skipping user $user - user is locked")
        }
        return true
    }
    if (!userRepository.isUserEnabled(user)) {
        if (Log.isLoggable(LOG_TAG, Log.DEBUG)) {
            DumpableLog.d(LOG_TAG, "Skipping user $user - user profile is disabled")
        }
        return true
    }
    if (userRepository.isManagedProfile(user) && !isTelevision) {
        if (Log.isLoggable(LOG_TAG, Log.DEBUG)) {
            DumpableLog.d(LOG_TAG, "Skipping user $user - user is a managed profile")
        }
        return true
    }
    if (Utils.isHsuAppManagementEnabled() && Utils.isHeadlessSystemUser(user)) {
        if (Log.isLoggable(LOG_TAG, Log.DEBUG)) {
            DumpableLog.d(LOG_TAG, "Skipping user $user - user is a headless system user")
        }
        return true
    }
    return false
}

internal suspend fun fetchUsageStats(
    users: List<UserHandle>,
    thresholdMs: Long,
    usageStatsRepository: UsageStatsRepository,
): Map<UserHandle, Map<String, AppUsageStats>> {
    return users
        .mapNotNull { user ->
            val stats = usageStatsRepository.getUsageStats(user, thresholdMs)
            if (stats == null) {
                DumpableLog.w(LOG_TAG, "No usage stats found for $user")
                return@mapNotNull null
            }
            user to stats.aggregateByMostRecentUsage()
        }
        .toMap()
}

/**
 * Gets the last time we consider the package used based off its usage stats. On pre-S devices this
 * looks at last time visible which tracks explicit usage. In S, we add component usage which tracks
 * various forms of implicit usage (e.g. service bindings).
 */
fun AppUsageStats.lastTimePackageUsed(isAtLeastS: Boolean = SdkLevel.isAtLeastS()): Long {
    var lastTimePkgUsed = this.lastTimeVisible
    if (isAtLeastS) {
        lastTimePkgUsed = maxOf(lastTimePkgUsed, this.lastTimeAnyComponentUsed)
    }
    return lastTimePkgUsed
}

fun List<AppUsageStats>.aggregateByMostRecentUsage(
    isAtLeastS: Boolean = SdkLevel.isAtLeastS()
): Map<String, AppUsageStats> {
    return this.groupingBy { it.packageName }
        .reduce { _, accumulator, element ->
            if (
                element.lastTimePackageUsed(isAtLeastS) >
                    accumulator.lastTimePackageUsed(isAtLeastS)
            ) {
                element
            } else {
                accumulator
            }
        }
}

/** Returns a list of user profiles that are exempt from hibernation and auto-revoke. */
@SuppressLint("NewApi")
suspend fun getExemptUsers(
    userRepository: UserRepository,
    packageRepository: PackageRepository,
): List<UserHandle> {
    val isTelevision = packageRepository.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
    return userRepository
        .getUserProfilesIncludingCurrentUser()
        .map { UserHandle.of(it) }
        .filter { isUserExempted(it, userRepository, isTelevision) }
}

/**
 * Calculates the last time a package was used, falling back to its first install time if usage
 * stats are unavailable.
 */
fun getLastTimePackageUsed(stats: AppUsageStats?, firstInstallTime: Long): Long {
    return maxOf(stats?.lastTimePackageUsed() ?: 0L, firstInstallTime)
}
