package com.phonepe.appandroid.lens.feature.appinfo.routes

import android.content.Context
import com.phonepe.appandroid.lens.core.routing.ErrorResponse
import com.phonepe.appandroid.lens.core.routing.LensJsonWithNulls
import com.phonepe.appandroid.lens.core.routing.respondLensJson
import com.phonepe.appandroid.lens.feature.appinfo.service.AppInfoManager
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import kotlinx.serialization.json.Json

private val appInfoJson = Json(LensJsonWithNulls) { prettyPrint = true }

/** API routes for the App Info feature. */
internal fun Route.configureAppInfoRoutes(context: Context) {
    appInfoGet("/api/appinfo/full") { AppInfoManager.getFullReport(context) }
    appInfoGet("/api/appinfo/app") { AppInfoManager.getAppInfo(context) }
    appInfoGet("/api/appinfo/device") { AppInfoManager.getDeviceInfo(context) }
    appInfoGet("/api/appinfo/memory") { AppInfoManager.getMemoryInfo(context) }
    appInfoGet("/api/appinfo/permissions") { AppInfoManager.getPermissions(context) }
    appInfoGet("/api/appinfo/components") { AppInfoManager.getComponents(context) }
    appInfoGet("/api/appinfo/libraries") { AppInfoManager.getLibraries(context) }
    appInfoGet("/api/appinfo/native-libraries") { AppInfoManager.getNativeLibraries(context) }
}

private inline fun <reified T> Route.appInfoGet(path: String, crossinline provider: () -> T) {
    get(path) {
        runCatching { provider() }.fold(
            onSuccess = { call.respondLensJson(it, format = appInfoJson) },
            onFailure = { call.respondLensJson(ErrorResponse(it.message ?: "Unknown error"), format = appInfoJson) }
        )
    }
}
