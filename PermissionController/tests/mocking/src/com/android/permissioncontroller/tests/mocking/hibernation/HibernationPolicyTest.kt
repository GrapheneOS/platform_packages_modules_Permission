/*
 * Copyright (C) 2022 The Android Open Source Project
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

import android.Manifest
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.database.ContentObserver
import android.net.Uri
import android.os.Binder
import android.os.Build
import android.os.SystemClock
import android.os.UserHandle
import android.os.UserManager
import android.preference.PreferenceManager
import android.provider.DeviceConfig
import android.provider.Settings
import android.safetycenter.SafetyCenterManager
import android.safetycenter.SafetyEvent
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import androidx.arch.core.executor.ArchTaskExecutor
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import com.android.dx.mockito.inline.extended.ExtendedMockito
import com.android.modules.utils.build.SdkLevel
import com.android.permissioncontroller.Constants
import com.android.permissioncontroller.PermissionControllerApplication
import com.android.permissioncontroller.hibernation.HibernationBroadcastReceiver
import com.android.permissioncontroller.hibernation.ONE_DAY_MS
import com.android.permissioncontroller.hibernation.PREF_KEY_ELAPSED_REALTIME_SNAPSHOT
import com.android.permissioncontroller.hibernation.PREF_KEY_START_TIME_OF_UNUSED_APP_TRACKING
import com.android.permissioncontroller.hibernation.PREF_KEY_SYSTEM_TIME_SNAPSHOT
import com.android.permissioncontroller.hibernation.SNAPSHOT_UNINITIALIZED
import com.android.permissioncontroller.hibernation.getStartTimeOfUnusedAppTracking
import com.android.permissioncontroller.hibernation.isPackageHibernationExemptBySystem
import com.android.permissioncontroller.hibernation.rescanAndPushDataToSafetyCenter
import com.android.permissioncontroller.permission.data.UsersLiveData
import com.android.permissioncontroller.permission.domain.usecase.v31.isPermissionGroupUserSensitive
import com.android.permissioncontroller.permission.model.livedatatypes.LightPackageInfo
import com.android.permissioncontroller.permission.utils.ContextCompat
import com.android.permissioncontroller.permission.utils.Utils
import com.android.permissioncontroller.permission.utils.getInitializedValue
import com.android.permissioncontroller.pm.data.repository.v31.PackageRepository
import com.google.common.truth.Truth.assertThat
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Ignore
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyBoolean
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyString
import org.mockito.ArgumentMatchers.eq
import org.mockito.Mock
import org.mockito.Mockito
import org.mockito.Mockito.doThrow
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.`when`
import org.mockito.MockitoAnnotations
import org.mockito.MockitoSession
import org.mockito.quality.Strictness

/** Unit tests for [HibernationPolicy]. */
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.S, codeName = "S")
class HibernationPolicyTest {

    companion object {
        private val application = Mockito.mock(PermissionControllerApplication::class.java)
        private const val USER_SETUP_INCOMPLETE = 0
        private const val USER_SETUP_COMPLETE = 1
        private const val IS_DEMO_MODE = 1
        private const val TEST_PKG_NAME = "test.package"
    }

    @Mock lateinit var jobScheduler: JobScheduler
    @Mock lateinit var context: Context
    @Mock lateinit var userManager: UserManager
    @Mock lateinit var packageManager: PackageManager
    @Mock lateinit var telecomManager: TelecomManager
    @Mock lateinit var contentResolver: ContentResolver

    private lateinit var realContext: Context
    private lateinit var receiver: HibernationBroadcastReceiver
    private lateinit var sharedPreferences: SharedPreferences
    private lateinit var mockitoSession: MockitoSession
    private lateinit var filesDir: File
    private lateinit var userHandle: UserHandle

    @Before
    fun setup() {
        MockitoAnnotations.initMocks(this)
        mockitoSession =
            ExtendedMockito.mockitoSession()
                .mockStatic(PermissionControllerApplication::class.java)
                .mockStatic(DeviceConfig::class.java)
                .mockStatic(Settings.Secure::class.java)
                .mockStatic(Settings.Global::class.java)
                .spyStatic(UserManager::class.java)
                .mockStatic(SdkLevel::class.java)
                .mockStatic(Utils::class.java)
                .mockStatic(com.android.permissioncontroller.flags.Flags::class.java)
                .mockStatic(ArchTaskExecutor::class.java)
                .strictness(Strictness.LENIENT)
                .startMocking()
        `when`(PermissionControllerApplication.get()).thenReturn(application)

        val archTaskExecutor = Mockito.mock(ArchTaskExecutor::class.java)
        ExtendedMockito.doReturn(archTaskExecutor).`when` { ArchTaskExecutor.getInstance() }
        `when`(archTaskExecutor.isMainThread).thenReturn(true)
        `when`(Settings.Secure.getInt(any(), eq(Settings.Secure.USER_SETUP_COMPLETE), anyInt()))
            .thenReturn(USER_SETUP_COMPLETE)
        `when`(Settings.Secure.getUriFor(any())).thenReturn(Mockito.mock(Uri::class.java))

        realContext = ApplicationProvider.getApplicationContext()
        userHandle = UserHandle.getUserHandleForUid(Binder.getCallingUid())
        sharedPreferences =
            PreferenceManager.getDefaultSharedPreferences(realContext.applicationContext)

        `when`(context.getSharedPreferences(anyString(), anyInt())).thenReturn(sharedPreferences)
        `when`(context.getSystemService(UserManager::class.java)).thenReturn(userManager)
        `when`(application.getSystemService(TelecomManager::class.java)).thenReturn(telecomManager)
        `when`(application.packageManager).thenReturn(packageManager)
        `when`(application.applicationContext).thenReturn(context)

        filesDir = realContext.cacheDir
        `when`(application.filesDir).thenReturn(filesDir)
        `when`(context.getSystemService(JobScheduler::class.java)).thenReturn(jobScheduler)
        `when`(context.contentResolver).thenReturn(contentResolver)
        `when`(jobScheduler.schedule(Mockito.any())).thenReturn(JobScheduler.RESULT_SUCCESS)

        receiver = HibernationBroadcastReceiver()
    }

    @After
    fun cleanup() {
        if (::mockitoSession.isInitialized) {
            mockitoSession.finishMocking()
        }
        if (::sharedPreferences.isInitialized) {
            sharedPreferences.edit().clear().commit()
        }
        if (::filesDir.isInitialized) {
            val logFile = File(filesDir, Constants.LOGS_TO_DUMP_FILE)
            logFile.delete()
        }
    }

    @Test
    fun onReceive_userSetupIncomplete_doesNotInitializeStartTime() {
        `when`(Settings.Secure.getInt(any(), eq(Settings.Secure.USER_SETUP_COMPLETE), anyInt()))
            .thenReturn(USER_SETUP_INCOMPLETE)

        receiver.onReceive(context, Intent(Intent.ACTION_BOOT_COMPLETED))

        val startTimeOfUnusedAppTracking =
            sharedPreferences.getLong(
                PREF_KEY_START_TIME_OF_UNUSED_APP_TRACKING,
                SNAPSHOT_UNINITIALIZED,
            )
        assertThat(startTimeOfUnusedAppTracking).isEqualTo(SNAPSHOT_UNINITIALIZED)
    }

    @Test
    fun onReceive_userSetupCompletes_initializesStartTime() {
        `when`(Settings.Secure.getInt(any(), eq(Settings.Secure.USER_SETUP_COMPLETE), anyInt()))
            .thenReturn(USER_SETUP_INCOMPLETE)

        receiver.onReceive(context, Intent(Intent.ACTION_BOOT_COMPLETED))

        val contentObserverCaptor = ArgumentCaptor.forClass(ContentObserver::class.java)
        val uri = Settings.Secure.getUriFor(Settings.Secure.USER_SETUP_COMPLETE)
        verify(contentResolver)
            .registerContentObserver(eq(uri), anyBoolean(), contentObserverCaptor.capture())
        val contentObserver = contentObserverCaptor.value
        `when`(Settings.Secure.getInt(any(), eq(Settings.Secure.USER_SETUP_COMPLETE), anyInt()))
            .thenReturn(USER_SETUP_COMPLETE)
        contentObserver.onChange(/* selfChange= */ false, uri)

        val startTimeOfUnusedAppTracking =
            sharedPreferences.getLong(
                PREF_KEY_START_TIME_OF_UNUSED_APP_TRACKING,
                SNAPSHOT_UNINITIALIZED,
            )
        assertThat(startTimeOfUnusedAppTracking).isNotEqualTo(SNAPSHOT_UNINITIALIZED)
    }

    @Test
    fun onReceive_shouldInitializeAndAdjustStartTimeOfUnusedAppTracking() {
        receiver.onReceive(context, Intent(Intent.ACTION_BOOT_COMPLETED))
        val startTimeOfUnusedAppTracking =
            sharedPreferences.getLong(
                PREF_KEY_START_TIME_OF_UNUSED_APP_TRACKING,
                SNAPSHOT_UNINITIALIZED,
            )
        val systemTimeSnapshot =
            sharedPreferences.getLong(PREF_KEY_SYSTEM_TIME_SNAPSHOT, SNAPSHOT_UNINITIALIZED)
        val realtimeSnapshot =
            sharedPreferences.getLong(PREF_KEY_ELAPSED_REALTIME_SNAPSHOT, SNAPSHOT_UNINITIALIZED)
        val currentTimeMillis = System.currentTimeMillis()
        val currentRealTime = SystemClock.elapsedRealtime()
        assertThat(startTimeOfUnusedAppTracking).isNotEqualTo(SNAPSHOT_UNINITIALIZED)
        assertThat(startTimeOfUnusedAppTracking).isNotEqualTo(currentTimeMillis)
        assertThat(systemTimeSnapshot).isNotEqualTo(SNAPSHOT_UNINITIALIZED)
        assertThat(realtimeSnapshot).isNotEqualTo(SNAPSHOT_UNINITIALIZED)
        assertThat(systemTimeSnapshot).isLessThan(currentTimeMillis)
        assertThat(realtimeSnapshot).isLessThan(currentRealTime)

        receiver.onReceive(context, Intent(Intent.ACTION_TIME_CHANGED))
        assertAdjustedTime(systemTimeSnapshot, realtimeSnapshot)

        receiver.onReceive(context, Intent(Intent.ACTION_TIMEZONE_CHANGED))
        assertAdjustedTime(systemTimeSnapshot, realtimeSnapshot)
    }

    @Test
    fun onReceive_schedulesJob() {
        receiver.onReceive(context, Intent(Intent.ACTION_BOOT_COMPLETED))

        verify(jobScheduler).schedule(any())
    }

    @Test
    fun onReceive_demoMode_doesNotScheduleJob() {
        `when`(Settings.Global.getInt(any(), eq(Settings.Global.DEVICE_DEMO_MODE), anyInt()))
            .thenReturn(IS_DEMO_MODE)

        receiver.onReceive(context, Intent(Intent.ACTION_BOOT_COMPLETED))

        verifyNoInteractions(jobScheduler)
    }

    @Test
    fun onReceive_userSetupCompletesAndDemoMode_cancelsJob() {
        `when`(Settings.Secure.getInt(any(), eq(Settings.Secure.USER_SETUP_COMPLETE), anyInt()))
            .thenReturn(USER_SETUP_INCOMPLETE)

        receiver.onReceive(context, Intent(Intent.ACTION_BOOT_COMPLETED))

        val contentObserverCaptor = ArgumentCaptor.forClass(ContentObserver::class.java)
        val uri = Settings.Secure.getUriFor(Settings.Secure.USER_SETUP_COMPLETE)
        verify(contentResolver)
            .registerContentObserver(eq(uri), anyBoolean(), contentObserverCaptor.capture())
        val contentObserver = contentObserverCaptor.value
        `when`(Settings.Secure.getInt(any(), eq(Settings.Secure.USER_SETUP_COMPLETE), anyInt()))
            .thenReturn(USER_SETUP_COMPLETE)

        `when`(Settings.Global.getInt(any(), eq(Settings.Global.DEVICE_DEMO_MODE), anyInt()))
            .thenReturn(IS_DEMO_MODE)

        contentObserver.onChange(/* selfChange= */ false, uri)

        verify(jobScheduler).cancel(Constants.HIBERNATION_JOB_ID)
    }

    @Test
    fun getStartTimeOfUnusedAppTracking_shouldReturnExpectedValue() {
        assertThat(getStartTimeOfUnusedAppTracking(sharedPreferences))
            .isNotEqualTo(SNAPSHOT_UNINITIALIZED)
        receiver.onReceive(context, Intent(Intent.ACTION_BOOT_COMPLETED))
        val systemTimeSnapshot =
            sharedPreferences.getLong(PREF_KEY_SYSTEM_TIME_SNAPSHOT, SNAPSHOT_UNINITIALIZED)
        sharedPreferences
            .edit()
            .putLong(PREF_KEY_SYSTEM_TIME_SNAPSHOT, systemTimeSnapshot - ONE_DAY_MS)
            .apply()
        assertThat(getStartTimeOfUnusedAppTracking(sharedPreferences))
            .isNotEqualTo(systemTimeSnapshot)
    }

    @Test
    fun onReceive_bootCompleted_clockJumpDetected_shouldAdjustSnapshot() {
        val now = System.currentTimeMillis()
        val elapsedRealtime = SystemClock.elapsedRealtime()
        val clockJumpDelta = 15 * ONE_DAY_MS // 15 days clock jump

        // Pre-populate SharedPreferences with "future" time
        sharedPreferences
            .edit()
            .putLong(PREF_KEY_SYSTEM_TIME_SNAPSHOT, now + clockJumpDelta)
            .putLong(PREF_KEY_ELAPSED_REALTIME_SNAPSHOT, elapsedRealtime)
            .putLong(PREF_KEY_START_TIME_OF_UNUSED_APP_TRACKING, now + clockJumpDelta)
            .apply()


        receiver.onReceive(context, Intent(Intent.ACTION_BOOT_COMPLETED))

        // Verify that the tracking start time was successfully adjusted back to 'now'
        val adjustedStartTime = sharedPreferences.getLong(
            PREF_KEY_START_TIME_OF_UNUSED_APP_TRACKING,
            SNAPSHOT_UNINITIALIZED
        )
        assertThat(adjustedStartTime).isLessThan(now + clockJumpDelta)
        // Check that the adjusted start time is extremely close to 'now' (within 60s)
        assertThat(Math.abs(adjustedStartTime - now)).isLessThan(60000L)
    }

    @Test
    fun isHeadlessSystemUser_systemUserInHSUM_returnsTrue() {
        ExtendedMockito.doReturn(true).`when` { SdkLevel.isAtLeastS() }
        ExtendedMockito.doReturn(true).`when` { UserManager.isHeadlessSystemUserMode() }

        // Use the real Utils.isHeadlessSystemUser here
        ExtendedMockito.doCallRealMethod().`when` {
            Utils.isHeadlessSystemUser(any(UserHandle::class.java))
        }

        assertThat(Utils.isHeadlessSystemUser(UserHandle.SYSTEM)).isTrue()
    }

    @Test
    fun isHeadlessSystemUser_systemUserNotInHSUM_returnsFalse() {
        ExtendedMockito.doReturn(true).`when` { SdkLevel.isAtLeastS() }
        ExtendedMockito.doReturn(false).`when` { UserManager.isHeadlessSystemUserMode() }

        ExtendedMockito.doCallRealMethod().`when` {
            Utils.isHeadlessSystemUser(any(UserHandle::class.java))
        }

        assertThat(Utils.isHeadlessSystemUser(UserHandle.SYSTEM)).isFalse()
    }

    @Test
    fun onUpdate_hsuAppManagementEnabled_includesSystemUser() = runBlocking {
        ExtendedMockito.doReturn(true).`when` { SdkLevel.isAtLeastC() }
        ExtendedMockito.doReturn(true).`when` {
            com.android.permissioncontroller.flags.Flags.permissionSettingsHsuAppManagement()
        }
        ExtendedMockito.doReturn(true).`when` { UserManager.isHeadlessSystemUserMode() }
        ExtendedMockito.doReturn(true).`when` { Utils.isHeadlessSystemUser(UserHandle.SYSTEM) }
        `when`(userManager.userProfiles).thenReturn(listOf(userHandle))

        UsersLiveData.update()

        assertThat(UsersLiveData.getInitializedValue()).contains(UserHandle.SYSTEM)
    }

    @Test
    fun isPermissionGroupUserSensitive_hsuUser_returnsFalse() = runBlocking {
        ExtendedMockito.doReturn(true).`when` { SdkLevel.isAtLeastC() }
        ExtendedMockito.doReturn(true).`when` {
            com.android.permissioncontroller.flags.Flags.permissionSettingsHsuAppManagement()
        }
        ExtendedMockito.doReturn(true).`when` { Utils.isHeadlessSystemUser(UserHandle.SYSTEM) }

        val isSensitive =
            isPermissionGroupUserSensitive(
                "pkg",
                "group",
                UserHandle.SYSTEM.identifier,
                Mockito.mock(
                    com.android.permissioncontroller.permission.data.repository.v31
                            .PermissionRepository::class
                        .java
                ),
                Mockito.mock(PackageRepository::class.java),
            )

        assertThat(isSensitive).isFalse()
    }

    @Test
    @Ignore("b/371061181")
    // This method under test initializes several SmartAsyncMediatorLiveData classes which run code
    // on GlobalScope which the unit test has no control over. This can lead to the code running
    // during other tests which may not have the right static mocks.
    // Until this is fixed, this test should be ignored to prevent flaky test faliures.
    fun isPackageExemptBySystem_isCallingApp_returnsTrue() =
        runBlocking<Unit> {
            val pkgInfo = makePackageInfo(TEST_PKG_NAME)

            `when`(
                    context.checkPermission(
                        eq(Manifest.permission.MANAGE_OWN_CALLS),
                        anyInt(),
                        eq(pkgInfo.uid),
                    )
                )
                .thenReturn(PERMISSION_GRANTED)
            `when`(
                    context.checkPermission(
                        eq(Manifest.permission.RECORD_AUDIO),
                        anyInt(),
                        eq(pkgInfo.uid),
                    )
                )
                .thenReturn(PERMISSION_GRANTED)
            `when`(
                    context.checkPermission(
                        eq(Manifest.permission.WRITE_CALL_LOG),
                        anyInt(),
                        eq(pkgInfo.uid),
                    )
                )
                .thenReturn(PERMISSION_GRANTED)
            `when`(telecomManager.selfManagedPhoneAccounts)
                .thenReturn(
                    listOf(PhoneAccountHandle(ComponentName(TEST_PKG_NAME, "Service"), "id"))
                )

            assertThat(isPackageHibernationExemptBySystem(pkgInfo, userHandle)).isTrue()
        }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.TIRAMISU)
    fun rescanAndPushDataToSafetyCenter_throwsIllegalArgumentException_doesNotCrash() {
        val mockSafetyCenterManager = Mockito.mock(SafetyCenterManager::class.java)
        `when`(context.getSystemService(SafetyCenterManager::class.java))
            .thenReturn(mockSafetyCenterManager)
        doThrow(IllegalArgumentException::class.java)
            .`when`(mockSafetyCenterManager)
            .setSafetySourceData(
                eq(Constants.UNUSED_APPS_SAFETY_CENTER_SOURCE_ID),
                any(), // Can be null or a SafetySourceData object depending on SharedPreferences
                any(SafetyEvent::class.java),
            )

        val safetyEvent =
            SafetyEvent.Builder(SafetyEvent.SAFETY_EVENT_TYPE_SOURCE_STATE_CHANGED).build()
        rescanAndPushDataToSafetyCenter(context, 12345L, safetyEvent)

        verify(mockSafetyCenterManager)
            .setSafetySourceData(
                eq(Constants.UNUSED_APPS_SAFETY_CENTER_SOURCE_ID),
                any(),
                any(SafetyEvent::class.java),
            )
    }

    private fun assertAdjustedTime(systemTimeSnapshot: Long, realtimeSnapshot: Long) {
        val newStartTimeOfUnusedAppTracking =
            sharedPreferences.getLong(
                PREF_KEY_START_TIME_OF_UNUSED_APP_TRACKING,
                SNAPSHOT_UNINITIALIZED,
            )
        val newSystemTimeSnapshot =
            sharedPreferences.getLong(PREF_KEY_SYSTEM_TIME_SNAPSHOT, SNAPSHOT_UNINITIALIZED)
        val newRealtimeSnapshot =
            sharedPreferences.getLong(PREF_KEY_ELAPSED_REALTIME_SNAPSHOT, SNAPSHOT_UNINITIALIZED)
        assertThat(newStartTimeOfUnusedAppTracking).isNotEqualTo(SNAPSHOT_UNINITIALIZED)
        assertThat(newSystemTimeSnapshot).isNotEqualTo(SNAPSHOT_UNINITIALIZED)
        assertThat(newSystemTimeSnapshot).isGreaterThan(systemTimeSnapshot)
        assertThat(newRealtimeSnapshot).isNotEqualTo(SNAPSHOT_UNINITIALIZED)
        assertThat(newRealtimeSnapshot).isAtLeast(realtimeSnapshot)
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
