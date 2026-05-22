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

package com.android.permissioncontroller.tests.mocking.permission.utils

import android.content.Context
import android.os.UserHandle
import android.os.UserManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.android.dx.mockito.inline.extended.ExtendedMockito.doReturn
import com.android.dx.mockito.inline.extended.ExtendedMockito.mockitoSession
import com.android.permissioncontroller.permission.utils.Utils
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Answers
import org.mockito.Mock
import org.mockito.Mockito.`when` as whenever
import org.mockito.MockitoSession
import org.mockito.quality.Strictness

@RunWith(AndroidJUnit4::class)
class UtilsMockingTest {

    @Mock private lateinit var context: Context
    @Mock private lateinit var userManager: UserManager

    private lateinit var mockitoSession: MockitoSession

    @Before
    fun setup() {
        mockitoSession =
            mockitoSession()
                .initMocks(this)
                .mockStatic(Utils::class.java, Answers.CALLS_REAL_METHODS)
                .strictness(Strictness.LENIENT)
                .startMocking()

        whenever(context.getSystemService(UserManager::class.java)).thenReturn(userManager)
    }

    @After
    fun tearDown() {
        mockitoSession.finishMocking()
    }

    @Test
    fun isHsuAndNonAdminUser_featureDisabled_returnsFalse() {
        doReturn(false).`when` { Utils.isHsuAppManagementEnabled() }
        doReturn(true).`when` { Utils.isHeadlessSystemUser(UserHandle.of(0)) }
        whenever(userManager.isAdminUser).thenReturn(false)

        val result = Utils.isHsuAndNonAdminUser(context, UserHandle.of(0))

        assertThat(result).isFalse()
    }

    @Test
    fun isHsuAndNonAdminUser_notHeadlessSystemUser_returnsFalse() {
        doReturn(true).`when` { Utils.isHsuAppManagementEnabled() }
        doReturn(false).`when` { Utils.isHeadlessSystemUser(UserHandle.of(10)) }
        whenever(userManager.isAdminUser).thenReturn(false)

        val result = Utils.isHsuAndNonAdminUser(context, UserHandle.of(10))

        assertThat(result).isFalse()
    }

    @Test
    fun isHsuAndNonAdminUser_isAdminUser_returnsFalse() {
        doReturn(true).`when` { Utils.isHsuAppManagementEnabled() }
        doReturn(true).`when` { Utils.isHeadlessSystemUser(UserHandle.of(0)) }
        whenever(userManager.isAdminUser).thenReturn(true)

        val result = Utils.isHsuAndNonAdminUser(context, UserHandle.of(0))

        assertThat(result).isFalse()
    }

    @Test
    fun isHsuAndNonAdminUser_isHsuAndNonAdminUser_returnsTrue() {
        doReturn(true).`when` { Utils.isHsuAppManagementEnabled() }
        doReturn(true).`when` { Utils.isHeadlessSystemUser(UserHandle.of(0)) }
        whenever(userManager.isAdminUser).thenReturn(false)

        val result = Utils.isHsuAndNonAdminUser(context, UserHandle.of(0))

        assertThat(result).isTrue()
    }
}
