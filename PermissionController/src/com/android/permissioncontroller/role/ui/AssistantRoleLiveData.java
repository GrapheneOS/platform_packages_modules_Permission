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

package com.android.permissioncontroller.role.ui;

import android.app.AppOpsManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.os.Build;
import android.os.UserHandle;
import android.annotation.SuppressLint;
import android.service.personalcontext.Flags;
import android.service.personalcontext.PersonalContextManager;
import android.service.personalcontext.UnderstanderSettings;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.android.permissioncontroller.role.utils.UserUtils;
import com.android.role.controller.compat.BuildCompat;
import com.android.role.controller.model.Role;

import java.util.Objects;

/**
 * A {@link RoleLiveData} that fills in the {@link RoleApplicationItem} isReadScreenContextEnabled
 * value using {@link AppOpsManager#OPSTR_READ_SCREEN_CONTEXT} mode.
 */
public class AssistantRoleLiveData extends RoleLiveData
        implements AppOpsManager.OnOpChangedListener {

    @NonNull
    private final AppOpsManager mAppOpsManager;
    @Nullable
    private final PersonalContextManager mPersonalContextManager;
    @Nullable
    private final PersonalContextManager.UnderstanderCallback mUnderstanderCallback;
    @Nullable
    private final UnderstanderSettings mUnderstanderSettings;

    // TODO(b/534541167): Remove when SDK check is updated to CINNAMON_BUN_2
    @SuppressLint("NewApi")
    public AssistantRoleLiveData(@NonNull Role role, @NonNull UserHandle user,
            @NonNull Context context) {
        super(role, user, context);
        mAppOpsManager = context.getSystemService(AppOpsManager.class);
        if (Flags.allowUnderstanderRegistration()
                // TODO(b/534541167): Update to CINNAMON_BUN_2 when SDK is finalized
                && BuildCompat.SDK_INT_FULL >= Build.VERSION_CODES_FULL.CINNAMON_BUN_1) {
            mPersonalContextManager = context.getSystemService(PersonalContextManager.class);
            mUnderstanderCallback = new PersonalContextManager.UnderstanderCallback() {
                @Override
                public void onEnabledUnderstandersChanged() {
                    loadValue();
                }
            };
            mUnderstanderSettings = new UnderstanderSettings(UserUtils.getUserContext(context,
                    user));
        } else {
            mPersonalContextManager = null;
            mUnderstanderCallback = null;
            mUnderstanderSettings = null;
        }
    }

    @Override
    protected void onActive() {
        super.onActive();
        mAppOpsManager.startWatchingMode(AppOpsManager.OPSTR_READ_SCREEN_CONTEXT,
                null, this);
        if (mUnderstanderCallback != null && mPersonalContextManager != null) {
            mPersonalContextManager.registerUnderstanderCallback(mContext.getMainExecutor(),
                    mUnderstanderCallback);
        }
    }

    @Override
    protected void onInactive() {
        super.onInactive();
        mAppOpsManager.stopWatchingMode(this);
        if (mUnderstanderCallback != null && mPersonalContextManager != null) {
            mPersonalContextManager.unregisterUnderstanderCallback(mUnderstanderCallback);
        }
    }

    @NonNull
    @Override
    protected RoleApplicationItem createRoleApplicationItem(
            @NonNull ApplicationInfo applicationInfo, boolean isHolderApplication) {
        int appOpMode = mAppOpsManager.checkOpNoThrow(
                AppOpsManager.OPSTR_READ_SCREEN_CONTEXT, applicationInfo.uid,
                applicationInfo.packageName);
        boolean isReadScreenContextEnabled = appOpMode == AppOpsManager.MODE_ALLOWED
                || appOpMode == AppOpsManager.MODE_DEFAULT;
        ComponentName understanderComponent = mUnderstanderSettings != null
                ? mUnderstanderSettings.getUnderstanderFromPackage(applicationInfo.packageName)
                : null;
        boolean isUnderstanderComponentEnabled = understanderComponent != null
                && mUnderstanderSettings.isUnderstanderEnabled(understanderComponent);
        return new RoleApplicationItem(applicationInfo, isHolderApplication,
                isReadScreenContextEnabled, understanderComponent, isUnderstanderComponentEnabled);
    }

    @Override
    public void onOpChanged(String op, String packageName) {
        if (Objects.equals(AppOpsManager.OPSTR_READ_SCREEN_CONTEXT, op)) {
            loadValue();
        }
    }
}
