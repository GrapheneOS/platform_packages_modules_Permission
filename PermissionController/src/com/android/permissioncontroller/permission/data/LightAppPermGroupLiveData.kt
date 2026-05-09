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

package com.android.permissioncontroller.permission.data

import android.app.Application
import android.os.Build
import android.os.UserHandle
import com.android.permissioncontroller.PermissionControllerApplication
import com.android.permissioncontroller.permission.model.livedatatypes.LightAppPermGroup
import com.android.permissioncontroller.permission.utils.KotlinUtils
import com.android.permissioncontroller.permission.utils.LightAppPermGroupUtils
import com.android.permissioncontroller.permission.utils.LocationUtils
import com.android.permissioncontroller.permission.utils.Utils

/**
 * A LiveData which represents the permissions for one package and permission group.
 *
 * @param app The current application
 * @param packageName The name of the package
 * @param permGroupName The name of the permission group
 * @param user The user of the package
 */
class LightAppPermGroupLiveData
private constructor(
    private val app: Application,
    private val packageName: String,
    private val permGroupName: String,
    private val user: UserHandle,
    private val deviceId: Int,
) : SmartUpdateMediatorLiveData<LightAppPermGroup?>(), LocationUtils.LocationListener {

    private val LOG_TAG = this::class.java.simpleName

    private var isSpecialLocation = false
    private val permStateLiveData = PermStateLiveData[packageName, permGroupName, user, deviceId]
    private val permGroupLiveData = PermGroupLiveData[permGroupName]
    private val packageInfoLiveData = LightPackageInfoLiveData[packageName, user, deviceId]

    init {
        isSpecialLocation =
            LocationUtils.isLocationGroupAndProvider(app, permGroupName, packageName) ||
                LocationUtils.isLocationGroupAndControllerExtraPackage(
                    app,
                    permGroupName,
                    packageName,
                )

        val key = KotlinUtils.Quadruple(packageName, permGroupName, user, deviceId)

        addSource(permStateLiveData) { permStates ->
            if (permStates == null && permStateLiveData.isInitialized) {
                invalidateSingle(key)
                value = null
            } else {
                update()
            }
        }

        addSource(permGroupLiveData) { permGroup ->
            if (permGroup == null && permGroupLiveData.isInitialized) {
                invalidateSingle(key)
                value = null
            } else {
                update()
            }
        }

        addSource(packageInfoLiveData) { packageInfo ->
            if (packageInfo == null && packageInfoLiveData.isInitialized) {
                invalidateSingle(key)
                value = null
            } else {
                update()
            }
        }
    }

    override fun onUpdate() {
        val permStates = permStateLiveData.value ?: return
        val permGroup = permGroupLiveData.value ?: return
        val packageInfo = packageInfoLiveData.value ?: return

        // Do not allow toggling pre-M custom perm groups
        if (
            packageInfo.targetSdkVersion < Build.VERSION_CODES.M &&
                permGroup.groupInfo.packageName != Utils.OS_PKG
        ) {
            value = LightAppPermGroup(packageInfo, permGroup.groupInfo, emptyMap())
            return
        }

        value =
            LightAppPermGroupUtils.createLightAppPermGroup(
                app,
                packageInfo,
                permGroup,
                permStates,
                user,
            )
    }

    override fun onLocationStateChange(enabled: Boolean) {
        update()
    }

    override fun onActive() {
        super.onActive()

        if (isSpecialLocation) {
            LocationUtils.addLocationListener(this)
            update()
        }
    }

    override fun onInactive() {
        if (isSpecialLocation) {
            LocationUtils.removeLocationListener(this)
        }

        super.onInactive()
    }

    /**
     * Repository for AppPermGroupLiveDatas.
     *
     * <p> Key value is a triple of string package name, string permission group name, and
     * UserHandle, value is its corresponding LiveData.
     */
    companion object :
        DataRepositoryForDevice<
            KotlinUtils.Quadruple<String, String, UserHandle, Int>,
            LightAppPermGroupLiveData,
        >() {
        override fun newValue(
            key: KotlinUtils.Quadruple<String, String, UserHandle, Int>,
            deviceId: Int,
        ): LightAppPermGroupLiveData {
            return LightAppPermGroupLiveData(
                PermissionControllerApplication.get(),
                key.first,
                key.second,
                key.third,
                deviceId,
            )
        }
    }
}
