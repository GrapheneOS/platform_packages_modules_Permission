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

package com.android.permissioncontroller.permission.ui.handheld.v31;

import static com.android.permissioncontroller.Constants.EXTRA_SESSION_ID;
import static com.android.permissioncontroller.Constants.INVALID_SESSION_ID;
import static com.android.permissioncontroller.PermissionControllerStatsLog.PERMISSION_USAGE_FRAGMENT_INTERACTION;
import static com.android.permissioncontroller.PermissionControllerStatsLog.PERMISSION_USAGE_FRAGMENT_INTERACTION__ACTION__SEE_OTHER_PERMISSIONS_CLICKED;
import static com.android.permissioncontroller.PermissionControllerStatsLog.PERMISSION_USAGE_FRAGMENT_INTERACTION__ACTION__SHOW_7DAYS_CLICKED;
import static com.android.permissioncontroller.PermissionControllerStatsLog.PERMISSION_USAGE_FRAGMENT_INTERACTION__ACTION__SHOW_SYSTEM_CLICKED;
import static com.android.permissioncontroller.PermissionControllerStatsLog.PRIVACY_DASHBOARD_AGENT_ACTIVITY_VIEWED;
import static com.android.permissioncontroller.PermissionControllerStatsLog.write;

import android.Manifest;
import android.app.ActionBar;
import android.content.Context;
import android.content.Intent;
import android.content.ActivityNotFoundException;
import android.os.Build;
import android.os.Bundle;
import android.os.UserHandle;
import android.provider.Settings;
import android.util.Log;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;
import androidx.lifecycle.ViewModelProvider;
import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceGroupAdapter;
import androidx.preference.PreferenceScreen;
import androidx.recyclerview.widget.RecyclerView;

import com.android.permissioncontroller.R;
import com.android.permissioncontroller.appinteraction.AppInteractionUtil;
import com.android.permissioncontroller.appinteraction.domain.model.v31.InteractorActivityItem;
import com.android.permissioncontroller.appinteraction.ui.InteractorUsageDetailsActivity;
import com.android.permissioncontroller.permission.ui.ManagePermissionsActivity;
import com.android.permissioncontroller.permission.ui.handheld.SettingsWithLargeHeader;
import com.android.permissioncontroller.permission.ui.viewmodel.v31.PermissionUsageViewModel;
import com.android.permissioncontroller.permission.ui.viewmodel.v31.PermissionUsageViewModelFactory;
import com.android.permissioncontroller.permission.ui.viewmodel.v31.PermissionUsagesUiState;
import com.android.permissioncontroller.permission.utils.KotlinUtils;
import com.android.permissioncontroller.permission.utils.StringUtils;
import com.android.settingslib.widget.SectionButtonPreference;

import kotlin.Unit;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Map;

/** The main page for the privacy dashboard. */
@RequiresApi(Build.VERSION_CODES.S)
public class PermissionUsageFragment extends SettingsWithLargeHeader {
    private static final String LOG_TAG = PermissionUsageFragment.class.getSimpleName();
    private static final Map<String, Integer> PERMISSION_GROUP_ORDER =
            Map.of(
                    Manifest.permission_group.LOCATION, 0,
                    Manifest.permission_group.CAMERA, 1,
                    Manifest.permission_group.MICROPHONE, 2);
    private static final int DEFAULT_ORDER = 3;

    public static final boolean DEBUG = true;

    private static final int PERMISSION_USAGE_INITIAL_EXPANDED_CHILDREN_COUNT =
            PERMISSION_GROUP_ORDER.size();

    /** Map to represent ordering for permission groups in the permissions usage UI. */
    private static final String KEY_SESSION_ID = "_session_id";

    private static final String SESSION_ID_KEY =
            PermissionUsageFragment.class.getName() + KEY_SESSION_ID;

    private static final int MENU_SHOW_7_DAYS_DATA = Menu.FIRST + 4;
    private static final int MENU_SHOW_24_HOURS_DATA = Menu.FIRST + 5;

    private PermissionUsageViewModel mViewModel;

    private boolean mHasSystemApps;
    private MenuItem mShowSystemMenu;
    private MenuItem mHideSystemMenu;
    private MenuItem mShow7DaysDataMenu;
    private MenuItem mShow24HoursDataMenu;
    private SectionButtonPreference mExpandButton;
    private boolean mOtherExpanded;
    private boolean mMenuItemsCreated = false;

    private PermissionUsageGraphicPreference mGraphic;

    /** Unique Id of a request */
    private long mSessionId;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (savedInstanceState != null) {
            mSessionId = savedInstanceState.getLong(SESSION_ID_KEY);
        } else {
            mSessionId = getArguments().getLong(EXTRA_SESSION_ID, INVALID_SESSION_ID);
        }

        PermissionUsageViewModelFactory factory = new PermissionUsageViewModelFactory(
                        getActivity().getApplication());
        mViewModel = new ViewModelProvider(this, factory)
                .get(PermissionUsageViewModel.class);

        // Start out with 'other' permissions not expanded.
        mOtherExpanded = false;

        setHasOptionsMenu(true);
        ActionBar ab = getActivity().getActionBar();
        if (ab != null) {
            ab.setDisplayHomeAsUpEnabled(true);
        }
        setLoading(true, false);

        mViewModel.getPermissionUsagesUiLiveData().observe(this, this::updateAllUI);
    }

    @Override
    public RecyclerView.Adapter onCreateAdapter(PreferenceScreen preferenceScreen) {
        PreferenceGroupAdapter adapter =
                (PreferenceGroupAdapter) super.onCreateAdapter(preferenceScreen);

        adapter.registerAdapterDataObserver(
                new RecyclerView.AdapterDataObserver() {
                    @Override
                    public void onItemRangeInserted(int positionStart, int itemCount) {
                        onChanged();
                    }

                    @Override
                    public void onItemRangeRemoved(int positionStart, int itemCount) {
                        onChanged();
                    }

                    @Override
                    public void onItemRangeChanged(int positionStart, int itemCount) {
                        onChanged();
                    }

                    @Override
                    public void onItemRangeMoved(int fromPosition, int toPosition, int itemCount) {
                        onChanged();
                    }
                });

        return adapter;
    }

    @Override
    public void onStart() {
        super.onStart();
        getActivity().setTitle(R.string.permission_usage_title);
    }

    @Override
    public void onCreateOptionsMenu(Menu menu, MenuInflater inflater) {
        super.onCreateOptionsMenu(menu, inflater);
        mShowSystemMenu =
                menu.add(Menu.NONE, MENU_SHOW_SYSTEM, Menu.NONE, R.string.menu_show_system);
        mHideSystemMenu =
                menu.add(Menu.NONE, MENU_HIDE_SYSTEM, Menu.NONE, R.string.menu_hide_system);
        mShow7DaysDataMenu =
                menu.add(
                        Menu.NONE,
                        MENU_SHOW_7_DAYS_DATA,
                        Menu.NONE,
                        R.string.menu_show_7_days_data);
        mShow24HoursDataMenu =
                menu.add(
                        Menu.NONE,
                        MENU_SHOW_24_HOURS_DATA,
                        Menu.NONE,
                        R.string.menu_show_24_hours_data);
        mMenuItemsCreated = true;
        updateShow7DaysToggle(mViewModel.getShow7DaysData());
        updateShowSystemToggle(mViewModel.getShowSystemApps());
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        int itemId = item.getItemId();
        switch (itemId) {
            case android.R.id.home:
                getActivity().finishAfterTransition();
                return true;
            case MENU_SHOW_SYSTEM:
                write(
                        PERMISSION_USAGE_FRAGMENT_INTERACTION,
                        mSessionId,
                        PERMISSION_USAGE_FRAGMENT_INTERACTION__ACTION__SHOW_SYSTEM_CLICKED);
                mViewModel.updateShowSystem(true);
                break;
            case MENU_HIDE_SYSTEM:
                mViewModel.updateShowSystem(false);
                break;
            case MENU_SHOW_7_DAYS_DATA:
                write(
                        PERMISSION_USAGE_FRAGMENT_INTERACTION,
                        mSessionId,
                        PERMISSION_USAGE_FRAGMENT_INTERACTION__ACTION__SHOW_7DAYS_CLICKED);
                mViewModel.updateShow7Days(true);
                break;
            case MENU_SHOW_24_HOURS_DATA:
                mViewModel.updateShow7Days(false);
                break;
        }
        return super.onOptionsItemSelected(item);
    }

    @Override
    public int getEmptyViewString() {
        return R.string.no_permission_usages;
    }

    @Override
    public void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        if (outState != null) {
            outState.putLong(SESSION_ID_KEY, mSessionId);
        }
    }

    private void updateShowSystemToggle(boolean showSystem) {
        if (!mMenuItemsCreated) return;

        if (mHasSystemApps) {
            mShowSystemMenu.setVisible(!showSystem);
            mShowSystemMenu.setEnabled(true);

            mHideSystemMenu.setVisible(showSystem);
            mHideSystemMenu.setEnabled(true);
        } else {
            mShowSystemMenu.setVisible(true);
            mShowSystemMenu.setEnabled(false);

            mHideSystemMenu.setVisible(false);
            mHideSystemMenu.setEnabled(false);
        }
    }

    private void updateShow7DaysToggle(boolean show7Days) {
        if (!mMenuItemsCreated) return;

        mShow7DaysDataMenu.setVisible(!show7Days);
        mShow24HoursDataMenu.setVisible(show7Days);
    }

    /** Updates page content and menu items. */
    private void updateAllUI(PermissionUsagesUiState uiData) {
        Log.v(LOG_TAG, "Privacy dashboard data = " + uiData);
        if (getActivity() == null || uiData instanceof PermissionUsagesUiState.Loading) {
            return;
        }

        PermissionUsagesUiState.Success permissionUsagesUiData =
                (PermissionUsagesUiState.Success) uiData;
        Context context = getActivity();

        PreferenceScreen screen = getPreferenceScreen();
        if (screen == null) {
            screen = getPreferenceManager().createPreferenceScreen(context);
            setPreferenceScreen(screen);
        }
        screen.removeAll();

        // Create and sort access count entries
        Map<String, Integer> permissionGroupWithUsageCounts =
                permissionUsagesUiData.getPermissionGroupUsageCount();
        List<Map.Entry<String, Integer>> permissionGroupWithUsageCountsEntries =
                new ArrayList(permissionGroupWithUsageCounts.entrySet());
        List<InteractorActivityItem> interactorActivityItems =
                permissionUsagesUiData.getInteractorUsages();
        permissionGroupWithUsageCountsEntries.sort(Comparator.comparing(
                        (Map.Entry<String, Integer> permissionGroupWithUsageCount) ->
                                PERMISSION_GROUP_ORDER.getOrDefault(
                                        permissionGroupWithUsageCount.getKey(), DEFAULT_ORDER))
                .thenComparing((Map.Entry<String, Integer> permissionGroupWithUsageCount) ->
                        mViewModel.getPermissionGroupLabel(
                                permissionGroupWithUsageCount.getKey())));
        if (AppInteractionUtil.isPrivacyDashboardAgentActivityEnabled(context)) {
            interactorActivityItems.sort(
                    Comparator
                            .comparing((InteractorActivityItem interactorActivityItem) ->
                                            mViewModel.getAppFunctionInteractorLabel(
                                                    context,
                                                    interactorActivityItem
                                                            .getInteractorPackageName())
                            )
                            .thenComparingInt(interactorActivityItem ->
                                    interactorActivityItem.getUserHandle().getIdentifier()
                            ));
        }

        // Calculate showSystem and show7Days states
        boolean containsSystemAppUsages = permissionUsagesUiData.getContainsSystemAppUsage();
        if (mHasSystemApps != containsSystemAppUsages) {
            mHasSystemApps = containsSystemAppUsages;
        }
        boolean show7Days = permissionUsagesUiData.getShow7Days();
        boolean showSystem = permissionUsagesUiData.getShowSystem();
        updateShow7DaysToggle(show7Days);
        updateShowSystemToggle(showSystem);

        // Add the preference category for app permissions
        PreferenceCategory permissionsCategory = new PreferenceCategory(context);
        permissionsCategory.setTitle(R.string.permission_usage_app_permissions_title);
        screen.addPreference(permissionsCategory);
        mGraphic = new PermissionUsageGraphicPreference(context, show7Days);
        permissionsCategory.addPreference(mGraphic);
        mGraphic.setUsages(permissionGroupWithUsageCounts);
        mGraphic.setShowOtherCategory(mOtherExpanded);

        // Add the preference category for interactor activity
        PreferenceCategory interactorsCategory = null;
        if (AppInteractionUtil.isPrivacyDashboardAgentActivityEnabled(context)) {
            interactorsCategory = new PreferenceCategory(context);
            interactorsCategory.setTitle(R.string.permission_usage_agent_activity_title);
            screen.addPreference(interactorsCategory);
            write(PRIVACY_DASHBOARD_AGENT_ACTIVITY_VIEWED, mSessionId, show7Days);
        }

        // Add the preference category for Private Compute Core (PCC)
        PreferenceCategory pccCategory = null;
        if (isPccDashboardAvailable()) {
            pccCategory = new PreferenceCategory(context);
            pccCategory.setTitle(R.string.permission_usage_pcc_title);
            screen.addPreference(pccCategory);
        }

        addUiContent(
                context,
                permissionGroupWithUsageCountsEntries,
                interactorActivityItems,
                permissionsCategory,
                interactorsCategory,
                pccCategory,
                showSystem,
                show7Days
        );
    }

    /**
     * Checks if the Private Compute Core (PCC) Audit Log dashboard is available
     * on the device.
     * <p>
     * Returns true if the feature flags are enabled and the Settings app handles
     * the intent to display the PCC Audit Log dashboard.
     */
    private boolean isPccDashboardAvailable() {
        if (!android.app.privatecompute.flags.Flags.enablePccAuditabilityUpdates()
                || !com.android.permissioncontroller.flags.Flags
                        .privacyDashboardPccActivityEnabled()) {
            return false;
        }
        String settingsPackageName = KotlinUtils.INSTANCE.getSettingsPackageName(
                getActivity().getPackageManager());
        String targetPackageName = KotlinUtils.INSTANCE.getPackageNameForIntent(
                getActivity().getPackageManager(),
                Settings.ACTION_PRIVATE_COMPUTE_CORE_AUDIT_LOG_DASHBOARD);
        return Objects.equals(targetPackageName, settingsPackageName);
    }

    /**
     * Add preferences for permission usages.
     *
     * @param interactorsCategory The PreferenceCategory for interactors. If this is null,
     *                            it indicates that the gating feature flag is disabled and we
     *                            shouldn't attempt to add preferences to this category.
     */
    private void addUiContent(
            @NonNull Context context,
            @NonNull List<Map.Entry<String, Integer>> permissionGroupWithUsageCountEntries,
            @NonNull List<InteractorActivityItem> interactorActivityItems,
            @NonNull PreferenceCategory permissionsCategory,
            @Nullable PreferenceCategory interactorsCategory,
            @Nullable PreferenceCategory pccCategory,
            boolean showSystem,
            boolean show7Days
    ) {
        for (int i = 0; i < permissionGroupWithUsageCountEntries.size(); i++) {
            Map.Entry<String, Integer> permissionUsageEntry =
                    permissionGroupWithUsageCountEntries.get(i);
            PermissionUsageControlPreference permissionUsagePreference =
                    new PermissionUsageControlPreference(
                            context,
                            permissionUsageEntry.getKey(),
                            permissionUsageEntry.getValue(),
                            showSystem,
                            mSessionId,
                            show7Days);
            boolean isVisible = mOtherExpanded
                    || i < PERMISSION_USAGE_INITIAL_EXPANDED_CHILDREN_COUNT;
            permissionUsagePreference.setVisible(isVisible);
            permissionsCategory.addPreference(permissionUsagePreference);
        }

        mExpandButton = new SectionButtonPreference(context);
        mExpandButton.setTitle(R.string.perm_usage_adv_info_title);
        mExpandButton.setIcon(R.drawable.ic_arrow_down);
        mExpandButton.setOnClickListener(view -> onExpandButtonClick(permissionsCategory));
        mExpandButton.setVisible(!mOtherExpanded);
        permissionsCategory.addPreference(mExpandButton);

        if (interactorsCategory != null) {
            if (interactorActivityItems.isEmpty()) {
                Preference emptyInteractorsPreference = new Preference(context);
                emptyInteractorsPreference.setTitle(R.string.empty_agent_activity_preference_title);
                emptyInteractorsPreference.setSelectable(false);
                interactorsCategory.addPreference(emptyInteractorsPreference);
            } else {
                for (int i = 0; i < interactorActivityItems.size(); i++) {
                    InteractorActivityItem interactorActivityItem = interactorActivityItems.get(i);
                    String interactorPackageName =
                            interactorActivityItem.getInteractorPackageName();
                    int accessCount = show7Days ? interactorActivityItem.getAccessCount7Days() :
                            interactorActivityItem.getAccessCount24Hours();
                    UserHandle user = interactorActivityItem.getUserHandle();
                    Preference interactorUsagePreference = new Preference(context);
                    interactorUsagePreference.setIcon(
                            KotlinUtils.INSTANCE.getBadgedPackageIcon(
                                    getActivity().getApplication(),
                                    interactorPackageName,
                                    user
                            )
                    );
                    interactorUsagePreference.setTitle(
                            KotlinUtils.INSTANCE.getPackageLabel(
                                    getActivity().getApplication(),
                                    interactorPackageName,
                                    user
                            )
                    );
                    if (accessCount > 0) {
                        interactorUsagePreference.setSummary(StringUtils.getIcuPluralsString(
                                context,
                                R.string.agent_usage_preference_label,
                                accessCount
                        ));
                    } else if (show7Days) {
                        interactorUsagePreference.setSummary(
                                R.string.agent_activity_preference_summary_no_accesses_7d
                        );
                    } else {
                        interactorUsagePreference.setSummary(
                                R.string.agent_activity_preference_summary_no_accesses_24h
                        );
                    }
                    interactorUsagePreference.setOnPreferenceClickListener(preference -> {
                        Intent intent = new Intent(context, InteractorUsageDetailsActivity.class);
                        intent.putExtra(Intent.EXTRA_PACKAGE_NAME, interactorPackageName);
                        intent.putExtra(Intent.EXTRA_USER, user);
                        intent.putExtra(ManagePermissionsActivity.EXTRA_SHOW_7_DAYS, show7Days);
                        intent.putExtra(ManagePermissionsActivity.EXTRA_SHOW_SYSTEM, showSystem);
                        context.startActivity(intent);
                        return true;
                    });
                    interactorsCategory.addPreference(interactorUsagePreference);
                }
            }
        }

        if (pccCategory != null) {
            Preference pccDashboardPreference = new Preference(context);
            pccDashboardPreference.setTitle(R.string.permission_usage_pcc_dashboard_title);
            pccDashboardPreference.setSummary(R.string.permission_usage_pcc_dashboard_summary);
            pccDashboardPreference.setOnPreferenceClickListener(
                    preference -> {
                        if (android.app.privatecompute.flags.Flags
                                .enablePccAuditabilityUpdates()) {
                            Intent intent = new Intent(
                                    Settings.ACTION_PRIVATE_COMPUTE_CORE_AUDIT_LOG_DASHBOARD);
                            context.startActivity(intent);
                        }
                        return true;
                    });
            pccCategory.addPreference(pccDashboardPreference);
        }

        setLoading(false, true);
    }

    private Unit onExpandButtonClick(PreferenceCategory permissionsCategory) {
        mOtherExpanded = true;
        if (mGraphic != null) {
            mGraphic.setShowOtherCategory(true);
        }
        for (int i = 0; i < permissionsCategory.getPreferenceCount(); i++) {
            // On ExpandButton click, just set all permission preferences as visible
            permissionsCategory.getPreference(i).setVisible(true);
        }
        mExpandButton.setVisible(false);

        write(
                PERMISSION_USAGE_FRAGMENT_INTERACTION,
                mSessionId,
                PERMISSION_USAGE_FRAGMENT_INTERACTION__ACTION__SEE_OTHER_PERMISSIONS_CLICKED);
        return Unit.INSTANCE;
    }
}
