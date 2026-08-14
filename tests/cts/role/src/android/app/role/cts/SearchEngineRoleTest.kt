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

package android.app.role.cts

import android.app.SearchManager
import android.app.role.RoleManager
import android.os.Build
import android.os.UserHandle
import android.os.allowlist.AllowlistManager
import android.permission.flags.Flags
import android.platform.test.annotations.AppModeFull
import android.platform.test.annotations.RequiresFlagsEnabled
import android.platform.test.flag.junit.DeviceFlagsValueProvider
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.android.bedstead.harrier.BedsteadJUnit4
import com.android.bedstead.harrier.annotations.RequireNotWatch
import com.android.compatibility.common.util.SystemUtil.callWithShellPermissionIdentity
import com.android.compatibility.common.util.SystemUtil.eventually
import com.android.compatibility.common.util.SystemUtil.runShellCommand
import com.android.compatibility.common.util.SystemUtil.runShellCommandOrThrow
import com.android.compatibility.common.util.SystemUtil.runWithShellPermissionIdentity
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Ignore
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Tests for Search Engine Role */
@RunWith(BedsteadJUnit4::class)
@AppModeFull(reason = "Instant apps cannot access RoleManager")
@RequireNotWatch(reason = "Search engine role is not supported on Wear")
@RequiresFlagsEnabled(Flags.FLAG_SEARCH_ENGINE_ROLE_ENABLED)
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.CINNAMON_BUN, codeName = "CinnamonBun")
class SearchEngineRoleTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.context
    private val roleManager = context.getSystemService(RoleManager::class.java)!!
    private lateinit var searchManager: SearchManager
    private val userId = UserHandle.myUserId()

    private var originalRoleHolder: String? = null
    private var originalSetupSearchEngine: String? = null
    private var originalRoleAvailable = false

    @get:Rule val checkFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule()

    @Before
    fun setUp() {
        installApps()

        searchManager = context.getSystemService(SearchManager::class.java)!!
        runWithShellPermissionIdentity {
            originalRoleAvailable = searchManager.isSearchEngineRoleAvailable
            originalSetupSearchEngine = searchManager.userSetupSearchEngineRoleHolder
            originalRoleHolder = roleManager.getRoleHolders(SEARCH_ENGINE_ROLE).firstOrNull()

            searchManager.isSearchEngineRoleAvailable = true
            eventually { assertThat(roleManager.isRoleAvailable(SEARCH_ENGINE_ROLE)).isTrue() }

            searchManager.userSetupSearchEngineRoleHolder = null
            runShellCommand("cmd role clear-role-holders --user $userId $SEARCH_ENGINE_ROLE")
        }
    }

    @After
    fun tearDown() {
        runWithShellPermissionIdentity {
            searchManager.isSearchEngineRoleAvailable = originalRoleAvailable
            searchManager.userSetupSearchEngineRoleHolder = originalSetupSearchEngine
            if (originalRoleHolder != null) {
                runShellCommand(
                    "cmd role add-role-holder --user $userId $SEARCH_ENGINE_ROLE $originalRoleHolder"
                )
            } else {
                runShellCommand("cmd role clear-role-holders --user $userId $SEARCH_ENGINE_ROLE")
            }
        }
        runShellCommand(
            "cmd allowlist clear-shell-allowlist ${AllowlistManager.ALLOWLIST_ID_SEARCH_ENGINE}"
        )
        uninstallApps()
    }

    @Test
    fun isRoleAvailable_whenSearchEngineRoleNotAvailable_returnsFalse() {
        runWithShellPermissionIdentity {
            searchManager.isSearchEngineRoleAvailable = false
            eventually { assertThat(roleManager.isRoleAvailable(SEARCH_ENGINE_ROLE)).isFalse() }
        }
    }

    @Test
    fun addRoleHolder_whenNotAllowlisted_fails() {
        assertThrows(AssertionError::class.java) {
            runShellCommandOrThrow(
                "cmd role add-role-holder --user $userId $SEARCH_ENGINE_ROLE $APP_PACKAGE_NAME"
            )
        }
    }

    @Test
    fun addRoleHolder_whenAllowlistedAndHasSearchBoxWidget_succeeds() {
        runShellCommandOrThrow(
            "cmd allowlist add-packages-with-metadata ${AllowlistManager.ALLOWLIST_ID_SEARCH_ENGINE} $APP_PACKAGE_NAME"
        )
        runShellCommandOrThrow(
            "cmd role add-role-holder --user $userId $SEARCH_ENGINE_ROLE $APP_PACKAGE_NAME"
        )

        eventually {
            val holders = callWithShellPermissionIdentity {
                roleManager.getRoleHolders(SEARCH_ENGINE_ROLE)
            }
            assertThat(holders).containsExactly(APP_PACKAGE_NAME)
        }
    }

    @Test
    fun addRoleHolder_whenAllowlistedButNoSearchBoxWidget_fails() {
        runShellCommandOrThrow(
            "cmd allowlist add-packages-with-metadata ${AllowlistManager.ALLOWLIST_ID_SEARCH_ENGINE} $UNQUALIFIED_APP_PACKAGE_NAME"
        )

        assertThrows(AssertionError::class.java) {
            runShellCommandOrThrow(
                "cmd role add-role-holder --user $userId $SEARCH_ENGINE_ROLE $UNQUALIFIED_APP_PACKAGE_NAME"
            )
        }
    }

    @Test
    fun setUserSetupSearchEngineRoleHolder_bypassesQualificationAndGrantsRole() {
        runWithShellPermissionIdentity {
            searchManager.userSetupSearchEngineRoleHolder = UNQUALIFIED_APP_PACKAGE_NAME
        }

        eventually {
            val holders = callWithShellPermissionIdentity {
                roleManager.getRoleHolders(SEARCH_ENGINE_ROLE)
            }
            assertThat(holders).containsExactly(UNQUALIFIED_APP_PACKAGE_NAME)
        }
    }

    @Test
    fun availabilityChangedToFalse_revokesRoleHolder() {
        runWithShellPermissionIdentity {
            searchManager.userSetupSearchEngineRoleHolder = APP_PACKAGE_NAME
        }
        eventually {
            val holders = callWithShellPermissionIdentity {
                roleManager.getRoleHolders(SEARCH_ENGINE_ROLE)
            }
            assertThat(holders).containsExactly(APP_PACKAGE_NAME)
        }

        runWithShellPermissionIdentity { searchManager.isSearchEngineRoleAvailable = false }
        eventually {
            val holders = callWithShellPermissionIdentity {
                roleManager.getRoleHolders(SEARCH_ENGINE_ROLE)
            }
            assertThat(holders).isEmpty()
        }
    }

    @Test
    fun searchEngineRoleEnabled_whenUserSetupSearchEngineRoleHolderSet_grantsRoleToDefaultHolder() {
        runWithShellPermissionIdentity { searchManager.isSearchEngineRoleAvailable = false }
        eventually {
            val isAvailable = callWithShellPermissionIdentity {
                roleManager.isRoleAvailable(SEARCH_ENGINE_ROLE)
            }
            assertThat(isAvailable).isFalse()
        }

        runWithShellPermissionIdentity {
            searchManager.userSetupSearchEngineRoleHolder = UNQUALIFIED_APP_PACKAGE_NAME
            searchManager.isSearchEngineRoleAvailable = true
        }

        eventually {
            val isAvailable = callWithShellPermissionIdentity {
                roleManager.isRoleAvailable(SEARCH_ENGINE_ROLE)
            }
            assertThat(isAvailable).isTrue()
            val holders = callWithShellPermissionIdentity {
                roleManager.getRoleHolders(SEARCH_ENGINE_ROLE)
            }
            assertThat(holders).containsExactly(UNQUALIFIED_APP_PACKAGE_NAME)
        }
    }

    @Ignore("b/537147402")
    @Test
    fun allowlistChanged_whenRoleHolderNotAllowlisted_revokesRoleHolder() {
        runShellCommandOrThrow(
            "cmd allowlist add-packages-with-metadata ${AllowlistManager.ALLOWLIST_ID_SEARCH_ENGINE} $APP_PACKAGE_NAME"
        )
        runShellCommandOrThrow(
            "cmd role add-role-holder --user $userId $SEARCH_ENGINE_ROLE $APP_PACKAGE_NAME"
        )
        eventually {
            val holders = callWithShellPermissionIdentity {
                roleManager.getRoleHolders(SEARCH_ENGINE_ROLE)
            }
            assertThat(holders).containsExactly(APP_PACKAGE_NAME)
        }

        runShellCommandOrThrow(
            "cmd allowlist clear-shell-allowlist ${AllowlistManager.ALLOWLIST_ID_SEARCH_ENGINE}"
        )
        eventually {
            val holders = callWithShellPermissionIdentity {
                roleManager.getRoleHolders(SEARCH_ENGINE_ROLE)
            }
            assertThat(holders).isEmpty()
        }
    }

    private fun installApps() {
        assertThat(
                runShellCommandOrThrow("pm install -r --user $userId $UNQUALIFIED_APP_APK_PATH")
                    .trim()
            )
            .isEqualTo("Success")
        assertThat(runShellCommandOrThrow("pm install -r --user $userId $APP_APK_PATH").trim())
            .isEqualTo("Success")
    }

    private fun uninstallApps() {
        assertThat(
                runShellCommandOrThrow("pm uninstall --user $userId $UNQUALIFIED_APP_PACKAGE_NAME")
                    .trim()
            )
            .isEqualTo("Success")
        assertThat(runShellCommandOrThrow("pm uninstall --user $userId $APP_PACKAGE_NAME").trim())
            .isEqualTo("Success")
    }

    companion object {
        private const val UNQUALIFIED_APP_APK_PATH =
            "/data/local/tmp/cts-role/CtsRoleTestAppClone.apk"
        private const val UNQUALIFIED_APP_PACKAGE_NAME = "android.app.role.cts.appClone"
        private const val APP_APK_PATH = "/data/local/tmp/cts-role/CtsRoleTestApp.apk"
        private const val APP_PACKAGE_NAME = "android.app.role.cts.app"
        private const val SEARCH_ENGINE_ROLE = RoleManager.ROLE_SEARCH_ENGINE
    }
}
