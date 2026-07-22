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

import android.app.SearchManager;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.pm.SignedPackage;
import android.os.Bundle;
import android.os.UserHandle;
import android.os.allowlist.AllowlistManager;
import android.os.allowlist.AllowlistRequest;
import android.os.allowlist.AllowlistResponse;
import android.util.ArraySet;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresFlag;

import com.android.role.controller.model.Role;
import com.android.role.controller.model.RoleBehavior;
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
        // Search Engine role doesn't support Wear
        if (context.getPackageManager().hasSystemFeature(PackageManager.FEATURE_WATCH)) {
            return false;
        }

        if (UserUtils.isProfile(user, context)) {
            return false;
        }

        Context userContext = UserUtils.getUserContext(context, user);
        SearchManager userSearchManager = userContext.getSystemService(SearchManager.class);
        return userSearchManager.isSearchEngineRoleAvailable();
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
        List<SignedPackage> allowlistedPackages = getAllowlistedPackages(filterPackageName,
                userContext, user);

        // A qualified search provider needs to have a search box widget
        int allowlistedPackagesSize = allowlistedPackages.size();
        for (int i = 0; i < allowlistedPackagesSize; i++) {
            SignedPackage signedPackage = allowlistedPackages.get(i);
            String packageName = signedPackage.getPackageName();
            if (hasSearchBoxWidget(packageName, user, context)) {
                qualifyingPackages.add(packageName);
            }
        }

        return qualifyingPackages;
    }

    @NonNull
    private List<SignedPackage> getAllowlistedPackages(@Nullable String filterPackage,
            @NonNull Context userContext, @NonNull UserHandle user) {
        Bundle requestData = new Bundle();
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
                return Collections.emptyList();
            }
            Bundle responseData = response.getData();
            List<SignedPackage> allowedPackages = responseData.getParcelableArrayList(
                    AllowlistManager.RESPONSE_KEY_ALLOWED_PACKAGES, SignedPackage.class);
            if (allowedPackages == null) {
                Log.w(LOG_TAG, "Response is missing key ALLOWED_PACKAGES");
                return Collections.emptyList();
            }

            return allowedPackages;
        } catch (InterruptedException | ExecutionException | TimeoutException e) {
            Log.e(LOG_TAG, "Failed to query allowlist", e);
            return Collections.emptyList();
        }
    }

    private boolean hasSearchBoxWidget(@NonNull String packageName, @NonNull UserHandle user,
            @NonNull Context context) {
        AppWidgetManager appWidgetManager = context.getSystemService(AppWidgetManager.class);
        List<AppWidgetProviderInfo> providers =
                appWidgetManager.getInstalledProvidersForPackage(packageName, user);

        int providerSize = providers.size();
        for (int i = 0; i < providerSize; i++) {
            AppWidgetProviderInfo provider = providers.get(i);
            if ((provider.widgetCategory & AppWidgetProviderInfo.WIDGET_CATEGORY_SEARCHBOX) != 0) {
                return true;
            }
        }
        return false;
    }
}
