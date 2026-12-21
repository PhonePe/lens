package com.phonepe.appandroid.lens.core.logging

import android.util.Log

/**
 * Central logging entry point for Lens and host features.
 *
 * Consumers can disable verbose output without changing individual features.
 */
object LensLogger {
    @Volatile
    var enabled: Boolean = true

    fun v(tag: String, message: String, throwable: Throwable? = null) {
        if (enabled) Log.v(tag, message, throwable)
    }

    fun d(tag: String, message: String, throwable: Throwable? = null) {
        if (enabled) Log.d(tag, message, throwable)
    }

    fun i(tag: String, message: String, throwable: Throwable? = null) {
        if (enabled) Log.i(tag, message, throwable)
    }

    fun w(tag: String, message: String, throwable: Throwable? = null) {
        if (enabled) Log.w(tag, message, throwable)
    }

    fun e(tag: String, message: String, throwable: Throwable? = null) {
        if (enabled) Log.e(tag, message, throwable)
    }

    fun getStackTraceString(throwable: Throwable): String =
        Log.getStackTraceString(throwable)
}
