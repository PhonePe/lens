package com.phonepe.appandroid.lens.core.api

import com.phonepe.appandroid.lens.core.logging.LensLogger as Log

/**
 * Registry for Lens feature plugins.
 *
 * Register custom features before calling `Lens.start()` to add them
 * to the web inspector dynamically.
 *
 * Usage in Application.onCreate():
 * ```kotlin
 * // Register app-specific features
 * LensFeatureRegistry.register(SampleCounterFeature())
 *
 * // Start Lens - all registered features are automatically included
 * Lens.start(this)
 * ```
 */
object LensFeatureRegistry {

    private const val TAG = "🔍 LensRegistry"

    private val FEATURE_ID_PATTERN = Regex("[a-z0-9_-]+")

    private class Entry(val feature: LensFeature, val category: FeatureCategory)

    private val _entries = mutableListOf<Entry>()
    private val _disabledIds = mutableSetOf<String>()

    /** All registered features (excluding disabled ones), in registration order. */
    val features: List<LensFeature>
        get() = _entries.filter { it.feature.id !in _disabledIds }.map { it.feature }

    /** Built-in (generic Android) features only (excluding disabled), in registration order. */
    val builtInFeatures: List<LensFeature>
        get() = featuresIn(FeatureCategory.BUILT_IN)

    /** Custom (app-specific) features only (excluding disabled), in registration order. */
    val customFeatures: List<LensFeature>
        get() = featuresIn(FeatureCategory.CUSTOM)

    /** True when at least one enabled custom feature has been registered. */
    val hasCustomFeatures: Boolean
        get() = customFeatures.isNotEmpty()

    internal val disabledIds: Set<String>
        get() = _disabledIds.toSet()

    /** The group a registered feature was assigned to, or null if it is not registered. */
    fun categoryOf(featureId: String): FeatureCategory? =
        _entries.find { it.feature.id == featureId }?.category

    /**
     * Register an app-specific feature; it is listed under "App Features" ([FeatureCategory.CUSTOM]).
     * Call this before `Lens.start()` to include the feature in the server.
     *
     * @throws IllegalArgumentException if [LensFeature.id] does not match `[a-z0-9_-]+`.
     */
    fun register(feature: LensFeature) = add(feature, FeatureCategory.CUSTOM)

    /**
     * Register multiple features at once.
     */
    fun registerAll(vararg features: LensFeature) {
        features.forEach { register(it) }
    }

    internal fun replaceBuiltInFeatures(features: List<LensFeature>) {
        _entries.removeAll { it.category == FeatureCategory.BUILT_IN }
        features.forEach { add(it, FeatureCategory.BUILT_IN) }
    }

    private fun add(feature: LensFeature, category: FeatureCategory) {
        require(FEATURE_ID_PATTERN.matches(feature.id)) {
            "Lens feature id '${feature.id}' must match ${FEATURE_ID_PATTERN.pattern}"
        }
        if (_entries.any { it.feature.id == feature.id }) {
            Log.w(TAG, "Feature '${feature.id}' already registered, skipping duplicate")
            return
        }
        _entries.add(Entry(feature, category))
        Log.d(TAG, "✅ Registered ${category.name} feature: ${feature.displayName} (id=${feature.id})")
    }

    private fun featuresIn(category: FeatureCategory): List<LensFeature> =
        _entries.filter { it.category == category && it.feature.id !in _disabledIds }
            .map { it.feature }

    /**
     * Disable a built-in Android tool by its feature ID.
     * The feature remains registered but will not appear in the sidebar or
     * have its routes served.
     *
     * Call this before `Lens.start()`.
     *
     * Usage:
     * ```kotlin
     * LensFeatureRegistry.disableBuiltInFeature(BuiltInFeatureIds.STRESS_LAB)
     * LensFeatureRegistry.disableBuiltInFeature(BuiltInFeatureIds.JSON_TOOLS)
     * ```
     */
    fun disableBuiltInFeature(featureId: String) {
        _disabledIds.add(featureId)
        Log.d(TAG, "🚫 Disabled built-in feature: $featureId")
    }

    /**
     * Disable multiple built-in Android tools at once.
     *
     * Usage:
     * ```kotlin
     * LensFeatureRegistry.disableBuiltInFeatures(
     *     BuiltInFeatureIds.STRESS_LAB,
     *     BuiltInFeatureIds.JSON_TOOLS,
     *     BuiltInFeatureIds.IMAGE_CACHE
     * )
     * ```
     */
    fun disableBuiltInFeatures(vararg featureIds: String) {
        featureIds.forEach { disableBuiltInFeature(it) }
    }

    /**
     * Re-enable a previously disabled built-in feature.
     */
    fun enableBuiltInFeature(featureId: String) {
        _disabledIds.remove(featureId)
        Log.d(TAG, "✅ Re-enabled built-in feature: $featureId")
    }

    /**
     * Unregister a feature by ID.
     */
    fun unregister(featureId: String) {
        _entries.removeAll { it.feature.id == featureId }
    }

    /**
     * Check if a feature is registered.
     */
    fun isRegistered(featureId: String): Boolean {
        return _entries.any { it.feature.id == featureId }
    }

    /**
     * Get a feature by its ID (returns null if disabled).
     */
    fun getFeature(featureId: String): LensFeature? {
        if (featureId in _disabledIds) return null
        return _entries.find { it.feature.id == featureId }?.feature
    }

    /**
     * Clear all registered features.
     */
    fun clear() {
        _entries.clear()
        _disabledIds.clear()
    }
}
