/*
 * Copyright (C) 2025 The Android Open Source Project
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
package com.android.permissioncontroller.appinteraction.ui.handheld

import android.content.Intent
import android.os.Bundle
import android.os.UserHandle
import android.view.View
import androidx.preference.Preference
import com.android.permissioncontroller.appinteraction.ui.InteractorListChildFragment
import com.android.settingslib.widget.SettingsBasePreferenceFragment
import com.android.settingslib.widget.TopIntroPreference
import com.android.settingslib.widget.ZeroStatePreference

/**
 * Handheld preference fragment for the list of app interaction interactors.
 *
 * Must be added as a child fragment and its parent fragment must implement [Parent].
 */
class InteractorListPreferenceFragment :
    SettingsBasePreferenceFragment(), InteractorListChildFragment.Parent {
    private lateinit var user: UserHandle

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        user = arguments!!.getParcelable(Intent.EXTRA_USER, UserHandle::class.java)!!
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        if (savedInstanceState == null) {
            val fragment = InteractorListChildFragment.newInstance(user)
            childFragmentManager.beginTransaction().add(fragment, null).commit()
        }
    }

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        // Preferences will be added by the child fragment later.
    }

    override fun createHeaderPreference(): Preference = TopIntroPreference(requireContext())

    override fun createEmptyStatePreference(): Preference =
        ZeroStatePreference(requireContext()).apply { isPersistent = false }

    override fun createPreference(): Preference =
        Preference(requireContext()).apply { isPersistent = false }

    override fun onPreferenceScreenChanged() {
        requireParent().onPreferenceScreenChanged()
    }

    private fun requireParent(): Parent {
        return requireParentFragment() as Parent
    }

    /** Interface that the parent fragment must implement. */
    interface Parent {
        /**
         * Callback when changes have been made to the {@link androidx.preference.PreferenceScreen}
         * of this {@link PreferenceFragmentCompat}.
         */
        fun onPreferenceScreenChanged()
    }

    companion object {
        /**
         * Create a new instance of this fragment.
         *
         * @return a new instance of this fragment
         */
        @JvmStatic
        fun newInstance(user: UserHandle): InteractorListPreferenceFragment {
            val arguments = Bundle().apply { putParcelable(Intent.EXTRA_USER, user) }
            return InteractorListPreferenceFragment().apply { setArguments(arguments) }
        }
    }
}
