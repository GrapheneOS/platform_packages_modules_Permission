/*
 * Copyright (C) 2019 The Android Open Source Project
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

package com.android.permissioncontroller.role.ui.handheld;

import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.os.UserHandle;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.preference.Preference;
import androidx.preference.SwitchPreferenceCompat;
import androidx.preference.TwoStatePreference;

import com.android.permissioncontroller.R;
import com.android.permissioncontroller.role.ui.DefaultAppActivity;
import com.android.permissioncontroller.role.ui.DefaultAppChildFragment;
import com.android.permissioncontroller.role.ui.RoleApplicationPreference;
import com.android.role.controller.compat.BuildCompat;
import com.android.settingslib.widget.SettingsBasePreferenceFragment;
import com.android.settingslib.widget.ZeroStatePreference;

/**
 * Handheld preference fragment for a default app.
 * <p>
 * Must be added as a child fragment and its parent fragment must implement {@link Parent}.
 */
public class HandheldDefaultAppPreferenceFragment extends SettingsBasePreferenceFragment
        implements DefaultAppChildFragment.Parent {

    @NonNull
    private String mRoleName;
    @NonNull
    private UserHandle mUser;
    @Nullable
    private String mRequestingPackageName;

    /**
     * Create a new instance of this fragment.
     *
     * @param roleName the name of the role for the default app
     * @param user the user for the default app
     *
     * @return a new instance of this fragment
     */
    @NonNull
    public static HandheldDefaultAppPreferenceFragment newInstance(@NonNull String roleName,
            @NonNull UserHandle user) {
        return newInstance(roleName, user, null);
    }

    /**
     * Create a new instance of this fragment.
     *
     * @param roleName the name of the role for the default app
     * @param user the user for the default app
     * @param requestingPackageName the package name of the application requesting the role
     *
     * @return a new instance of this fragment
     */
    @NonNull
    public static HandheldDefaultAppPreferenceFragment newInstance(@NonNull String roleName,
            @NonNull UserHandle user, @Nullable String requestingPackageName) {
        HandheldDefaultAppPreferenceFragment fragment = new HandheldDefaultAppPreferenceFragment();
        Bundle arguments = new Bundle();
        arguments.putString(Intent.EXTRA_ROLE_NAME, roleName);
        arguments.putParcelable(Intent.EXTRA_USER, user);
        if (requestingPackageName != null) {
            arguments.putString(DefaultAppActivity.EXTRA_REQUESTING_PACKAGE_NAME,
                    requestingPackageName);
        }
        fragment.setArguments(arguments);
        return fragment;
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        Bundle arguments = getArguments();
        mRoleName = arguments.getString(Intent.EXTRA_ROLE_NAME);
        mUser = arguments.getParcelable(Intent.EXTRA_USER);
        mRequestingPackageName = arguments.getString(
                DefaultAppActivity.EXTRA_REQUESTING_PACKAGE_NAME);
    }

    @Override
    public void onActivityCreated(@Nullable Bundle savedInstanceState) {
        super.onActivityCreated(savedInstanceState);

        if (savedInstanceState == null) {
            DefaultAppChildFragment fragment = DefaultAppChildFragment.newInstance(mRoleName,
                    mUser, mRequestingPackageName);
            getChildFragmentManager().beginTransaction()
                    .add(fragment, null)
                    .commit();
        }
    }

    @Override
    public void onCreatePreferences(@Nullable Bundle savedInstanceState, @Nullable String rootKey) {
        // Preferences will be added by the child fragment later.
    }

    @Override
    protected final boolean isPreferenceSpacingEnabled() {
        return BuildCompat.SDK_INT_FULL < Build.VERSION_CODES_FULL.CINNAMON_BUN_2
                || getResources().getBoolean(
                        R.bool.config_usePreferenceSpacingInDefaultAppSettings);
    }

    @Override
    public void setTitle(@NonNull CharSequence title) {
        requireParent().setTitle(title);
    }

    @NonNull
    @Override
    public Preference createEmptyPreference() {
        ZeroStatePreference preference = new ZeroStatePreference(requireContext());
        preference.setIcon(R.drawable.ic_apps_24dp);
        preference.setSelectable(false);
        preference.setScreenCentering(true);
        return preference;
    }

    @NonNull
    @Override
    public RoleApplicationPreference createApplicationPreference() {
        return new HandheldRadioPreference(requireContext());
    }

    @NonNull
    @Override
    public Preference createDescriptionPreference(boolean isFooter) {
        return new HandheldDescriptionPreference(requireContext(), isFooter);
    }

    @NonNull
    @Override
    public TwoStatePreference createTwoStatePreference() {
        return new SwitchPreferenceCompat(requireContext());
    }

    @Override
    public void onPreferenceScreenChanged() {
        requireParent().onPreferenceScreenChanged();
    }

    @NonNull
    private Parent requireParent() {
        //noinspection unchecked
        return (Parent) requireParentFragment();
    }

    /**
     * Interface that the parent fragment must implement.
     */
    public interface Parent {

        /**
         * Set the title of the current settings page.
         *
         * @param title the title of the current settings page
         */
        void setTitle(@NonNull CharSequence title);

        /**
         * Callback when changes have been made to the {@link androidx.preference.PreferenceScreen}
         * of this {@link PreferenceFragmentCompat}.
         */
        void onPreferenceScreenChanged();
    }
}
