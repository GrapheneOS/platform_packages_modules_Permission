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

package com.android.permissioncontroller.role.ui.behavior.v37r2;

import android.app.SearchManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.UserHandle;
import android.provider.Settings;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.android.permissioncontroller.role.ui.behavior.RoleUiBehavior;
import com.android.role.controller.model.Role;
import com.android.role.controller.util.UserUtils;

import java.util.List;

/**
 * Class for UI behavior of the search engine role.
 *
 * <p>Implements the blocking experience: while the user is still required to complete the search
 * provider choice screen, opening the default search engine app screen redirects to the choice
 * screen instead of showing the list of search providers.
 */
public class SearchEngineRoleUiBehavior implements RoleUiBehavior {

    private static final String LOG_TAG = SearchEngineRoleUiBehavior.class.getSimpleName();

    /**
     * Value of {@code android.provider.Settings.Secure.SEARCH_ENGINE_CHOICE_SCREEN_BLOCK_ENABLED}.
     */
    private static final String SEARCH_ENGINE_CHOICE_SCREEN_BLOCK_ENABLED =
            "search_engine_choice_screen_block_enabled";

    /**
     * Value of {@code android.app.SearchManager.INTENT_ACTION_CHOICE_SCREEN}.
     */
    private static final String INTENT_ACTION_CHOICE_SCREEN = "android.search.action.CHOICE_SCREEN";

    @Nullable
    @Override
    public Intent getManageIntentAsUser(@NonNull Role role, @NonNull UserHandle user,
            @NonNull Context context) {
        Context userContext = UserUtils.getUserContext(context, user);
        SearchManager userSearchManager = userContext.getSystemService(SearchManager.class);

        // SearchEngineSettingsActivity may call this method even if the role isn't available.
        if (!userSearchManager.isSearchEngineRoleAvailable()) {
            return null;
        }

        if (Settings.Secure.getInt(userContext.getContentResolver(),
                SEARCH_ENGINE_CHOICE_SCREEN_BLOCK_ENABLED, 0) != 1) {
            return null;
        }

        // Resolve the handler for the choice screen, using the highest priority preinstalled system
        // handler.
        PackageManager userPackageManager = userContext.getPackageManager();
        List<ResolveInfo> resolveInfos = userPackageManager.queryIntentActivities(
                new Intent(INTENT_ACTION_CHOICE_SCREEN),
                PackageManager.MATCH_DEFAULT_ONLY | PackageManager.MATCH_SYSTEM_ONLY);

        if (resolveInfos.isEmpty()) {
            Log.w(LOG_TAG, "No system handler for " + INTENT_ACTION_CHOICE_SCREEN
                    + ", skipping the choice screen redirect");
            return null;
        }

        ActivityInfo activityInfo = resolveInfos.getFirst().activityInfo;
        if (resolveInfos.size() > 1) {
            Log.i(LOG_TAG,
                    "Multiple system handlers for " + INTENT_ACTION_CHOICE_SCREEN
                            + ", using " + activityInfo.packageName);
        }
        ComponentName componentName = new ComponentName(activityInfo.packageName,
                activityInfo.name);

        return new Intent(INTENT_ACTION_CHOICE_SCREEN).setComponent(componentName);
    }
}
