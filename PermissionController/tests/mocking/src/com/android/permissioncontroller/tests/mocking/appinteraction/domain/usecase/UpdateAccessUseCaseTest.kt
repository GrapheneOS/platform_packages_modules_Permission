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
package com.android.permissioncontroller.tests.mocking.appinteraction.domain.usecase

import android.app.AppInteractionManager.ACCESS_FLAG_ONE_TIME
import android.app.AppInteractionManager.ACCESS_FLAG_OTHER_GRANTED
import android.app.AppInteractionManager.ACCESS_FLAG_OTHER_REVOKED
import android.app.AppInteractionManager.ACCESS_FLAG_USER_GRANTED
import android.app.AppInteractionManager.ACCESS_FLAG_USER_REVOKED
import android.os.Build
import android.platform.test.annotations.RequiresFlagsEnabled
import android.platform.test.flag.junit.DeviceFlagsValueProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import com.android.permissioncontroller.appinteraction.domain.usecase.GetAccessStateUseCase.Companion.ACCESS_STATE_ALLOWED
import com.android.permissioncontroller.appinteraction.domain.usecase.GetAccessStateUseCase.Companion.ACCESS_STATE_ASK_EVERY_TIME
import com.android.permissioncontroller.appinteraction.domain.usecase.GetAccessStateUseCase.Companion.ACCESS_STATE_NOT_ALLOWED
import com.android.permissioncontroller.appinteraction.domain.usecase.UpdateAccessUseCase
import com.android.permissioncontroller.tests.mocking.appinteraction.data.repository.FakeAppInteractionRepository
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Unit tests for [UpdateAccessUseCase]. */
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.CINNAMON_BUN)
@RequiresFlagsEnabled(UpdateAccessUseCaseTest.FLAG_APP_INTERACTION_ACCESS_CONTROL_ENABLED)
class UpdateAccessUseCaseTest {
    @get:Rule val checkFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule()

    @Test
    fun updateAccess() = runTest {
        val repository = FakeAppInteractionRepository()
        val useCase = UpdateAccessUseCase(repository)
        repository.updateAccessFlags(
            TEST_INTERACTOR_PACKAGE_NAME,
            TEST_TARGET_PACKAGE_NAME,
            FLAG_MASK,
            ACCESS_FLAG_OTHER_REVOKED,
        )

        useCase(TEST_INTERACTOR_PACKAGE_NAME, TEST_TARGET_PACKAGE_NAME, ACCESS_STATE_ALLOWED)
        assertThat(
                repository.getAccessFlags(
                    TEST_INTERACTOR_PACKAGE_NAME,
                    TEST_TARGET_PACKAGE_NAME,
                ) and FLAG_MASK
            )
            .isEqualTo(ACCESS_FLAG_USER_GRANTED)

        useCase(TEST_INTERACTOR_PACKAGE_NAME, TEST_TARGET_PACKAGE_NAME, ACCESS_STATE_NOT_ALLOWED)
        assertThat(
                repository.getAccessFlags(
                    TEST_INTERACTOR_PACKAGE_NAME,
                    TEST_TARGET_PACKAGE_NAME,
                ) and FLAG_MASK
            )
            .isEqualTo(ACCESS_FLAG_USER_REVOKED)

        useCase(TEST_INTERACTOR_PACKAGE_NAME, TEST_TARGET_PACKAGE_NAME, ACCESS_STATE_ASK_EVERY_TIME)
        assertThat(
                repository.getAccessFlags(
                    TEST_INTERACTOR_PACKAGE_NAME,
                    TEST_TARGET_PACKAGE_NAME,
                ) and FLAG_MASK
            )
            .isEqualTo(ACCESS_FLAG_USER_REVOKED or ACCESS_FLAG_ONE_TIME)
    }

    companion object {
        // Flag lib changes has caused issues with jarjar and now annotations require the jarjar
        // package prepended to the flag string
        const val FLAG_APP_INTERACTION_ACCESS_CONTROL_ENABLED =
            "com.android.permissioncontroller.jarjar.android.permission.flags.app_interaction_access_control_enabled"
        private const val TEST_INTERACTOR_PACKAGE_NAME = "test.interactor.package"
        private const val TEST_TARGET_PACKAGE_NAME = "test.target.package"
        private const val FLAG_MASK =
            ACCESS_FLAG_USER_GRANTED or
                ACCESS_FLAG_USER_REVOKED or
                ACCESS_FLAG_OTHER_GRANTED or
                ACCESS_FLAG_OTHER_REVOKED or
                ACCESS_FLAG_ONE_TIME
    }
}
