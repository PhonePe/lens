package com.phonepe.appandroid.lens.feature.datastore.routes

import android.content.Context
import com.phonepe.appandroid.lens.core.logging.LensLogger
import com.phonepe.appandroid.lens.core.model.PreferenceEntry
import com.phonepe.appandroid.lens.core.routing.LensJson
import com.phonepe.appandroid.lens.core.routing.MessageResponse
import com.phonepe.appandroid.lens.core.routing.OperationResponse
import com.phonepe.appandroid.lens.core.routing.respondLensJson
import com.phonepe.appandroid.lens.feature.datastore.service.DataStoreEditorService
import com.phonepe.appandroid.lens.feature.datastore.service.DataStoreService
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.receiveText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive

@Serializable
private data class DataStoreIndex(val files: List<DataStoreService.DataStoreFileInfo>, val allData: List<DataStoreEntry>)

@Serializable
private data class DataStoreEntry(val fileName: String, val key: String, val value: String, val type: String)

@Serializable
private data class EntryWrite(val fileName: String, val key: String, val value: JsonElement, val type: String = "String")

@Serializable
private data class EntryDelete(val fileName: String, val key: String, val type: String = "String")

@Serializable
private data class StoreClear(val fileName: String)

private fun PreferenceEntry.toResponse() = DataStoreEntry(fileName, key, value.toString(), value?.javaClass?.simpleName ?: "null")

private fun JsonElement.asEntryValue(): String = if (this is JsonPrimitive) content else toString()

private suspend inline fun <reified T> ApplicationCall.receiveStoreRequest(): T = try {
    LensJson.decodeFromString(receiveText())
} catch (e: SerializationException) {
    throw IllegalArgumentException("Invalid request body", e)
}

private suspend fun ApplicationCall.respondStoreOperation(success: Boolean, message: String, error: String) {
    if (success) respondLensJson(MessageResponse(true, message))
    else respondLensJson(OperationResponse(false, error))
}

/**
 * Routes for DataStore feature.
 */
internal fun Route.configureDataStoreRoutes(
    context: Context
) {
    // DataStore API endpoints - Read-only access to DataStore files
    get("/api/datastore/list") {
        val files = DataStoreService.getAllDataStoreFiles(context)
        val allData = DataStoreService.getAllDataStoreData(context)

        call.respondLensJson(DataStoreIndex(files, allData.map(PreferenceEntry::toResponse)))
    }

    get("/api/datastore/file/{fileName}") {
        val fileName = call.parameters["fileName"] ?: ""
        val prefs = DataStoreService.getDataFromFile(context, fileName)
        call.respondLensJson(prefs.map(PreferenceEntry::toResponse))
    }

    post("/api/datastore/update") {
        try {
            val (fileName, key, rawValue, type) = call.receiveStoreRequest<EntryWrite>()
            val value = rawValue.asEntryValue()

            // Get old value for tracking
            val oldValue = DataStoreEditorService.getCurrentValue(context, fileName, key)
            val success = DataStoreEditorService.updateEntry(context, fileName, key, value, type)

            if (success) {
                // Track the change
                DataStoreService.trackRecentChange(
                    context, DataStoreService.RecentChange(
                        fileName = fileName,
                        key = key,
                        oldValue = oldValue?.first?.toString() ?: "",
                        newValue = value,
                        changeType = "edit",
                        timestamp = System.currentTimeMillis(),
                        valueType = type
                    )
                )
            }

            call.respondStoreOperation(success, "DataStore entry updated successfully", "Failed to update DataStore entry. Check logs for details.")
        } catch (e: Exception) {
            call.respondLensJson(OperationResponse(false, "Server error: ${e.message}"))
        }
    }

    post("/api/datastore/delete") {
        try {
            val (fileName, key, type) = call.receiveStoreRequest<EntryDelete>()

            // Get old value for tracking
            val oldValue = DataStoreEditorService.getCurrentValue(context, fileName, key)
            val success = DataStoreEditorService.deleteEntry(context, fileName, key, type)

            if (success && oldValue != null) {
                // Track the deletion
                DataStoreService.trackRecentChange(
                    context, DataStoreService.RecentChange(
                        fileName = fileName,
                        key = key,
                        oldValue = oldValue.first?.toString() ?: "",
                        newValue = "[DELETED]",
                        changeType = "delete",
                        timestamp = System.currentTimeMillis(),
                        valueType = oldValue.second
                    )
                )
            }

            call.respondStoreOperation(success, "DataStore entry deleted successfully", "Failed to delete DataStore entry. Check logs for details.")
        } catch (e: Exception) {
            call.respondLensJson(OperationResponse(false, "Server error: ${e.message}"))
        }
    }

    post("/api/datastore/add") {
        try {
            val (fileName, key, rawValue, type) = call.receiveStoreRequest<EntryWrite>()
            val value = rawValue.asEntryValue()

            val result = DataStoreEditorService.addEntry(context, fileName, key, value, type)

            if (result.success) {
                // Track the addition
                DataStoreService.trackRecentChange(
                    context, DataStoreService.RecentChange(
                        fileName = fileName,
                        key = key,
                        oldValue = "[NEW]",
                        newValue = value,
                        changeType = "add",
                        timestamp = System.currentTimeMillis(),
                        valueType = type
                    )
                )
            }

            call.respondStoreOperation(result.success, "DataStore entry added successfully", result.error ?: "Failed to add DataStore entry")
        } catch (e: Exception) {
            call.respondLensJson(OperationResponse(false, "Server error: ${e.message}"))
        }
    }

    get("/api/datastore/recent-changes") {
        try {
            call.respondLensJson(DataStoreService.getRecentChanges(context))
        } catch (e: Exception) {
            LensLogger.e("DataStoreRoutes", "Unable to read recent changes", e)
            call.respondLensJson(emptyList<DataStoreService.RecentChange>())
        }
    }

    post("/api/datastore/clear-changes") {
        try {
            val success = DataStoreService.clearRecentChanges(context)
            call.respondLensJson(OperationResponse(success))
        } catch (e: Exception) {
            call.respondLensJson(OperationResponse(false, "Server error: ${e.message}"))
        }
    }

    post("/api/datastore/clear-all") {
        try {
            val (fileName) = call.receiveStoreRequest<StoreClear>()

            val success = DataStoreEditorService.clearAll(context, fileName)

            if (success) {
                // Track the clear
                DataStoreService.trackRecentChange(
                    context, DataStoreService.RecentChange(
                        fileName = fileName,
                        key = "[ALL KEYS]",
                        oldValue = "[CLEARED]",
                        newValue = "",
                        changeType = "delete",
                        timestamp = System.currentTimeMillis(),
                        valueType = "ALL"
                    )
                )
            }

            call.respondStoreOperation(success, "DataStore file cleared successfully", "Failed to clear DataStore file")
        } catch (e: Exception) {
            call.respondLensJson(OperationResponse(false, "Server error: ${e.message}"))
        }
    }

}
