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

package android.permission.cts.appthatrequestpermission

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Debug
import android.os.ParcelFileDescriptor
import java.io.FileInputStream

class NativeDumpProxyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        try {
            val pipe = ParcelFileDescriptor.createPipe()

            // Run the synchronous dump in a background thread to prevent deadlocking
            // the pipe when the output exceeds the 64KB buffer limit.
            Thread {
                    try {
                        Debug.dumpService("sensorservice", pipe[1].fileDescriptor, arrayOf())
                        pipe[1].close()
                    } catch (e: Exception) {
                        // Ignore
                    }
                }
                .start()

            FileInputStream(pipe[0].fileDescriptor).use { input ->
                val buf = ByteArray(4096)
                val bytesRead = input.read(buf)
                resultData = if (bytesRead > 0) String(buf, 0, bytesRead) else ""
            }
            pipe[0].close()
        } catch (e: Exception) {
            resultData = "Exception: ${e.message}"
        }
    }
}
