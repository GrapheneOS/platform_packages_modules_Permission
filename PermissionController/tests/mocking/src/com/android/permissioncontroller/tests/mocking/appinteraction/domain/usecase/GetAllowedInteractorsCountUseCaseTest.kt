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

package com.android.permissioncontroller.tests.mocking.appinteraction.domain.usecase

import android.app.AppInteractionManager
import android.os.Build
import android.platform.test.annotations.RequiresFlagsEnabled
import android.platform.test.flag.junit.DeviceFlagsValueProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import com.android.permissioncontroller.appinteraction.domain.usecase.GetAccessStateUseCase
import com.android.permissioncontroller.appinteraction.domain.usecase.GetAllowedInteractorsCountUseCase
import com.android.permissioncontroller.tests.mocking.appinteraction.data.repository.FakeAppInteractionRepository
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.CINNAMON_BUN)
@RequiresFlagsEnabled(
    GetAllowedInteractorsCountUseCaseTest.FLAG_APP_INTERACTION_ACCESS_CONTROL_ENABLED
)
class GetAllowedInteractorsCountUseCaseTest {
    @get:Rule val checkFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule()

    private val dispatcher = UnconfinedTestDispatcher()

    @Test
    fun count_givenNoInteractors_emitsZero() = runTest {
        val fakeRepository = FakeAppInteractionRepository(interactors = emptyList())
        val useCase =
            GetAllowedInteractorsCountUseCase(
                repository = fakeRepository,
                getAccessStateUseCase = GetAccessStateUseCase(fakeRepository),
                dispatcher = dispatcher,
            )

        val result = useCase().first()
        assertThat(result).isEqualTo(0)
    }

    @Test
    fun count_givenMixedInteractors_emitsCorrectTotal() = runTest {
        val interactorA = "com.interactor.a"
        val interactorB = "com.interactor.b"
        val target = "com.target"

        val fakeRepository =
            FakeAppInteractionRepository(
                interactors = listOf(interactorA, interactorB),
                targets = listOf(target),
                accessFlags =
                    mapOf(
                        (interactorA to target) to AppInteractionManager.ACCESS_FLAG_USER_GRANTED,
                        (interactorB to target) to AppInteractionManager.ACCESS_FLAG_USER_REVOKED,
                    ),
            )
        val useCase =
            GetAllowedInteractorsCountUseCase(
                repository = fakeRepository,
                getAccessStateUseCase = GetAccessStateUseCase(fakeRepository),
                dispatcher = dispatcher,
            )

        val result = useCase().first()
        assertThat(result).isEqualTo(1) // Only interactor A is permitted
    }

    @Test
    fun count_givenAllRevokedInteractors_emitsZero() = runTest {
        val fakeRepository =
            FakeAppInteractionRepository(
                interactors = listOf("com.interactor.c"),
                targets = listOf("com.target"),
                accessFlags =
                    mapOf(
                        ("com.interactor.c" to "com.target") to
                            AppInteractionManager.ACCESS_FLAG_USER_REVOKED
                    ),
            )
        val useCase =
            GetAllowedInteractorsCountUseCase(
                repository = fakeRepository,
                getAccessStateUseCase = GetAccessStateUseCase(fakeRepository),
                dispatcher = dispatcher,
            )

        val result = useCase().first()
        assertThat(result).isEqualTo(0) // Safe-fallback to Zero
    }

    @Test
    fun count_reactsToBackendChanges_emitsUpdatedCount() = runTest {
        val interactorA = "com.interactor.a"
        val target = "com.target"

        val fakeRepository =
            FakeAppInteractionRepository(
                interactors = listOf(interactorA),
                targets = listOf(target),
                accessFlags = mapOf((interactorA to target) to 0),
            )
        val useCase =
            GetAllowedInteractorsCountUseCase(
                repository = fakeRepository,
                getAccessStateUseCase = GetAccessStateUseCase(fakeRepository),
                dispatcher = dispatcher,
            )

        val emittedValues = mutableListOf<Int>()
        val job = launch(dispatcher) { useCase().collect { emittedValues.add(it) } }

        // Initial emission should be 0
        assertThat(emittedValues).containsExactly(0)

        // Fire state change (Allow interactor)
        fakeRepository.updateAccessFlags(
            interactorPackageName = interactorA,
            targetPackageName = target,
            flagMask = AppInteractionManager.ACCESS_FLAG_USER_GRANTED,
            flags = AppInteractionManager.ACCESS_FLAG_USER_GRANTED,
        )

        // Verification
        runCurrent()
        assertThat(emittedValues).containsExactly(0, 1).inOrder()

        job.cancel()
    }

    @Test
    fun targetCount_givenNoInteractorsForTarget_emitsZero() = runTest {
        val fakeRepository =
            FakeAppInteractionRepository(interactors = emptyList(), targets = listOf("com.target"))
        val useCase =
            GetAllowedInteractorsCountUseCase(
                repository = fakeRepository,
                getAccessStateUseCase = GetAccessStateUseCase(fakeRepository),
                dispatcher = dispatcher,
            )

        val result = useCase("com.target").first()
        assertThat(result).isEqualTo(0)
    }

    @Test
    fun targetCount_givenNotATarget_emitsNull() = runTest {
        val fakeRepository =
            FakeAppInteractionRepository(interactors = emptyList(), targets = emptyList())
        val useCase =
            GetAllowedInteractorsCountUseCase(
                repository = fakeRepository,
                getAccessStateUseCase = GetAccessStateUseCase(fakeRepository),
                dispatcher = dispatcher,
            )

        val result = useCase("com.target").first()
        assertThat(result).isNull()
    }

    @Test
    fun targetCount_givenMixedStatesForTarget_emitsCorrectCount() = runTest {
        val target = "com.target"
        val interactorA = "com.interactor.a"
        val interactorB = "com.interactor.b"

        val fakeRepository =
            FakeAppInteractionRepository(
                interactors = listOf(interactorA, interactorB),
                targets = listOf(target),
                accessFlags =
                    mapOf(
                        (interactorA to target) to AppInteractionManager.ACCESS_FLAG_USER_GRANTED,
                        (interactorB to target) to AppInteractionManager.ACCESS_FLAG_USER_REVOKED,
                    ),
            )

        val useCase =
            GetAllowedInteractorsCountUseCase(
                repository = fakeRepository,
                getAccessStateUseCase = GetAccessStateUseCase(fakeRepository),
                dispatcher = dispatcher,
            )

        val result = useCase(target).first()
        assertThat(result).isEqualTo(1)
    }

    @Test
    fun targetCount_reactsToBackendChanges_emitsUpdatedCount() = runTest {
        val target = "com.target"
        val interactorA = "com.interactor.a"

        val fakeRepository =
            FakeAppInteractionRepository(
                interactors = listOf(interactorA),
                targets = listOf(target),
                accessFlags = mapOf((interactorA to target) to 0),
            )
        val useCase =
            GetAllowedInteractorsCountUseCase(
                repository = fakeRepository,
                getAccessStateUseCase = GetAccessStateUseCase(fakeRepository),
                dispatcher = dispatcher,
            )

        val emittedValues = mutableListOf<Int?>()
        val job = launch(dispatcher) { useCase(target).collect { emittedValues.add(it) } }

        assertThat(emittedValues).containsExactly(0)

        fakeRepository.updateAccessFlags(
            interactorPackageName = interactorA,
            targetPackageName = target,
            flagMask = AppInteractionManager.ACCESS_FLAG_USER_GRANTED,
            flags = AppInteractionManager.ACCESS_FLAG_USER_GRANTED,
        )

        runCurrent()
        assertThat(emittedValues).containsExactly(0, 1).inOrder()

        job.cancel()
    }

    companion object {
        const val FLAG_APP_INTERACTION_ACCESS_CONTROL_ENABLED =
            "com.android.permissioncontroller.jarjar.android.permission.flags.app_interaction_access_control_enabled"
    }
}
