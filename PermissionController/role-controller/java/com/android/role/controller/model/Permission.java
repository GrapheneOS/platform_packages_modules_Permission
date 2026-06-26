/*
 * Copyright (C) 2021 The Android Open Source Project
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

package com.android.role.controller.model;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.PermissionInfo;
import android.os.UserHandle;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.android.role.controller.compat.BuildCompat;
import com.android.role.controller.util.PackageUtils;
import com.android.role.controller.util.UserUtils;

import java.util.Objects;
import java.util.function.Supplier;

/**
 * A permission to be granted or revoke by a {@link Role}.
 */
public class Permission {

    /**
     * The name of the permission.
     */
    @NonNull
    private final String mName;

    /**
     * The feature flag for this permission to be granted, or {@code null} if none.
     */
    @Nullable
    private final Supplier<Boolean> mFeatureFlag;

    /**
     * The minimum SDK version for this permission to be granted.
     */
    private final int mMinSdkVersionFull;

    /**
     * The minimum SDK version for this permission to be optionally granted (when it is grantable).
     */
    private final int mOptionalMinSdkVersionFull;

    /**
     * The maximum target SDK version for this permission to be granted, or {@code null} if none.
     */
    @Nullable
    private final Integer mMaxTargetSdkVersion;

    public Permission(@NonNull String name, @Nullable Supplier<Boolean> featureFlag,
            int minSdkVersionFull, int optionalMinSdkVersionFull,
            @Nullable Integer maxTargetSdkVersion) {
        mName = name;
        mFeatureFlag = featureFlag;
        mMinSdkVersionFull = minSdkVersionFull;
        mOptionalMinSdkVersionFull = optionalMinSdkVersionFull;
        mMaxTargetSdkVersion = maxTargetSdkVersion;
    }

    @NonNull
    public String getName() {
        return mName;
    }

    @Nullable
    public Supplier<Boolean> getFeatureFlag() {
        return mFeatureFlag;
    }

    public int getMinSdkVersionFull() {
        return mMinSdkVersionFull;
    }

    public int getOptionalMinSdkVersionFull() {
        return mOptionalMinSdkVersionFull;
    }

    @Nullable
    public Integer getMaxTargetSdkVersion() {
        return mMaxTargetSdkVersion;
    }

    /**
     * Check whether this permission is available by feature flag and SDK version.
     *
     * @param user the user to check for
     * @param context the {@code Context} to retrieve system services
     *
     * @return whether this permission is available by feature flag and SDK version
     */
    @VisibleForTesting
    public boolean isAvailableByFeatureFlagAndSdkVersion(@NonNull UserHandle user,
            @NonNull Context context) {
        if (mFeatureFlag != null && !mFeatureFlag.get()) {
            return false;
        }
        if (BuildCompat.SDK_INT_FULL >= mMinSdkVersionFull) {
            return true;
        }
        if (BuildCompat.SDK_INT_FULL >= mOptionalMinSdkVersionFull) {
            Context userContext = UserUtils.getUserContext(context, user);
            PackageManager userPackageManager = userContext.getPackageManager();
            PermissionInfo permissionInfo;
            try {
                permissionInfo = userPackageManager.getPermissionInfo(mName, 0);
            } catch (PackageManager.NameNotFoundException e) {
                return false;
            }
            return permissionInfo.getProtection() == PermissionInfo.PROTECTION_DANGEROUS
                    || (permissionInfo.getProtectionFlags() & PermissionInfo.PROTECTION_FLAG_ROLE)
                            == PermissionInfo.PROTECTION_FLAG_ROLE
                    || (permissionInfo.getProtectionFlags() & PermissionInfo.PROTECTION_FLAG_APPOP)
                            == PermissionInfo.PROTECTION_FLAG_APPOP;
        }
        return false;
    }

    /**
     * Check whether this permission is available for an application.
     *
     * @param packageName the package name of the application
     * @param user the user of the application
     * @param context the {@code Context} to retrieve system services
     *
     * @return whether this permission is available for the application
     */
    public boolean isAvailableAsUser(@NonNull String packageName, @NonNull UserHandle user,
            @NonNull Context context) {
        if (!isAvailableByFeatureFlagAndSdkVersion(user, context)) {
            return false;
        }
        if (mMaxTargetSdkVersion == null) {
            return true;
        }
        ApplicationInfo applicationInfo = PackageUtils.getApplicationInfoAsUser(packageName, user,
                context);
        if (applicationInfo == null) {
            return false;
        }
        return applicationInfo.targetSdkVersion <= mMaxTargetSdkVersion;
    }

    /**
     * Return a new permission with the specified SDK versions, or this permission if it already has
     * the same SDK versions.
     *
     * @param minSdkVersion the minimum SDK version
     * @param optionalMinSdkVersion the optional minimum SDK version
     * @return a permission with the specified SDK versions
     */
    @NonNull
    public Permission withFeatureFlagAndSdkVersions(@Nullable Supplier<Boolean> featureFlag,
            int minSdkVersionFull, int optionalMinSdkVersionFull,
            @Nullable Integer maxTargetSdkVersion) {
        if (mFeatureFlag == featureFlag && mMinSdkVersionFull == minSdkVersionFull
                && mOptionalMinSdkVersionFull == optionalMinSdkVersionFull
                && Objects.equals(mMaxTargetSdkVersion, maxTargetSdkVersion)) {
            return this;
        }
        return new Permission(mName, featureFlag, minSdkVersionFull, optionalMinSdkVersionFull,
                maxTargetSdkVersion);
    }

    @Override
    public String toString() {
        return "Permission{"
                + "mName='" + mName + '\''
                + ", mFeatureFlag=" + mFeatureFlag
                + ", mMinSdkVersionFull=" + mMinSdkVersionFull
                + ", mOptionalMinSdkVersionFull=" + mOptionalMinSdkVersionFull
                + ", mMaxTargetSdkVersion=" + mMaxTargetSdkVersion
                + '}';
    }

    @Override
    public boolean equals(Object object) {
        if (this == object) {
            return true;
        }
        if (object == null || getClass() != object.getClass()) {
            return false;
        }
        Permission that = (Permission) object;
        return mMinSdkVersionFull == that.mMinSdkVersionFull
                && mOptionalMinSdkVersionFull == that.mOptionalMinSdkVersionFull
                && Objects.equals(mName, that.mName)
                && Objects.equals(mFeatureFlag, that.mFeatureFlag)
                && Objects.equals(mMaxTargetSdkVersion, that.mMaxTargetSdkVersion);
    }

    @Override
    public int hashCode() {
        return Objects.hash(mName, mFeatureFlag, mMinSdkVersionFull, mOptionalMinSdkVersionFull,
                mMaxTargetSdkVersion);
    }
}
