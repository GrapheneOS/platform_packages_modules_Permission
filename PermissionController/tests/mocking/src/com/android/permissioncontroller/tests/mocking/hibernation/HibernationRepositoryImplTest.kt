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

import android.app.Application
import android.apphibernation.AppHibernationManager
import android.content.Context
import android.os.Build
import android.os.UserHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import com.android.dx.mockito.inline.extended.ExtendedMockito.mockitoSession
import com.android.permissioncontroller.hibernation.data.repository.HibernationRepositoryImpl
import com.android.permissioncontroller.permission.utils.Utils
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mock
import org.mockito.Mockito.doThrow
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when` as whenever
import org.mockito.MockitoAnnotations
import org.mockito.MockitoSession
import org.mockito.quality.Strictness

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.S, codeName = "S")
class HibernationRepositoryImplTest {

    @Mock lateinit var application: Application
    @Mock lateinit var userContext: Context
    @Mock lateinit var hibernationManager: AppHibernationManager

    private var mockitoSession: MockitoSession? = null
    private val testDispatcher = UnconfinedTestDispatcher()
    private val user = UserHandle.of(0)
    private val packageName = "com.example.app"

    private lateinit var repository: HibernationRepositoryImpl

    @Before
    fun setUp() {
        MockitoAnnotations.initMocks(this)
        mockitoSession =
            mockitoSession()
                .mockStatic(Utils::class.java)
                .strictness(Strictness.LENIENT)
                .startMocking()

        whenever(Utils.getUserContext(application, user)).thenReturn(userContext)
        whenever(userContext.getSystemService(AppHibernationManager::class.java))
            .thenReturn(hibernationManager)
        whenever(application.getSystemService(AppHibernationManager::class.java))
            .thenReturn(hibernationManager)

        repository = HibernationRepositoryImpl(application, testDispatcher)
    }

    @After
    fun tearDown() {
        mockitoSession?.finishMocking()
    }

    @Test
    fun getHibernatingPackages_enabled_returnsPackages() = runTest {
        val packages = listOf("pkg1", "pkg2")
        whenever(hibernationManager.getHibernatingPackagesForUser()).thenReturn(packages)

        val result = repository.getHibernatingPackages(user)

        assertThat(result).containsExactly("pkg1", "pkg2")
    }

    @Test
    fun getHibernatingPackages_managerThrows_returnsEmptySet() = runTest {
        whenever(hibernationManager.getHibernatingPackagesForUser())
            .thenThrow(RuntimeException("System dead"))

        val result = repository.getHibernatingPackages(user)

        assertThat(result).isEmpty()
    }

    @Test
    fun isHibernatingForUser_returnsManagerValue() = runTest {
        whenever(hibernationManager.isHibernatingForUser(packageName)).thenReturn(true)

        val result = repository.isHibernatingForUser(packageName, user)

        assertThat(result).isTrue()
        verify(hibernationManager).isHibernatingForUser(packageName)
    }

    @Test
    fun isHibernatingForUser_managerThrows_returnsFalse() = runTest {
        whenever(hibernationManager.isHibernatingForUser(packageName))
            .thenThrow(RuntimeException("Error"))

        val result = repository.isHibernatingForUser(packageName, user)

        assertThat(result).isFalse()
    }

    @Test
    fun setHibernatingForUser_callsManager() = runTest {
        repository.setHibernatingForUser(packageName, user, true)

        verify(hibernationManager).setHibernatingForUser(packageName, true)
    }

    @Test
    fun setHibernatingForUser_managerThrows_graceful() = runTest {
        doThrow(RuntimeException("Error"))
            .`when`(hibernationManager)
            .setHibernatingForUser(packageName, true)

        // Should not crash
        repository.setHibernatingForUser(packageName, user, true)
    }

    @Test
    fun isHibernatingGlobally_returnsManagerValue() = runTest {
        whenever(hibernationManager.isHibernatingGlobally(packageName)).thenReturn(true)

        val result = repository.isHibernatingGlobally(packageName)

        assertThat(result).isTrue()
        verify(hibernationManager).isHibernatingGlobally(packageName)
    }

    @Test
    fun setHibernatingGlobally_callsManager() = runTest {
        repository.setHibernatingGlobally(packageName, true)

        verify(hibernationManager).setHibernatingGlobally(packageName, true)
    }
}
