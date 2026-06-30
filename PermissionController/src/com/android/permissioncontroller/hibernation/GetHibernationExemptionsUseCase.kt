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

package com.android.permissioncontroller.hibernation

import android.os.UserHandle
import com.android.permissioncontroller.pm.data.model.v31.PackageInfoModel

/** Interface to determine which packages are exempt from the auto-revoke and hibernation job. */
interface GetHibernationExemptionsUseCase {
    /**
     * Filters the [unusedApps] and returns the subset of package names that are exempt from
     * auto-revoke and hibernation.
     *
     * @param user The user for whom to check exemptions.
     * @param unusedApps The list of candidate packages to check.
     * @param isAutomotive Whether the device is an automotive device.
     * @param isSystemExemptEnabled Whether system exemption is enabled.
     * @return A set of package names that are exempt.
     */
    suspend fun getExemptedPackages(
        user: UserHandle,
        unusedApps: List<PackageInfoModel>,
        isAutomotive: Boolean,
        isSystemExemptEnabled: Boolean,
    ): Set<String>

    /**
     * Determines the specific hibernation exemption reason code for a given package.
     *
     * @param packageName The name of the package to check.
     * @param user The user for whom to check exemptions.
     * @return The HibernationPolicy exemption code (e.g.
     *   PermissionControllerManager.HIBERNATION_ELIGIBILITY_EXEMPT_BY_SYSTEM,
     *   PermissionControllerManager.HIBERNATION_ELIGIBILITY_EXEMPT_BY_USER), or
     *   PermissionControllerManager.HIBERNATION_ELIGIBILITY_ELIGIBLE if not exempt.
     */
    suspend fun getExemptionReason(packageName: String, user: UserHandle): Int
}
