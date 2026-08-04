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
package android.permissionui.cts

import android.content.Context
import android.content.pm.PackageManager
import android.permissionui.cts.BasePermissionTest.Companion.APK_DIRECTORY
import com.android.compatibility.common.util.SystemUtil.runShellCommand
import java.security.MessageDigest
import java.util.HexFormat

/** Common test utilities for App Interaction CTS tests. */
object AppInteractionTestUtils {
    const val INTERACTOR_APP_APK_PATH = "$APK_DIRECTORY/CtsAgentApp.apk"
    const val TARGET_APP_APK_PATH = "$APK_DIRECTORY/CtsTargetApp.apk"
    const val INTERACTOR_APP_PACKAGE_NAME = "android.permissionui.cts.appfunctions.agent"
    const val TARGET_APP_PACKAGE_NAME = "android.permissionui.cts.appfunctions.target"
    const val INTERACTOR_APP_LABEL = "CtsAgentApp"
    const val TARGET_APP_LABEL = "CtsTargetApp"

    /**
     * Obtains the SHA-256 certificate digest for a given package and configures the system shell
     * allowlist to correctly map the interactor and target applications.
     */
    fun allowlistAppInteraction(
        context: Context,
        interactorPackageName: String,
        targetPackageName: String,
    ) {
        runShellCommand("cmd allowlist clear-shell-allowlist")
        runShellCommand("cmd app_function set-temporary-caller $interactorPackageName")

        val interactorCert = getCertificateDigest(context, interactorPackageName)
        val targetCert = getCertificateDigest(context, targetPackageName)

        runShellCommand(
            "cmd allowlist add-package-multimap 1 $interactorPackageName:$interactorCert " +
                "$targetPackageName:$targetCert"
        )
    }

    /** Clears the configured allowlist properties. */
    fun clearAppInteractionAllowlist() {
        runShellCommand("cmd allowlist clear-shell-allowlist")
        runShellCommand("cmd app_function clear-temporary-caller")
    }

    private fun getCertificateDigest(context: Context, packageName: String): String {
        val packageInfo =
            context.packageManager.getPackageInfo(
                packageName,
                PackageManager.GET_SIGNING_CERTIFICATES,
            )
        val certificates =
            packageInfo.signingInfo?.signingCertificateHistory
                ?: throw IllegalStateException("Failed to get signing certificate history")
        val digest = MessageDigest.getInstance("SHA-256").digest(certificates.first().toByteArray())
        return HexFormat.of().withUpperCase().formatHex(digest)
    }
}
