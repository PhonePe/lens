package com.phonepe.appandroid.lens.feature.cache.routes

import android.content.Context
import com.phonepe.appandroid.lens.core.logging.LensLogger
import com.phonepe.appandroid.lens.core.files.resolveScopedFile
import com.phonepe.appandroid.lens.core.routing.ErrorResponse
import com.phonepe.appandroid.lens.core.routing.LensJson
import com.phonepe.appandroid.lens.core.routing.OperationResponse
import com.phonepe.appandroid.lens.core.routing.respondLensJson
import com.phonepe.appandroid.lens.feature.cache.service.CacheBrowserService
import io.ktor.http.ContentDisposition
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.receiveText
import io.ktor.server.response.header
import io.ktor.server.response.respondFile
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import java.io.FileNotFoundException
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException

@Serializable
private data class CacheFileList(
    val files: List<CacheBrowserService.CacheFileInfo>,
    val currentPath: String,
    val cacheDirectory: String
)

@Serializable
private data class CacheSearchResult(val files: List<CacheBrowserService.CacheFileInfo>, val query: String)
@Serializable
private data class CacheContent(val content: String, val path: String)
@Serializable
private data class CachePathRequest(val path: String? = null)

private suspend fun ApplicationCall.withCacheErrors(operation: suspend () -> Unit) {
    try {
        operation()
    } catch (error: CancellationException) {
        throw error
    } catch (error: SerializationException) {
        LensLogger.w("CacheBrowser", "Invalid cache JSON")
        respondLensJson(ErrorResponse("Invalid request body"), HttpStatusCode.BadRequest)
    } catch (error: IllegalArgumentException) {
        LensLogger.w("CacheBrowser", "Invalid cache request: ${error.message}")
        respondLensJson(ErrorResponse(error.message ?: "Invalid cache request"), HttpStatusCode.BadRequest)
    } catch (error: FileNotFoundException) {
        LensLogger.w("CacheBrowser", "Cache file not found: ${error.message}")
        respondLensJson(ErrorResponse("File not found"), HttpStatusCode.NotFound)
    } catch (error: Exception) {
        LensLogger.e("CacheBrowser", "Cache request failed", error)
        respondLensJson(ErrorResponse("Cache operation failed"), HttpStatusCode.InternalServerError)
    }
}

internal fun Route.configureCacheRoutes(context: Context) {
    get("/api/cache/list") {
        call.withCacheErrors {
            val path = call.request.queryParameters["path"].orEmpty()
            val files = CacheBrowserService.getAllCacheFiles(context, path)
            call.respondLensJson(CacheFileList(files, path, context.cacheDir.canonicalPath))
        }
    }

    get("/api/cache/stats") {
        call.withCacheErrors {
            call.respondLensJson(CacheBrowserService.getCacheStats(context))
        }
    }

    get("/api/cache/view") {
        call.withCacheErrors {
            val path = call.request.queryParameters["path"].orEmpty()
            require(path.isNotBlank()) { "A cache path is required" }
            val content = CacheBrowserService.getFileContent(context, path)
                ?: throw FileNotFoundException(path)
            call.respondLensJson(CacheContent(content, path))
        }
    }

    get("/api/cache/download") {
        call.withCacheErrors {
            val path = call.request.queryParameters["path"].orEmpty()
            require(path.isNotBlank()) { "A cache path is required" }
            val file = resolveScopedFile(context.cacheDir, path)
            if (!file.isFile) throw FileNotFoundException(path)
            call.response.header(
                HttpHeaders.ContentDisposition,
                ContentDisposition.Attachment.withParameter(ContentDisposition.Parameters.FileName, file.name).toString()
            )
            call.respondFile(file)
        }
    }

    post("/api/cache/delete") {
        call.withCacheErrors {
            val text = call.receiveText()
            val request = LensJson.decodeFromString<CachePathRequest?>(text.ifBlank { "null" })
            val path = request?.path
            require(!path.isNullOrBlank()) { "A cache path is required" }
            resolveScopedFile(context.cacheDir, path)
            if (!CacheBrowserService.deleteFile(context, path)) {
                call.respondLensJson(OperationResponse(false, "Failed to delete file"), HttpStatusCode.InternalServerError)
            } else {
                call.respondLensJson(OperationResponse(true))
            }
        }
    }

    post("/api/cache/clear-all") {
        call.withCacheErrors {
            if (!CacheBrowserService.clearAllCache(context)) {
                call.respondLensJson(OperationResponse(false, "Failed to clear cache"), HttpStatusCode.InternalServerError)
            } else {
                call.respondLensJson(OperationResponse(true))
            }
        }
    }

    get("/api/cache/search") {
        call.withCacheErrors {
            val query = call.request.queryParameters["query"].orEmpty()
            call.respondLensJson(CacheSearchResult(CacheBrowserService.searchFiles(context, query), query))
        }
    }
}
