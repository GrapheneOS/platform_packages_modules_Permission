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

package com.android.permissioncontroller.role.ui.v37r2;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.app.role.RoleManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.os.Process;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.WindowManager;
import android.widget.CheckBox;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.DialogFragment;

import com.android.permissioncontroller.PermissionControllerStatsLog;
import com.android.permissioncontroller.R;
import com.android.permissioncontroller.permission.utils.PackageRemovalMonitor;
import com.android.permissioncontroller.permission.utils.Utils;
import com.android.permissioncontroller.role.model.UserDeniedManager;
import com.android.permissioncontroller.role.ui.DefaultAppActivity;
import com.android.permissioncontroller.role.ui.RequestRoleFragment;
import com.android.permissioncontroller.role.utils.PackageUtils;
import com.android.role.controller.model.Role;
import com.android.role.controller.model.Roles;

import java.util.List;

/**
 * {@code Fragment} for a search engine role request.
 */
public class RequestSearchEngineRoleFragment extends DialogFragment {

    private static final String LOG_TAG = RequestSearchEngineRoleFragment.class.getSimpleName();

    private static final String STATE_DONT_ASK_AGAIN =
            RequestSearchEngineRoleFragment.class.getName() + ".state.DONT_ASK_AGAIN";

    private String mRoleName;
    private String mPackageName;
    private Role mRole;

    @Nullable
    private CheckBox mDontAskAgainCheck;

    @Nullable
    private PackageRemovalMonitor mPackageRemovalMonitor;

    /**
     * Create a new instance of this fragment.
     *
     * @param packageName the package name of the application requesting the role
     * @return a new instance of this fragment
     */
    public static RequestSearchEngineRoleFragment newInstance(@NonNull String packageName) {
        RequestSearchEngineRoleFragment fragment = new RequestSearchEngineRoleFragment();
        Bundle arguments = new Bundle();
        arguments.putString(Intent.EXTRA_PACKAGE_NAME, packageName);
        fragment.setArguments(arguments);
        return fragment;
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        Bundle arguments = getArguments();
        mPackageName = arguments.getString(Intent.EXTRA_PACKAGE_NAME);
        mRoleName = RoleManager.ROLE_SEARCH_ENGINE;
        mRole = Roles.get(requireContext()).get(mRoleName);
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(@Nullable Bundle savedInstanceState) {
        AlertDialog.Builder builder = new AlertDialog.Builder(requireContext(), getTheme());
        Context context = builder.getContext();

        RoleManager roleManager = context.getSystemService(RoleManager.class);
        List<String> currentPackageNames = roleManager.getRoleHolders(mRoleName);
        if (currentPackageNames.contains(mPackageName)) {
            Log.i(LOG_TAG, "Application is already a role holder, role: " + mRoleName
                    + ", package: " + mPackageName);
            reportRequestResult(PermissionControllerStatsLog
                    .ROLE_REQUEST_RESULT_REPORTED__RESULT__IGNORED_ALREADY_GRANTED);
            clearDeniedSetResultOkAndFinish();
            return super.onCreateDialog(savedInstanceState);
        }

        ApplicationInfo applicationInfo = PackageUtils.getApplicationInfo(mPackageName, context);
        if (applicationInfo == null) {
            Log.w(LOG_TAG, "Unknown application: " + mPackageName);
            reportRequestResult(
                    PermissionControllerStatsLog.ROLE_REQUEST_RESULT_REPORTED__RESULT__IGNORED);
            finish();
            return super.onCreateDialog(savedInstanceState);
        }
        Drawable icon = Utils.getBadgedIcon(context, applicationInfo);
        String applicationLabel = Utils.getAppLabel(applicationInfo, context);
        String title = getString(mRole.getRequestTitleResource(), applicationLabel);

        LayoutInflater inflater = LayoutInflater.from(context);
        View viewLayout = inflater.inflate(R.layout.request_search_engine_role_view, null);

        ImageView iconImage = viewLayout.requireViewById(R.id.icon);
        iconImage.setImageDrawable(icon);

        TextView titleText = viewLayout.requireViewById(R.id.title);
        titleText.setText(title);

        TextView descriptionText = viewLayout.requireViewById(R.id.description);
        descriptionText.setText(
                getString(mRole.getRequestDescriptionResource(), applicationLabel));

        CheckBox dontAskAgainCheck = viewLayout.requireViewById(R.id.dont_ask_again);
        boolean isDeniedOnce = UserDeniedManager.getInstance(context).isDeniedOnce(mRoleName,
                mPackageName);
        dontAskAgainCheck.setVisibility(isDeniedOnce ? View.VISIBLE : View.GONE);
        if (isDeniedOnce) {
            mDontAskAgainCheck = dontAskAgainCheck;
            if (savedInstanceState != null) {
                boolean dontAskAgain = savedInstanceState.getBoolean(STATE_DONT_ASK_AGAIN);
                mDontAskAgainCheck.setChecked(dontAskAgain);
            }
        }

        AlertDialog dialog = builder
                .setView(viewLayout)
                .setPositiveButton(R.string.go_to_settings, (dialog2, which) -> onGoToSettings())
                .setNegativeButton(R.string.request_search_engine_role_not_now,
                        (dialog2, which) -> onNotNow())
                .create();
        dialog.setCanceledOnTouchOutside(false);
        dialog.getWindow().addSystemFlags(
                WindowManager.LayoutParams.SYSTEM_FLAG_HIDE_NON_SYSTEM_OVERLAY_WINDOWS);

        return dialog;
    }

    @Override
    public void onStart() {
        super.onStart();

        Context context = requireContext();
        if (PackageUtils.getApplicationInfo(mPackageName, context) == null) {
            Log.w(LOG_TAG, "Unknown application: " + mPackageName);
            reportRequestResult(
                    PermissionControllerStatsLog.ROLE_REQUEST_RESULT_REPORTED__RESULT__IGNORED);
            finish();
            return;
        }

        mPackageRemovalMonitor = new PackageRemovalMonitor(context, mPackageName) {
            @Override
            protected void onPackageRemoved() {
                Log.w(LOG_TAG, "Application is uninstalled, role: " + mRoleName + ", package: "
                        + mPackageName);
                reportRequestResult(
                        PermissionControllerStatsLog.ROLE_REQUEST_RESULT_REPORTED__RESULT__IGNORED);
                finish();
            }
        };
        mPackageRemovalMonitor.register();
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);

        if (mDontAskAgainCheck != null) {
            outState.putBoolean(STATE_DONT_ASK_AGAIN, mDontAskAgainCheck.isChecked());
        }
    }

    @Override
    public void onStop() {
        super.onStop();

        if (mPackageRemovalMonitor != null) {
            mPackageRemovalMonitor.unregister();
            mPackageRemovalMonitor = null;
        }
    }

    private void onGoToSettings() {
        if (mDontAskAgainCheck != null && mDontAskAgainCheck.isChecked()) {
            setDeniedAlways();
        }
        reportRequestResult(
                PermissionControllerStatsLog.ROLE_REQUEST_RESULT_REPORTED__RESULT__USER_GRANTED);

        // TODO(b/543564831): use the FORWARD_RESULT flag here, and then add logic to
        //  DefaultAppChildFragment to set RESULT_OK when the last user change is setting the
        //  requesting app as default
        Context context = requireContext();
        Intent intent = DefaultAppActivity.createIntent(mRoleName, Process.myUserHandle(), context);
        startActivity(intent);
        finish();
    }

    private void onNotNow() {
        if (mDontAskAgainCheck != null && mDontAskAgainCheck.isChecked()) {
            setDeniedAlways();
            reportRequestResult(PermissionControllerStatsLog
                    .ROLE_REQUEST_RESULT_REPORTED__RESULT__USER_DENIED_WITH_ALWAYS);
        } else {
            reportRequestResult(PermissionControllerStatsLog
                    .ROLE_REQUEST_RESULT_REPORTED__RESULT__USER_DENIED);
        }
    }

    @Override
    public void onCancel(@NonNull DialogInterface dialog) {
        super.onCancel(dialog);
        Log.i(LOG_TAG, "Dialog cancelled, role: " + mRoleName + ", package: " + mPackageName);
        reportRequestResult(
                PermissionControllerStatsLog.ROLE_REQUEST_RESULT_REPORTED__RESULT__USER_DENIED);
        setDeniedOnceAndFinish();
    }

    private void clearDeniedSetResultOkAndFinish() {
        UserDeniedManager.getInstance(requireContext()).clearDenied(mRoleName, mPackageName);
        requireActivity().setResult(Activity.RESULT_OK);
        finish();
    }

    private void setDeniedOnceAndFinish() {
        UserDeniedManager.getInstance(requireContext()).setDeniedOnce(mRoleName, mPackageName);
        finish();
    }

    private void setDeniedAlways() {
        Log.i(LOG_TAG, "Request denied with don't ask again, role: " + mRoleName + ", package: "
                + mPackageName);
        UserDeniedManager.getInstance(requireContext()).setDeniedAlways(mRoleName, mPackageName);
    }

    private void finish() {
        requireActivity().finish();
    }

    private void reportRequestResult(int result) {
        int requestingUid = getRequestingApplicationUid();
        RequestRoleFragment.reportRequestResult(requestingUid, mPackageName, mRoleName, -1, -1,
                null, -1, null, result);
    }

    private int getRequestingApplicationUid() {
        ApplicationInfo applicationInfo = PackageUtils.getApplicationInfo(mPackageName,
                requireContext());
        if (applicationInfo == null) {
            return -1;
        }
        return applicationInfo.uid;
    }
}
