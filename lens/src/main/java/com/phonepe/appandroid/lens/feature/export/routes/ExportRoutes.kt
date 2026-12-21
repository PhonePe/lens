package com.phonepe.appandroid.lens.feature.export.routes

import android.content.Context
import com.phonepe.appandroid.lens.core.routing.OperationResponse
import com.phonepe.appandroid.lens.core.routing.respondLensJson
import com.phonepe.appandroid.lens.feature.export.service.ExportService
import io.ktor.http.ContentDisposition
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receiveParameters
import io.ktor.server.response.header
import io.ktor.server.response.respondFile
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import kotlinx.serialization.Serializable

@Serializable
private data class ExportLink(val timestamp: String, val fileName: String)

@Serializable
private data class ExportCreated(
    val timestamp: String,
    val fileName: String,
    val databasesAdded: Int,
    val prefsAdded: Int,
    val logsAdded: Boolean = true,
    val errors: List<String> = emptyList(),
    val success: Boolean = true
)

@Serializable
private data class ExportFailure(val error: String, val errors: List<String>, val success: Boolean = false)

/**
 * Routes for Export feature.
 */
internal fun Route.configureExportRoutes(
    context: Context
) {
    // Export Debug Info API endpoints
    get("/api/export/list") {
        try {
            val exports = ExportService.getAllExports(context)
            call.respondLensJson(exports.map { ExportLink(it.timestamp, it.fileName) })
        } catch (e: Exception) {
            call.respondLensJson(
                OperationResponse(false, "Could not read export history"),
                HttpStatusCode.InternalServerError
            )
        }
    }

    post("/api/export/create") {
        try {
            val export = ExportService.createDebugZip(context)
            call.respondLensJson(
                ExportCreated(export.entry.timestamp, export.entry.fileName, export.databasesAdded, export.prefsAdded)
            )
        } catch (e: Exception) {
            val message = e.message ?: "Failed to create export"
            call.respondLensJson(ExportFailure(message, listOf(message)), HttpStatusCode.InternalServerError)
        }
    }

    get("/api/export/download/{fileName}") {
        val fileName = call.parameters["fileName"] ?: ""
        val file = ExportService.getZipFile(context, fileName)
        if (file != null && file.exists()) {
            call.response.header(
                HttpHeaders.ContentDisposition,
                ContentDisposition.Attachment.withParameter(
                    ContentDisposition.Parameters.FileName,
                    fileName
                ).toString()
            )
            call.respondFile(file)
        } else {
            call.respondLensJson(
                OperationResponse(false, "Export not found"),
                HttpStatusCode.NotFound
            )
        }
    }

    post("/api/export/delete") {
        val params = call.receiveParameters()
        val fileName = params["fileName"] ?: ""

        val success = ExportService.deleteExport(context, fileName)
        call.respondLensJson(
            OperationResponse(success, if (success) null else "Export not found or could not be deleted"),
            if (success) HttpStatusCode.OK else HttpStatusCode.NotFound
        )
    }

    post("/api/export/clear") {
        val success = ExportService.clearAllExports(context)
        call.respondLensJson(
            OperationResponse(success, if (success) null else "Some exports could not be deleted"),
            if (success) HttpStatusCode.OK else HttpStatusCode.InternalServerError
        )
    }

}
