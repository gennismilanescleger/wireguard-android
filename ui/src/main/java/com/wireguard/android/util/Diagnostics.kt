/*
 * Copyright © 2017-2025 WireGuard LLC. All Rights Reserved.
 * SPDX-License-Identifier: Apache-2.0
 */

package com.wireguard.android.util

import android.content.Context
import android.net.Uri
import android.os.Build
import com.wireguard.android.BuildConfig
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * WG Turbo diagnostics: a small persistent record of the last external
 * import attempt and the last uncaught crash, so Saw can copy it from
 * Settings and send it for debugging (like 3Force Manager's report).
 *
 * It never stores configuration contents or keys: only the intent
 * action/type, the Uri scheme/authority (never the path or file name),
 * the stage reached and a sanitized error class. Exception messages are
 * not stored, because config parse errors can embed config text.
 */
object Diagnostics {
    private const val PREFS = "wg_turbo_diagnostics"
    private const val KEY_IMPORT = "last_import"
    private const val KEY_CRASH = "last_crash"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun now(): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())

    /** Records one stage of an external import attempt. */
    fun recordImport(
        context: Context,
        stage: String,
        action: String?,
        type: String?,
        uri: Uri?,
        error: Throwable? = null
    ) {
        try {
            val text = buildString {
                appendLine("time=${now()}")
                appendLine("stage=$stage")
                appendLine("action=${action ?: "-"}")
                appendLine("type=${type ?: "-"}")
                appendLine("uri=${uri?.scheme ?: "-"}://${uri?.authority ?: "-"}")
                if (error != null)
                    appendLine("error=${error.javaClass.name}")
            }.trim()
            prefs(context).edit().putString(KEY_IMPORT, text).apply()
        } catch (_: Throwable) {
            // Diagnostics must never break the import itself.
        }
    }

    /** Records an uncaught crash: class and stack frames only, no message. */
    fun recordCrash(context: Context, thread: Thread, error: Throwable) {
        try {
            val frames = error.stackTrace.take(12).joinToString("\n") { "  at $it" }
            val text = buildString {
                appendLine("time=${now()}")
                appendLine("thread=${thread.name}")
                appendLine("error=${error.javaClass.name}")
                append(frames)
            }.trim()
            // commit(), not apply(): the process is about to die.
            prefs(context).edit().putString(KEY_CRASH, text).commit()
        } catch (_: Throwable) {
        }
    }

    /** Installs a crash recorder that chains to the previous handler. */
    fun installCrashRecorder(context: Context) {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            recordCrash(context, thread, error)
            previous?.uncaughtException(thread, error)
        }
    }

    /** The full report copied from Settings. Contains no secrets. */
    fun buildReport(context: Context): String {
        val lastImport = prefs(context).getString(KEY_IMPORT, null)
        val lastCrash = prefs(context).getString(KEY_CRASH, null)
        return buildString {
            appendLine("WG Turbo diagnóstico")
            appendLine("versión=${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            appendLine("paquete=${BuildConfig.APPLICATION_ID}")
            appendLine("android=${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine("dispositivo=${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine("abi=${Build.SUPPORTED_ABIS.firstOrNull() ?: "-"}")
            appendLine()
            appendLine("Último intento de importación externa:")
            appendLine(lastImport ?: "(ninguno registrado)")
            appendLine()
            appendLine("Último crasheo:")
            append(lastCrash ?: "(ninguno registrado)")
        }
    }
}
