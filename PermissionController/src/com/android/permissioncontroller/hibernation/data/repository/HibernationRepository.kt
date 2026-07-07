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

package com.android.permissioncontroller.hibernation.data.repository

import android.os.UserHandle

/** Repository that abstracts data operations for App Hibernation. */
interface HibernationRepository {
    /** Returns the set of packages currently hibernated for the given [user]. */
    suspend fun getHibernatingPackages(user: UserHandle): Set<String>

    /** Returns whether the package is hibernating for the given [user]. */
    suspend fun isHibernatingForUser(packageName: String, user: UserHandle): Boolean

    /** Sets the hibernation state of the package for the given [user]. */
    suspend fun setHibernatingForUser(packageName: String, user: UserHandle, isHibernating: Boolean)

    /** Returns whether the package is hibernating globally. */
    suspend fun isHibernatingGlobally(packageName: String): Boolean

    /** Sets the global hibernation state of the package. */
    suspend fun setHibernatingGlobally(packageName: String, isHibernating: Boolean)
}
