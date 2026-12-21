package com.phonepe.appandroid.lens.core.api

import com.phonepe.appandroid.lens.core.analytics.LensAnalyticsCallback

/**
 * Startup configuration for Lens.
 *
 * All built-in features are registered by default. Use [LensFeatureRegistry.disableBuiltInFeatures]
 * before [Lens.start] to hide tools a host app does not need.
 *
 * Lens listens on all IPv4 interfaces for ADB and local network access. Non-loopback
 * clients always need a PIN. Use only in debug builds on trusted networks.
 *
 * @property requirePinForAdb when true, ADB (localhost) clients must also log in with the PIN.
 * @property analyticsCallback receives section and action events. Lens holds a strong reference from
 *   [Lens.start] until it is started again with other options, so pass an application-scoped object
 *   (not an Activity, Fragment or View). Events arrive on Lens server threads.
 */
data class LensOptions(
    val requirePinForAdb: Boolean = false,
    val analyticsCallback: LensAnalyticsCallback? = null
)
