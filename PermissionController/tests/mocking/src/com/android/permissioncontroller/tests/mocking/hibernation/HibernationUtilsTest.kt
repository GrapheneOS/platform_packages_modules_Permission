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

package com.android.permissioncontroller.tests.mocking.hibernation

import android.content.pm.PackageManager
import android.os.UserHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.android.permissioncontroller.hibernation.aggregateByMostRecentUsage
import com.android.permissioncontroller.hibernation.getExemptUsers
import com.android.permissioncontroller.hibernation.lastTimePackageUsed
import com.android.permissioncontroller.permission.domain.model.AppUsageStats
import com.android.permissioncontroller.tests.mocking.pm.data.repository.FakePackageRepository
import com.android.permissioncontroller.tests.mocking.user.data.repository.FakeUserRepository
import com.google.common.truth.Truth.assertWithMessage
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HibernationUtilsTest {

    private val primaryUser = UserHandle.of(0)
    private val workUser = UserHandle.of(10)

    @Test
    fun lastTimePackageUsed_preS_returnsLastTimeVisible() {
        val stats =
            AppUsageStats(
                packageName = "com.pkg",
                lastTimeVisible = 1000L,
                lastTimeAnyComponentUsed = 5000L, // Should be ignored on pre-S
            )

        val result = stats.lastTimePackageUsed(isAtLeastS = false)

        assertWithMessage(
                "On pre-S devices, lastTimePackageUsed should only return lastTimeVisible"
            )
            .that(result)
            .isEqualTo(1000L)
    }

    @Test
    fun lastTimePackageUsed_atLeastS_whenVisibleIsLarger_returnsVisible() {
        val stats =
            AppUsageStats(
                packageName = "com.pkg",
                lastTimeVisible = 5000L,
                lastTimeAnyComponentUsed = 1000L,
            )

        val result = stats.lastTimePackageUsed(isAtLeastS = true)

        assertWithMessage(
                "Should return lastTimeVisible when it is larger than lastTimeAnyComponentUsed"
            )
            .that(result)
            .isEqualTo(5000L)
    }

    @Test
    fun lastTimePackageUsed_atLeastS_whenComponentUsedIsLarger_returnsComponentUsed() {
        val stats =
            AppUsageStats(
                packageName = "com.pkg",
                lastTimeVisible = 1000L,
                lastTimeAnyComponentUsed = 5000L,
            )

        val result = stats.lastTimePackageUsed(isAtLeastS = true)

        assertWithMessage(
                "Should return lastTimeAnyComponentUsed when it is larger than lastTimeVisible"
            )
            .that(result)
            .isEqualTo(5000L)
    }

    @Test
    fun aggregateByMostRecentUsage_groupsAndSelectsMostRecent() {
        val pkg1 = "com.pkg.one"
        val pkg2 = "com.pkg.two"

        // pkg1 stats: one older, one newer (using S-mode for max coverage)
        val stats1Old = AppUsageStats(pkg1, lastTimeVisible = 1000L, lastTimeAnyComponentUsed = 0L)
        val stats1New = AppUsageStats(pkg1, lastTimeVisible = 3000L, lastTimeAnyComponentUsed = 0L)

        // pkg2 stats: only one entry
        val stats2 = AppUsageStats(pkg2, lastTimeVisible = 2000L, lastTimeAnyComponentUsed = 0L)

        val list = listOf(stats1Old, stats2, stats1New)

        val result = list.aggregateByMostRecentUsage(isAtLeastS = true)

        assertWithMessage("Should aggregate stats for all unique packages")
            .that(result.keys)
            .containsExactly(pkg1, pkg2)
        assertWithMessage("Should select the most recent usage stats entry for each package")
            .that(result[pkg1])
            .isEqualTo(stats1New)
        assertWithMessage("Should preserve packages with single usage stats entry")
            .that(result[pkg2])
            .isEqualTo(stats2)
    }

    @Test
    fun getExemptUsers_standardDevice_includesLockedDisabledAndManagedProfiles() = runTest {
        val lockedUser = UserHandle.of(11)
        val disabledUser = UserHandle.of(12)
        val fakeUserRepository =
            FakeUserRepository(
                currentUserProfiles =
                    listOf(
                        primaryUser.identifier,
                        workUser.identifier,
                        lockedUser.identifier,
                        disabledUser.identifier,
                    ),
                unlockedUsers = setOf(primaryUser, workUser, disabledUser), // lockedUser is locked
                enabledUsers = setOf(primaryUser, workUser, lockedUser), // disabledUser is disabled
                managedProfiles = setOf(workUser), // workUser is managed profile
            )
        val packageRepository =
            FakePackageRepository(systemFeatures = emptySet()) // No FEATURE_LEANBACK

        val result = getExemptUsers(fakeUserRepository, packageRepository)

        assertWithMessage(
                "On standard devices, locked, disabled, and managed profiles must be exempt"
            )
            .that(result)
            .containsExactly(workUser, lockedUser, disabledUser)
    }

    @Test
    fun getExemptUsers_tvDevice_doesNotIncludeManagedProfiles() = runTest {
        val lockedUser = UserHandle.of(11)
        val disabledUser = UserHandle.of(12)
        val fakeUserRepository =
            FakeUserRepository(
                currentUserProfiles =
                    listOf(
                        primaryUser.identifier,
                        workUser.identifier,
                        lockedUser.identifier,
                        disabledUser.identifier,
                    ),
                unlockedUsers = setOf(primaryUser, workUser, disabledUser), // lockedUser is locked
                enabledUsers = setOf(primaryUser, workUser, lockedUser), // disabledUser is disabled
                managedProfiles = setOf(workUser), // workUser is managed profile
            )
        val packageRepository =
            FakePackageRepository(systemFeatures = setOf(PackageManager.FEATURE_LEANBACK))

        val result = getExemptUsers(fakeUserRepository, packageRepository)

        assertWithMessage("On TV devices, managed profiles should not be exempt")
            .that(result)
            .containsExactly(lockedUser, disabledUser)
    }
}
