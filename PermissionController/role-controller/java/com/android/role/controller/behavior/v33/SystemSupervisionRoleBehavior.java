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

package com.android.role.controller.behavior.v33;

import android.app.NotificationManager;
import android.app.NotificationManager;
import android.app.supervision.SupervisionManager;
import android.app.supervision.flags.Flags;
import android.app.supervision.flags.Flags;
import android.content.Context;
import android.os.Build;
import android.os.UserHandle;
import android.os.UserHandle;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;

import com.android.role.controller.compat.BuildCompat;
import com.android.role.controller.model.Role;
import com.android.role.controller.model.RoleBehavior;
import com.android.role.controller.util.UserUtils;
import com.android.role.controller.util.UserUtils;

/**
 * Class for behavior of the system supervision role.
*/
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
public class SystemSupervisionRoleBehavior implements RoleBehavior {

    @Override
    public void grantAsUser(@NonNull Role role, @NonNull String packageName, boolean overrideUser,
            @NonNull UserHandle user, @NonNull Context context) {
        if (!Flags.enableSupervisionPackageUsageApis()) {
            return;
        }
        Context userContext = UserUtils.getUserContext(context, user);
        NotificationManager userNotificationManager =
                userContext.getSystemService(NotificationManager.class);
        userNotificationManager.setNotificationPolicyAccessGranted(packageName, true);
    }

    @Override
    public void revokeAsUser(@NonNull Role role, @NonNull String packageName,
            @NonNull UserHandle user, @NonNull Context context) {
        if (!Flags.enableSupervisionPackageUsageApis()) {
            return;
        }
        Context userContext = UserUtils.getUserContext(context, user);
        NotificationManager userNotificationManager =
                userContext.getSystemService(NotificationManager.class);
        userNotificationManager.setNotificationPolicyAccessGranted(packageName, false);
    }

    @Override
    @Nullable
    public Boolean shouldAllowBypassingQualification(@NonNull Role role, @NonNull Context context) {
        if (BuildCompat.SDK_INT_FULL < Build.VERSION_CODES_FULL.BAKLAVA_1) {
            return false;
        }

        SupervisionManager supervisionManager = context.getSystemService(SupervisionManager.class);
        return supervisionManager.shouldAllowBypassingSupervisionRoleQualification();
    }
}
