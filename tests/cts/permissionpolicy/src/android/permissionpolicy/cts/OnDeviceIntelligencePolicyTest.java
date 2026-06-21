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

package android.permissionpolicy.cts;

import com.google.common.truth.Expect;

import android.content.Context;
import android.Manifest;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.platform.test.annotations.AppModeFull;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Arrays;
import java.util.List;

@AppModeFull(reason = "Instant apps cannot read the system servers permission")
@RunWith(AndroidJUnit4.class)
public class OnDeviceIntelligencePolicyTest {
    private static final Context sContext =
            InstrumentationRegistry.getInstrumentation().getTargetContext();

    @Rule
    public final Expect expect = Expect.create();

    @Test
    public void testNoInternetPermissionRequested() throws Exception {
        PackageManager pm = sContext.getPackageManager();
        List<PackageInfo> packages = pm.getPackagesHoldingPermissions(
                new String[]{Manifest.permission.PROVIDE_ON_DEVICE_INTELLIGENCE},
                PackageManager.GET_PERMISSIONS);

        for (PackageInfo pkg : packages) {
            if (pkg.requestedPermissions != null) {
                List<String> requestedPermissions = Arrays.asList(pkg.requestedPermissions);

                expect.withMessage("Package " + pkg.packageName
                        + " MUST NOT request INTERNET permission because it holds "
                        + "PROVIDE_ON_DEVICE_INTELLIGENCE permission. Instead packages MUST "
                        + "access the internet through well-defined APIs in an open source "
                        + "project.")
                        .that(requestedPermissions)
                        .doesNotContain(Manifest.permission.INTERNET);
            }
        }
    }
}
