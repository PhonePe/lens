package com.phonepe.appandroid.lens.core.analytics

/** Receives analytics events emitted by Lens. */
interface LensAnalyticsCallback {
    fun onSectionNavigated(event: LensAnalyticsEvent)

    fun onActionPerformed(event: LensAnalyticsEvent) = Unit
}

data class LensAnalyticsEvent(
    val eventName: String,
    val sectionName: String,
    val timestamp: Long = System.currentTimeMillis(),
    val metadata: Map<String, Any> = emptyMap()
)
