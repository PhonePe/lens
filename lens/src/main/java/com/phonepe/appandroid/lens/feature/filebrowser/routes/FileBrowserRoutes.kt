package com.phonepe.appandroid.lens.feature.filebrowser.routes

import android.content.Context
import com.phonepe.appandroid.lens.feature.filebrowser.service.FileAccessPolicy
import com.phonepe.appandroid.lens.feature.filebrowser.service.StorageAccess
import com.phonepe.appandroid.lens.feature.filebrowser.service.StoragePermission
import com.phonepe.appandroid.lens.core.logging.LensLogger as Log
import com.phonepe.appandroid.lens.core.routing.LensJson
import com.phonepe.appandroid.lens.core.routing.MessageResponse
import com.phonepe.appandroid.lens.core.routing.OperationResponse
import com.phonepe.appandroid.lens.core.routing.respondLensJson
import io.ktor.http.ContentDisposition
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.forEachPart
import io.ktor.http.content.streamProvider
import io.ktor.server.request.receiveMultipart
import io.ktor.server.request.receiveParameters
import io.ktor.server.request.receiveText
import io.ktor.server.response.header
import io.ktor.server.response.respondFile
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.ByteArrayOutputStream
import java.io.InputStream

@Serializable
private data class FileLocation(
    val id: String, val label: String, val icon: String, val path: String,
    val requiresPermission: Boolean, val accessible: Boolean
)

@Serializable
private data class FileLocations(
    val defaultPath: String, val locations: List<FileLocation>, val permission: StoragePermission, val success: Boolean = true
)

@Serializable
private data class FileSpace(
    val totalSpace: Long, val availableSpace: Long, val usedSpace: Long, val success: Boolean = true
)

@Serializable
private data class BrowserFile(
    val name: String, val path: String, val isDirectory: Boolean, val size: Long, val childCount: Int,
    val lastModified: Long, val canRead: Boolean, val canWrite: Boolean
)

@Serializable
private data class FileListing(
    val currentPath: String, val parentPath: String, val canWrite: Boolean, val files: List<BrowserFile>,
    val totalFiles: Int = files.size, val success: Boolean = true
)

@Serializable
private data class FileAccessError(
    val code: String, val error: String, val path: String? = null, val permission: StoragePermission? = null,
    val success: Boolean = false
)

@Serializable
private data class FileUpload(val success: Boolean, val fileName: String, val fileSize: Long, val message: String)

/** Routes for the File Browser feature. */
internal fun Route.configureFileBrowserRoutes(context: Context) {
    val policy = FileAccessPolicy(context)

    get("/api/files/permission-status") {
        call.respondLensJson(StorageAccess.status(context).copy(success = true))
    }

    post("/api/files/request-permission") {
        val body = try {
            LensJson.decodeFromString<JsonObject>(call.receiveText())
        } catch (e: SerializationException) {
            call.respondLensJson(OperationResponse(false, "Invalid JSON request"), HttpStatusCode.BadRequest)
            return@post
        }
        val openSettings = (body["appSettings"] as? JsonPrimitive)?.content.equals("true", ignoreCase = true)
        call.respondLensJson(StorageAccess.request(context, openAppSettings = openSettings))
    }

    get("/api/files/locations") {
        val granted = StorageAccess.hasSharedAccess(context)
        val locations = policy.locations().map { location ->
            FileLocation(
                location.id, location.label, location.icon, location.dir.absolutePath,
                location.shared, !location.shared || granted
            )
        }
        call.respondLensJson(FileLocations(policy.defaultRoot.absolutePath, locations, StorageAccess.status(context)))
    }

    get("/api/files/storage-info") {
        val path = call.request.queryParameters["path"] ?: policy.defaultRoot.path
        val dir = policy.resolve(path)
        if (dir == null) {
            call.respondLensJson(OperationResponse(false, "Location is outside the allowed storage"), HttpStatusCode.Forbidden)
            return@get
        }
        try {
            val statFs = android.os.StatFs(dir.absolutePath)
            call.respondLensJson(FileSpace(statFs.totalBytes, statFs.availableBytes, statFs.totalBytes - statFs.availableBytes))
        } catch (e: Exception) {
            Log.e("FileBrowser", "Failed to get storage information", e)
            call.respondLensJson(OperationResponse(false, "Error getting storage info: ${e.message}"), HttpStatusCode.InternalServerError)
        }
    }

    get("/api/files/list") {
        val path = call.request.queryParameters["path"] ?: policy.defaultRoot.path
        val dir = when (val access = policy.access(path)) {
            is FileAccessPolicy.Access.Allowed -> access.file
            is FileAccessPolicy.Access.NeedsPermission -> {
                call.respondLensJson(
                    FileAccessError(
                        "permission_required", "Storage permission is required to browse device storage",
                        access.file.absolutePath, StorageAccess.status(context)
                    ),
                    HttpStatusCode.Forbidden
                )
                return@get
            }
            FileAccessPolicy.Access.Denied -> {
                call.respondLensJson(
                    FileAccessError("outside_allowed", "This location is outside the app's storage and device storage"),
                    HttpStatusCode.Forbidden
                )
                return@get
            }
        }

        if (!dir.exists() || !dir.isDirectory) {
            call.respondLensJson(FileAccessError("not_found", "Folder does not exist: ${dir.absolutePath}"), HttpStatusCode.NotFound)
            return@get
        }

        val listed = dir.listFiles()
        if (listed == null) {
            call.respondLensJson(
                FileAccessError("unreadable", "Android does not allow this app to read ${dir.absolutePath}"),
                HttpStatusCode.Forbidden
            )
            return@get
        }

        val files = listed.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))
        val parent = dir.parentFile?.takeIf { !policy.isRoot(dir) && policy.resolve(it.path) != null }
        val rows = files.map { file ->
            BrowserFile(
                file.name, file.absolutePath, file.isDirectory, if (file.isFile) file.length() else 0,
                if (file.isDirectory) file.list()?.size ?: -1 else 0,
                file.lastModified(), file.canRead(), file.canWrite()
            )
        }
        call.respondLensJson(FileListing(dir.absolutePath, parent?.absolutePath.orEmpty(), dir.canWrite(), rows))
    }

    get("/api/files/download") {
        val file = policy.resolve(call.request.queryParameters["path"] ?: "")
        if (file == null || !file.exists() || !file.isFile || !file.canRead()) {
            call.respondLensJson(OperationResponse(false, "File not found or not readable"), HttpStatusCode.NotFound)
            return@get
        }
        try {
            call.response.header(
                HttpHeaders.ContentDisposition,
                ContentDisposition.Attachment.withParameter(ContentDisposition.Parameters.FileName, file.name).toString()
            )
            call.respondFile(file)
        } catch (e: Exception) {
            Log.e("FileBrowser", "Failed to download file", e)
            call.respondLensJson(OperationResponse(false, "Error downloading file"), HttpStatusCode.InternalServerError)
        }
    }

    post("/api/files/upload") {
        val uploadDir = policy.resolve(call.request.queryParameters["path"] ?: policy.defaultRoot.path)
        if (uploadDir == null || !uploadDir.isDirectory || !uploadDir.canWrite()) {
            call.respondLensJson(OperationResponse(false, "This folder is not writable"), HttpStatusCode.Forbidden)
            return@post
        }
        try {
            var uploadedFileName: String? = null
            var uploadedFileSize = 0L
            call.receiveMultipart().forEachPart { part ->
                if (part is io.ktor.http.content.PartData.FileItem) {
                    val fileName = part.originalFileName ?: "upload_${System.currentTimeMillis()}"
                    val saveFile = policy.child(uploadDir, fileName) ?: throw IllegalArgumentException("Invalid file name")
                    val bytes = part.streamProvider().use { it.readBytesLimited(MAX_UPLOAD_BYTES + 1) }
                    require(bytes.size <= MAX_UPLOAD_BYTES) { "File exceeds the 10 MB upload limit" }
                    saveFile.writeBytes(bytes)
                    uploadedFileName = fileName
                    uploadedFileSize = bytes.size.toLong()
                }
                part.dispose()
            }
            val name = uploadedFileName
            call.respondLensJson(
                FileUpload(name != null, name.orEmpty(), uploadedFileSize, if (name != null) "Uploaded $name" else "No file uploaded"),
                if (name != null) HttpStatusCode.OK else HttpStatusCode.BadRequest
            )
        } catch (e: Exception) {
            Log.e("FileBrowser", "Failed to upload file", e)
            call.respondLensJson(OperationResponse(false, "Upload failed: ${e.message}"), HttpStatusCode.BadRequest)
        }
    }

    post("/api/files/delete") {
        val file = policy.resolve(call.receiveParameters()["path"] ?: "")
        val error = when {
            file == null || !file.exists() -> "File not found"
            policy.isRoot(file) -> "Storage roots can't be deleted"
            !file.canWrite() -> "Permission denied"
            else -> {
                val success = try {
                    if (file.isDirectory) file.deleteRecursively() else file.delete()
                } catch (e: Exception) {
                    Log.e("FileBrowser", "Failed to delete file", e)
                    false
                }
                if (success) {
                    call.respondLensJson(MessageResponse(true, "Deleted ${file.name}"))
                    return@post
                }
                "Failed to delete"
            }
        }
        call.respondLensJson(OperationResponse(false, error), HttpStatusCode.BadRequest)
    }
}

private const val MAX_UPLOAD_BYTES = 10 * 1024 * 1024

private fun InputStream.readBytesLimited(limit: Int): ByteArray {
    val output = ByteArrayOutputStream(minOf(limit, DEFAULT_BUFFER_SIZE))
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    var remaining = limit
    while (remaining > 0) {
        val count = read(buffer, 0, minOf(buffer.size, remaining))
        if (count < 0) break
        output.write(buffer, 0, count)
        remaining -= count
    }
    return output.toByteArray()
}

