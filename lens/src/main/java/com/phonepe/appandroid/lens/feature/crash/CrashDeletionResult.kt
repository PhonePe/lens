package com.phonepe.appandroid.lens.feature.crash

data class CrashDeletionResult(val deletedCount: Int, val failedCount: Int) {
    val success: Boolean get() = failedCount == 0
}
