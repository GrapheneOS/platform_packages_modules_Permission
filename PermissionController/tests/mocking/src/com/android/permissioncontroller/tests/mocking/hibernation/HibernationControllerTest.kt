/*
 * Copyright (C) 2021 The Android Open Source Project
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

import android.content.Context
import android.os.Build
import android.os.UserHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import com.android.permissioncontroller.hibernation.v31.HibernationController
import com.android.permissioncontroller.permission.domain.model.AppUsageStats
import com.android.permissioncontroller.permission.model.livedatatypes.LightPackageInfo
import com.android.permissioncontroller.permission.utils.ContextCompat
import com.android.permissioncontroller.tests.mocking.permission.data.repository.FakeUsageStatsRepository
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mock
import org.mockito.MockitoAnnotations

/** Unit tests for [HibernationController]. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.S, codeName = "S")
class HibernationControllerTest {
    companion object {
        const val USER_ID = 0
        const val PACKAGE_NAME_1 = "package_1"
        const val PACKAGE_NAME_2 = "package_2"

        const val TEST_UNUSED_THRESHOLD = 10000000L
        const val TEST_MOCK_DELAY = 1000000L
    }

    @Mock lateinit var context: Context

    private lateinit var hibernationRepository: FakeHibernationRepository
    private lateinit var usageStatsRepository: FakeUsageStatsRepository
    private lateinit var hibernationController: HibernationController
    private val user = UserHandle.of(USER_ID)

    @Before
    fun setUp() {
        MockitoAnnotations.initMocks(this)

        hibernationRepository = FakeHibernationRepository()
        usageStatsRepository = FakeUsageStatsRepository()

        hibernationController =
            HibernationController(
                context = context,
                unusedThreshold = TEST_UNUSED_THRESHOLD,
                targetsPreS = true, /* targetsPreS */
                hibernationRepository = hibernationRepository,
                usageStatsRepository = usageStatsRepository,
            )
    }

    @Test
    fun testHibernateApps_hibernatesAppsForUser() = runTest {
        // GIVEN a list of unused apps
        val userPackages = listOf(makePackageInfo(PACKAGE_NAME_1), makePackageInfo(PACKAGE_NAME_2))
        val map = mapOf(user to userPackages)

        // WHEN the controller hibernates the apps
        val hibernatedApps = hibernationController.hibernateApps(map)

        // THEN the apps are hibernated for the user in the repository
        assertThat(hibernatedApps).containsExactly(PACKAGE_NAME_1 to user, PACKAGE_NAME_2 to user)
        assertThat(hibernationRepository.isHibernatingForUser(PACKAGE_NAME_1, user)).isTrue()
        assertThat(hibernationRepository.isHibernatingForUser(PACKAGE_NAME_2, user)).isTrue()
    }

    @Test
    fun testHibernateApps_globallyUnusedAppIsGloballyHibernated() = runTest {
        // GIVEN an app that is globally unused (i.e. unused at a package level)
        val userPackages = listOf(makePackageInfo(PACKAGE_NAME_1), makePackageInfo(PACKAGE_NAME_2))
        val map = mapOf(user to userPackages)

        // Set usage stats to be older than threshold
        val lastUsedTime = System.currentTimeMillis() - (TEST_UNUSED_THRESHOLD + TEST_MOCK_DELAY)
        usageStatsRepository.setUsageStats(
            user,
            listOf(
                AppUsageStats(
                    PACKAGE_NAME_1,
                    lastTimeVisible = 0,
                    lastTimeAnyComponentUsed = lastUsedTime,
                )
            ),
        )

        // WHEN the controller hibernates the apps
        hibernationController.hibernateApps(map)

        // THEN the app was hibernated globally
        assertThat(hibernationRepository.isHibernatingGlobally(PACKAGE_NAME_1)).isTrue()
    }

    @Test
    fun testHibernateApps_globallyUsedAppIsNotGloballyHibernated() = runTest {
        // GIVEN an app that has been used globally (i.e. used at a package level)
        val userPackages = listOf(makePackageInfo(PACKAGE_NAME_1), makePackageInfo(PACKAGE_NAME_2))
        val map = mapOf(user to userPackages)

        // Set usage stats to be newer than threshold
        val lastUsedTime = System.currentTimeMillis() - (TEST_UNUSED_THRESHOLD - TEST_MOCK_DELAY)
        usageStatsRepository.setUsageStats(
            user,
            listOf(
                AppUsageStats(
                    PACKAGE_NAME_1,
                    lastTimeVisible = 0,
                    lastTimeAnyComponentUsed = lastUsedTime,
                )
            ),
        )

        // WHEN the controller hibernates the apps
        hibernationController.hibernateApps(map)

        // THEN the app was NOT hibernated globally
        assertThat(hibernationRepository.isHibernatingGlobally(PACKAGE_NAME_1)).isFalse()
    }

    private fun makePackageInfo(packageName: String): LightPackageInfo {
        return LightPackageInfo(
            packageName,
            emptyList(),
            emptyList(),
            emptyList(),
            0 /* uid */,
            Build.VERSION_CODES.CUR_DEVELOPMENT,
            false /* isInstantApp */,
            true /* enabled */,
            0 /* appFlags */,
            0 /* firstInstallTime */,
            0 /* lastUpdateTime */,
            false /* areAttributionsUserVisible */,
            emptyMap() /* attributionTagsToLabels */,
            ContextCompat.DEVICE_ID_DEFAULT,
        )
    }
}
