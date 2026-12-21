package com.phonepe.appandroid.lens.feature.resourcesbrowser.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
internal data class ResourceOverrideRequest(val resName: String, val type: String, val name: String, val value: String)

@Serializable
internal data class ResourceResetRequest(val resName: String? = null)

@Serializable
internal data class StringResource(
    val id: Int,
    val name: String,
    val resName: String,
    @SerialName("default") val defaultValue: String,
    val translations: Map<String, String>,
    val overridden: Boolean? = null,
    val overrideValue: String? = null,
    val translatedCount: Int = translations.size
)

@Serializable
internal data class ColorResource(
    val id: Int,
    val name: String,
    val resName: String,
    val light: String?,
    val dark: String?,
    val hasDarkVariant: Boolean? = null,
    val overridden: Boolean? = null,
    val overrideValue: String? = null
)

@Serializable
internal data class DimensionResource(
    val id: Int,
    val name: String,
    val resName: String,
    val px: Float,
    val dp: Float,
    val sp: Float,
    val overridden: Boolean? = null,
    val overrideValue: String? = null
)

@Serializable
internal data class StringResources(
    val realLocales: List<String>,
    val totalBundledLocales: Int,
    val defaultLocale: String,
    val strings: List<StringResource>,
    val count: Int = strings.size,
    val success: Boolean = true
)

@Serializable
internal data class ColorResources(
    val colors: List<ColorResource>,
    val count: Int = colors.size,
    val success: Boolean = true
)

@Serializable
internal data class DimensionResources(
    val density: Float,
    val dimens: List<DimensionResource>,
    val count: Int = dimens.size,
    val success: Boolean = true
)

@Serializable
internal data class ResourceExport(val count: Int, val xml: String, val success: Boolean = true)
