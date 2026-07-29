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

package com.android.role.controller.behavior.v37r2;

import android.app.contentsafety.ContentSafetyManager;
import android.app.contentsafety.flags.Flags;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.os.UserHandle;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.android.role.controller.model.Role;
import com.android.role.controller.model.RoleBehavior;
import com.android.role.controller.util.PackageUtils;
import com.android.role.controller.util.ResourceUtils;
import com.android.role.controller.util.SignedPackage;
import com.android.role.controller.util.SignedPackageUtils;

import java.util.List;

/**
 * Class for behavior of the content safety role.
 */
public class ContentSafetyRoleBehavior implements RoleBehavior {

    private static final String LOG_TAG = ContentSafetyRoleBehavior.class.getSimpleName();

    /**
     * This config is temporary and intentionally not exposed as a system API and must be
     * accessed by name.
     */
    private static final String CONFIG_ALLOWED_CONTENT_SAFETY_PACKAGES =
            "config_allowedContentSafetyPackages";

    @Nullable
    @Override
    public Boolean isPackageQualifiedAsUser(@NonNull Role role, @NonNull String packageName,
            @NonNull UserHandle user, @NonNull Context context) {
        return isAllowedPackage(packageName, user, context);
    }

    @Override
    @Nullable
    public Boolean shouldAllowBypassingQualification(@NonNull Role role, @NonNull Context context) {
        if (!Flags.contentRestrictionApi()) {
            return false;
        }

        ContentSafetyManager contentSafetyManager =
                context.getSystemService(ContentSafetyManager.class);
        return contentSafetyManager.shouldAllowBypassingContentSafetyRoleQualification();
    }

    private boolean isAllowedPackage(@NonNull String packageName, @NonNull UserHandle user,
            @NonNull Context context) {
        ApplicationInfo applicationInfo =
                PackageUtils.getApplicationInfoAsUser(packageName, user, context);
        if (applicationInfo == null) {
            return false;
        }

        String config = ResourceUtils.getSystemResourcesString(
                context, CONFIG_ALLOWED_CONTENT_SAFETY_PACKAGES);
        if (config == null) {
            Log.w(LOG_TAG, "Cannot get resource: " + CONFIG_ALLOWED_CONTENT_SAFETY_PACKAGES);
            return false;
        }

        List<SignedPackage> signedPackages = SignedPackage.parseList(config);
        return SignedPackageUtils.matchesAny(applicationInfo, signedPackages, context);
    }
}
