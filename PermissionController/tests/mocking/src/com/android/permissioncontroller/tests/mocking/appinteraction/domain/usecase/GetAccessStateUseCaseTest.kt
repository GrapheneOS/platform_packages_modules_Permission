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

import android.app.AppInteractionManager.ACCESS_FLAG_COMPAT_GRANTED
import android.app.AppInteractionManager.ACCESS_FLAG_ONE_TIME
import android.app.AppInteractionManager.ACCESS_FLAG_OTHER_GRANTED
import android.app.AppInteractionManager.ACCESS_FLAG_OTHER_REVOKED
import android.app.AppInteractionManager.ACCESS_FLAG_UPGRADE_GRANTED
import android.app.AppInteractionManager.ACCESS_FLAG_USER_GRANTED
import android.app.AppInteractionManager.ACCESS_FLAG_USER_REVOKED
import android.os.Build
import android.platform.test.annotations.RequiresFlagsEnabled
import android.platform.test.flag.junit.DeviceFlagsValueProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import com.android.permissioncontroller.appinteraction.domain.usecase.GetAccessStateUseCase
import com.android.permissioncontroller.appinteraction.domain.usecase.GetAccessStateUseCase.Companion.ACCESS_STATE_ALLOWED
import com.android.permissioncontroller.appinteraction.domain.usecase.GetAccessStateUseCase.Companion.ACCESS_STATE_ASK_EVERY_TIME
import com.android.permissioncontroller.appinteraction.domain.usecase.GetAccessStateUseCase.Companion.ACCESS_STATE_NOT_ALLOWED
import com.android.permissioncontroller.tests.mocking.appinteraction.data.repository.FakeAppInteractionRepository
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Unit tests for [GetAccessStateUseCase]. */
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.CINNAMON_BUN)
@RequiresFlagsEnabled(GetAccessStateUseCaseTest.FLAG_APP_INTERACTION_ACCESS_CONTROL_ENABLED)
class GetAccessStateUseCaseTest {
    @get:Rule val checkFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule()

    @Test
    fun getAccessState_otherGrantedIsAllowed() =
        testGetAccessState(
            mapOf((INTERACTOR_PACKAGE_NAME to TARGET_PACKAGE_NAME) to ACCESS_FLAG_OTHER_GRANTED),
            ACCESS_STATE_ALLOWED,
        )

    @Test
    fun getAccessState_userRevokedIsNotAllowed() =
        testGetAccessState(
            mapOf((INTERACTOR_PACKAGE_NAME to TARGET_PACKAGE_NAME) to ACCESS_FLAG_USER_REVOKED),
            ACCESS_STATE_NOT_ALLOWED,
        )

    @Test
    fun getAccessState_defaultGrantedIsAllowed() =
        testGetAccessState(
            mapOf((INTERACTOR_PACKAGE_NAME to TARGET_PACKAGE_NAME) to ACCESS_FLAG_UPGRADE_GRANTED),
            ACCESS_STATE_ALLOWED,
        )

    @Test
    fun getAccessState_oneTimeGrantedIsAskEveryTime() =
        testGetAccessState(
            mapOf((INTERACTOR_PACKAGE_NAME to TARGET_PACKAGE_NAME) to ACCESS_FLAG_ONE_TIME),
            ACCESS_STATE_ASK_EVERY_TIME,
        )

    @Test
    fun getAccessState_invalidFlagIsNotAllowed() =
        testGetAccessState(
            mapOf((INTERACTOR_PACKAGE_NAME to TARGET_PACKAGE_NAME) to 0),
            ACCESS_STATE_NOT_ALLOWED,
        )

    @Test
    fun getAccessState_otherGrantedOverridesUserDecision() =
        testGetAccessState(
            mapOf(
                (INTERACTOR_PACKAGE_NAME to TARGET_PACKAGE_NAME) to
                    (ACCESS_FLAG_OTHER_GRANTED or ACCESS_FLAG_USER_REVOKED)
            ),
            ACCESS_STATE_ALLOWED,
        )

    @Test
    fun getAccessState_otherRevokedOverridesUserDecision() =
        testGetAccessState(
            mapOf(
                (INTERACTOR_PACKAGE_NAME to TARGET_PACKAGE_NAME) to
                    (ACCESS_FLAG_OTHER_REVOKED or ACCESS_FLAG_USER_GRANTED)
            ),
            ACCESS_STATE_NOT_ALLOWED,
        )

    @Test
    fun getAccessState_userRevokedOverridesCompatGrant() =
        testGetAccessState(
            mapOf(
                (INTERACTOR_PACKAGE_NAME to TARGET_PACKAGE_NAME) to
                    (ACCESS_FLAG_USER_REVOKED or ACCESS_FLAG_COMPAT_GRANTED)
            ),
            ACCESS_STATE_NOT_ALLOWED,
        )

    private fun testGetAccessState(
        accessFlags: Map<Pair<String, String>, Int>,
        expectedAccessState: Int,
    ) = runTest {
        val repository = FakeAppInteractionRepository(accessFlags = accessFlags)
        val useCase = GetAccessStateUseCase(repository)

        assertThat(useCase(INTERACTOR_PACKAGE_NAME, TARGET_PACKAGE_NAME))
            .isEqualTo(expectedAccessState)
    }

    @Test
    fun getAccessStates_targetsForInteractor() = runTest {
        val accessFlags =
            mapOf(
                (INTERACTOR_PACKAGE_NAME to TARGET_PACKAGE_NAME) to ACCESS_FLAG_USER_GRANTED,
                (INTERACTOR_PACKAGE_NAME to TARGET_PACKAGE_NAME2) to ACCESS_FLAG_USER_REVOKED,
            )
        val repository = FakeAppInteractionRepository(accessFlags = accessFlags)
        val useCase = GetAccessStateUseCase(repository)

        assertThat(
                useCase(INTERACTOR_PACKAGE_NAME, listOf(TARGET_PACKAGE_NAME, TARGET_PACKAGE_NAME2))
            )
            .containsExactlyEntriesIn(
                mapOf(
                    TARGET_PACKAGE_NAME to ACCESS_STATE_ALLOWED,
                    TARGET_PACKAGE_NAME2 to ACCESS_STATE_NOT_ALLOWED,
                )
            )
    }

    @Test
    fun getAccessStates_interactorsForTarget() = runTest {
        val accessFlags =
            mapOf(
                (INTERACTOR_PACKAGE_NAME to TARGET_PACKAGE_NAME) to ACCESS_FLAG_USER_REVOKED,
                (INTERACTOR_PACKAGE_NAME2 to TARGET_PACKAGE_NAME) to ACCESS_FLAG_USER_GRANTED,
            )
        val repository = FakeAppInteractionRepository(accessFlags = accessFlags)
        val useCase = GetAccessStateUseCase(repository)

        assertThat(
                useCase(
                    listOf(INTERACTOR_PACKAGE_NAME, INTERACTOR_PACKAGE_NAME2),
                    TARGET_PACKAGE_NAME,
                )
            )
            .containsExactlyEntriesIn(
                mapOf(
                    INTERACTOR_PACKAGE_NAME to ACCESS_STATE_NOT_ALLOWED,
                    INTERACTOR_PACKAGE_NAME2 to ACCESS_STATE_ALLOWED,
                )
            )
    }

    companion object {
        // Flag lib changes has caused issues with jarjar and now annotations require the jarjar
        // package prepended to the flag string
        const val FLAG_APP_INTERACTION_ACCESS_CONTROL_ENABLED =
            "com.android.permissioncontroller.jarjar.android.permission.flags.app_interaction_access_control_enabled"
        private const val INTERACTOR_PACKAGE_NAME = "test.interactor.package"
        private const val INTERACTOR_PACKAGE_NAME2 = "test.interactor.package2"
        private const val TARGET_PACKAGE_NAME = "test.target.package"
        private const val TARGET_PACKAGE_NAME2 = "test.target.package2"
    }
}
