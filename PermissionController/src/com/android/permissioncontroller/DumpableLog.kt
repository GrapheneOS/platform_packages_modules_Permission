/*
 * Copyright (C) 2020 The Android Open Source Project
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

package com.android.permissioncontroller

import android.content.Context
import android.util.Log
import com.android.permissioncontroller.Constants.LOGS_TO_DUMP_FILE
import java.io.File
import java.io.IOException

/** Like {@link Log} but stores the logs in a file which can later be dumped via {@link #dump} */
object DumpableLog {
    private const val LOG_TAG = "DumpableLog"

    private const val MAX_FILE_SIZE = 64 * 1024

    private val lock = Any()

    @Volatile private var appContext: Context? = null

    /**
     * Initializes the DumpableLog with a Context. Stashing the context is extremely fast and does
     * ZERO disk I/O. In production, this should be called in Application.onCreate. In tests, this
     * can be left uninitialized.
     */
    fun initialize(context: Context) {
        synchronized(lock) {
            if (appContext == null) {
                appContext = context.applicationContext
            }
        }
    }

    private val file: File? by lazy {
        val ctx = appContext
        if (ctx == null) {
            Log.w(LOG_TAG, "Context not initialized. DumpableLog will not persist logs to file.")
            null
        } else {
            val f = File(ctx.filesDir, LOGS_TO_DUMP_FILE)
            try {
                f.createNewFile()
                f
            } catch (e: IOException) {
                Log.e(LOG_TAG, "IOException in DumpableLog lazy init", e)
                null
            }
        }
    }

    /** Equivalent to {@link Log.v} */
    fun v(tag: String, message: String, exception: Throwable? = null) {
        Log.v(tag, message, exception)
        addLogToDump("v", tag, message, exception)
    }

    /** Equivalent to {@link Log.d} */
    fun d(tag: String, message: String, exception: Throwable? = null) {
        Log.d(tag, message, exception)
        addLogToDump("d", tag, message, exception)
    }

    /** Equivalent to {@link Log.i} */
    fun i(tag: String, message: String, exception: Throwable? = null) {
        Log.i(tag, message, exception)
        addLogToDump("i", tag, message, exception)
    }

    /** Equivalent to {@link Log.w} */
    fun w(tag: String, message: String, exception: Throwable? = null) {
        Log.w(tag, message, exception)
        addLogToDump("w", tag, message, exception)
    }

    /** Equivalent to {@link Log.e} */
    fun e(tag: String, message: String, exception: Throwable? = null) {
        Log.e(tag, message, exception)
        addLogToDump("e", tag, message, exception)
    }

    private fun addLogToDump(level: String, tag: String, message: String, exception: Throwable?) {
        val targetFile = file ?: return
        synchronized(lock) {
            try {
                // TODO: Needs to be replaced by proper log rotation
                if (targetFile.length() > MAX_FILE_SIZE) {
                    val dump = targetFile.readLines()

                    targetFile.writeText("truncated at ${System.currentTimeMillis()}\n")
                    dump.subList(dump.size / 2, dump.size).forEach {
                        targetFile.appendText(it + "\n")
                    }
                }

                targetFile.appendText(
                    "${System.currentTimeMillis()} $tag:$level $message " +
                        "${exception?.let { it.message + Log.getStackTraceString(it) } ?: ""}\n"
                )
            } catch (e: IOException) {
                Log.e(LOG_TAG, "IOException in addLogToDump()", e)
            }
        }
    }

    /** @return the previously logged entries */
    suspend fun get(): List<String> {
        val targetFile = file ?: return emptyList()
        synchronized(lock) {
            return targetFile.readLines()
        }
    }
}
