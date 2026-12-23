package com.example.jarvis.core

import android.content.Context
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object CrashReporter {
    private const val PREFS_NAME = "jarvis_crash_log"
    private const val KEY_LAST_CRASH = "last_crash_report"

    @Volatile
    private var installed = false

    fun install(context: Context) {
        if (installed) return
        installed = true
        runCatching {
            val appContext = context.applicationContext
            val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
                runCatching {
                    saveReport(appContext, "FATAL (${thread.name})", throwable, sync = true)
                }
                previousHandler?.uncaughtException(thread, throwable)
            }
        }
    }

    fun recordNonFatal(context: Context, source: String, throwable: Throwable) {
        runCatching {
            saveReport(context.applicationContext, source, throwable, sync = false)
        }
    }

    private fun saveReport(appContext: Context, source: String, throwable: Throwable, sync: Boolean) {
        val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        val sw = StringWriter()
        throwable.printStackTrace(PrintWriter(sw))
        val stackSnippet = sw.toString().lineSequence().take(18).joinToString("\n")
        val report = buildString {
            appendLine("Time: $timestamp")
            appendLine("Source: $source")
            appendLine("Error: ${throwable.javaClass.simpleName}: ${throwable.localizedMessage ?: "No message"}")
            appendLine()
            append(stackSnippet)
        }
        val editor = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LAST_CRASH, report.take(2500))
        if (sync) editor.commit() else editor.apply()
    }

    fun getLastCrash(context: Context): String? = runCatching {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_LAST_CRASH, null)
            ?.takeIf { it.isNotBlank() }
    }.getOrNull()

    fun clearLastCrash(context: Context) {
        runCatching {
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .remove(KEY_LAST_CRASH)
                .apply()
        }
    }
}
