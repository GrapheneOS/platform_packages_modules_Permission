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
import androidx.preference.PreferenceFragmentCompat
import com.android.permissioncontroller.common.ui.handheld.SettingsFragment

/** Fragment for the app interaction interactor list. */
class TargetAccessFragment : SettingsFragment(), TargetAccessPreferenceFragment.Parent {
    private lateinit var targetPackageName: String
    private lateinit var user: UserHandle

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        targetPackageName = arguments!!.getString(Intent.EXTRA_PACKAGE_NAME)!!
        user = arguments!!.getParcelable(Intent.EXTRA_USER, UserHandle::class.java)!!
    }

    override fun onCreatePreferenceFragment(): PreferenceFragmentCompat {
        return TargetAccessPreferenceFragment.newInstance(targetPackageName, user)
    }

    companion object {
        /**
         * Create a new instance of this fragment.
         *
         * @param targetPackageName target package to modify access for
         * @return a new instance of this fragment
         */
        @JvmStatic
        fun newInstance(targetPackageName: String, user: UserHandle): TargetAccessFragment {
            val arguments =
                Bundle().apply {
                    putString(Intent.EXTRA_PACKAGE_NAME, targetPackageName)
                    putParcelable(Intent.EXTRA_USER, user)
                }
            return TargetAccessFragment().apply { setArguments(arguments) }
        }
    }
}
