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

package com.android.role.controller.compat;

import android.os.Build;

/**
 * Helper for accessing features in {@link Build}.
 */
public class BuildCompat {

    /**
     * @see Build.VERSION_CODES_FULL#SDK_INT_MULTIPLIER
     */
    private static final int SDK_INT_MULTIPLIER =
            Build.VERSION_CODES_FULL.BASE / Build.VERSION_CODES.BASE;

    /**
     * @see Build.VERSION#SDK_INT_FULL
     */
    public static final int SDK_INT_FULL = Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA
            ? Build.VERSION.SDK_INT_FULL
            : Build.VERSION.SDK_INT * SDK_INT_MULTIPLIER;

    private BuildCompat() {}

    /**
     * Get the full SDK version from its major and minor SDK versions.
     *
     * @param majorSdkVersion the major SDK version
     * @param minorSdkVersion the minor SDK version
     *
     * @return the full SDK version
     */
    public static int getFullSdkVersion(int majorSdkVersion, int minorSdkVersion) {
        return majorSdkVersion * SDK_INT_MULTIPLIER + minorSdkVersion;
    }

    /**
     * @see Build#getMajorSdkVersion(int)
     */
    public static int getMajorSdkVersion(int sdkIntFull) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
            return Build.getMajorSdkVersion(sdkIntFull);
        } else {
            return sdkIntFull / SDK_INT_MULTIPLIER;
        }
    }
}
