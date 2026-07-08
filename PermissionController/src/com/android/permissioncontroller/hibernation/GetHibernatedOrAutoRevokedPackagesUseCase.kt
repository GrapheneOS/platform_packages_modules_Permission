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

/**
 * Use case for retrieving packages that are already hibernated or have auto-revoked permissions,
 * and are still "unused" based on usage stats.
 */
interface GetHibernatedOrAutoRevokedPackagesUseCase {
    /**
     * Retrieves the map of hibernated or auto-revoked packages that are still unused.
     *
     * @return A map associating each unused package (represented by a [Pair] of package name and
     *   [UserHandle]) to its set of auto-revoked permission groups. If a package is hibernated but
     *   has no auto-revoked permission groups, the set will be empty.
     */
    suspend operator fun invoke(): Map<Pair<String, UserHandle>, Set<String>>
}
