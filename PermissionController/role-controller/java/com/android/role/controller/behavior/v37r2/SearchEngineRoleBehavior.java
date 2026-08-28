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

import static android.appwidget.AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL;

import android.annotation.SuppressLint;
import android.app.SearchManager;
import android.app.role.RoleManager;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.pm.SignedPackage;
import android.content.pm.SignedPackageWithMetadata;
import android.os.Bundle;
import android.os.UserHandle;
import android.os.allowlist.AllowlistManager;
import android.os.allowlist.AllowlistRequest;
import android.os.allowlist.AllowlistResponse;
import android.text.TextUtils;
import android.util.ArraySet;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresFlag;

import com.android.role.controller.model.Role;
import com.android.role.controller.model.RoleBehavior;
import com.android.role.controller.util.CollectionUtils;
import com.android.role.controller.util.UserUtils;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Class for behavior of the search engine role.
 */
@RequiresFlag(android.permission.flags.Flags.FLAG_SEARCH_ENGINE_ROLE_ENABLED)
public class SearchEngineRoleBehavior implements RoleBehavior {
    private static final String LOG_TAG = "SearchRoleBehavior";

    @Override
    public boolean isAvailableAsUser(@NonNull Role role, @NonNull UserHandle user,
            @NonNull Context context) {
        // Search Engine role doesn't support Automotive or Wear
        PackageManager packageManager = context.getPackageManager();
        if (packageManager.hasSystemFeature(PackageManager.FEATURE_AUTOMOTIVE)
                || packageManager.hasSystemFeature(PackageManager.FEATURE_WATCH)) {
            return false;
        }

        if (UserUtils.isProfile(user, context)) {
            return false;
        }

        Context userContext = UserUtils.getUserContext(context, user);
        SearchManager userSearchManager = userContext.getSystemService(SearchManager.class);
        return userSearchManager.isSearchEngineRoleAvailable();
    }

    // Return the user setup role holder if it's set as part of migration - it won't be set when
    // role is set as available out of the migration flow.
    @Nullable
    @Override
    public List<String> getDefaultHoldersAsUser(@NonNull Role role, @NonNull UserHandle user,
            @NonNull Context context) {
        Context userContext = UserUtils.getUserContext(context, user);
        SearchManager userSearchManager = userContext.getSystemService(SearchManager.class);
        String userSetupRoleHolder = userSearchManager.getUserSetupSearchEngineRoleHolder();
        if (!TextUtils.isEmpty(userSetupRoleHolder)) {
            return Collections.singletonList(userSetupRoleHolder);
        }
        // Role will use the config default from roles.xml when we return null.
        return null;
    }

    @Nullable
    @Override
    public List<String> getQualifyingPackagesAsUser(@NonNull Role role, @NonNull UserHandle user,
            @NonNull Context context) {
        return new ArrayList<>(getQualifyingPackagesInternal(null, user, context));
    }

    @Override
    public Boolean isPackageQualifiedAsUser(@NonNull Role role, @NonNull String packageName,
            @NonNull UserHandle user, @NonNull Context context) {
        return !getQualifyingPackagesInternal(packageName, user, context).isEmpty();
    }

    @NonNull
    private ArraySet<String> getQualifyingPackagesInternal(@Nullable String filterPackageName,
            @NonNull UserHandle user, @NonNull Context context) {
        ArraySet<String> qualifyingPackages = new ArraySet<>();
        Context userContext = UserUtils.getUserContext(context, user);

        // Get the default search engine set during setup wizard. It's always qualified as the role
        // holder.
        SearchManager userSearchManager = userContext.getSystemService(SearchManager.class);
        String userSetupSearchEngineRoleHolder =
                userSearchManager.getUserSetupSearchEngineRoleHolder();
        if (userSetupSearchEngineRoleHolder != null
                && (filterPackageName == null || Objects.equals(userSetupSearchEngineRoleHolder,
                filterPackageName))) {
            qualifyingPackages.add(userSetupSearchEngineRoleHolder);
            if (filterPackageName != null) {
                return qualifyingPackages;
            }
        }

        // Get allowlisted packages.
        List<SignedPackageWithMetadata> allowlistedPackages = getAllowlistedPackages(
                filterPackageName, userContext, user);
        if (allowlistedPackages == null) {
            // When querying allowlist fails, fallback to the current role holder (if any)
            RoleManager userRoleManager = userContext.getSystemService(RoleManager.class);
            String currentPackageName = CollectionUtils.firstOrNull(userRoleManager.getRoleHolders(
                    RoleManager.ROLE_SEARCH_ENGINE));
            if (currentPackageName != null) {
                if (filterPackageName == null
                        || Objects.equals(currentPackageName, filterPackageName)) {
                    qualifyingPackages.add(currentPackageName);
                }
            }

            return qualifyingPackages;
        }

        // A qualified search provider needs to have a search box widget
        int allowlistedPackagesSize = allowlistedPackages.size();
        for (int i = 0; i < allowlistedPackagesSize; i++) {
            SignedPackageWithMetadata signedPackageWithMetadata = allowlistedPackages.get(i);
            String packageName = signedPackageWithMetadata.getSignedPackage().getPackageName();
            if (hasQualifyingAppWidget(packageName, user, context)) {
                qualifyingPackages.add(packageName);
            } else {
                Log.i(LOG_TAG, packageName + " not qualified for "
                        + RoleManager.ROLE_SEARCH_ENGINE + " due to missing qualifying app widget");
            }
        }

        return qualifyingPackages;
    }

    @SuppressLint("NewApi")
    @Nullable
    private List<SignedPackageWithMetadata> getAllowlistedPackages(@Nullable String filterPackage,
            @NonNull Context userContext, @NonNull UserHandle user) {
        Bundle requestData = new Bundle();
        requestData.get(AllowlistManager.REQUEST_KEY_USER);
        requestData.putBoolean(AllowlistManager.REQUEST_KEY_INSTALLED_PACKAGES_ONLY, true);
        requestData.putParcelable(AllowlistManager.REQUEST_KEY_USER, user);

        if (filterPackage != null) {
            ArrayList<SignedPackage> filterPackages = new ArrayList<>();
            filterPackages.add(new SignedPackage(filterPackage, null));
            requestData.putParcelableArrayList(
                    AllowlistManager.REQUEST_KEY_FILTER_PACKAGES, filterPackages);
        }

        AllowlistRequest request = new AllowlistRequest(AllowlistManager.ALLOWLIST_ID_SEARCH_ENGINE,
                requestData);
        CompletableFuture<AllowlistResponse> future = new CompletableFuture<>();
        AllowlistManager userAllowlistManager = userContext.getSystemService(
                AllowlistManager.class);
        userAllowlistManager.queryAllowlist(request, Runnable::run, future::complete);

        try {
            AllowlistResponse response = future.get(5, TimeUnit.SECONDS);
            if (response.getStatus() != AllowlistManager.RESPONSE_STATUS_SUCCESS) {
                Log.w(LOG_TAG, "Failed to query allowlist. response=" + response.getStatus());
                return null;
            }
            Bundle responseData = response.getData();
            List<SignedPackageWithMetadata> allowedPackages = responseData.getParcelableArrayList(
                    AllowlistManager.RESPONSE_KEY_ALLOWED_PACKAGES_WITH_METADATA,
                    SignedPackageWithMetadata.class);
            if (allowedPackages == null) {
                Log.w(LOG_TAG, "Response is missing key ALLOWED_PACKAGES_WITH_METADATA");
                return null;
            }

            return allowedPackages;
        } catch (InterruptedException | ExecutionException | TimeoutException e) {
            Log.e(LOG_TAG, "Failed to query allowlist", e);
            return null;
        }
    }

    // A package is qualified if it has a widget with category WIDGET_CATEGORY_SEARCHBOX or
    // allow Launchers to add the widget directly without first asking the user
    private boolean hasQualifyingAppWidget(@NonNull String packageName, @NonNull UserHandle user,
            @NonNull Context context) {
        AppWidgetManager appWidgetManager = context.getSystemService(AppWidgetManager.class);
        List<AppWidgetProviderInfo> providers =
                appWidgetManager.getInstalledProvidersForPackage(packageName, user);

        int providerSize = providers.size();
        for (int i = 0; i < providerSize; i++) {
            AppWidgetProviderInfo provider = providers.get(i);
            if (provider.configure == null
                    || (provider.widgetFeatures & WIDGET_FEATURE_CONFIGURATION_OPTIONAL) != 0) {
                return true;
            }
            if ((provider.widgetCategory & AppWidgetProviderInfo.WIDGET_CATEGORY_SEARCHBOX) != 0) {
                return true;
            }
        }
        return false;
    }
}
