package com.phonepe.appandroid.lens.feature.imagecache.routes

import android.content.Context
import com.phonepe.appandroid.lens.core.logging.LensLogger as Log
import com.phonepe.appandroid.lens.core.routing.LensJsonWithNulls
import com.phonepe.appandroid.lens.core.routing.respondLensJson
import com.phonepe.appandroid.lens.feature.imagecache.service.ImageCacheService
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.receiveParameters
import io.ktor.server.response.respondBytes
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

@Serializable
private data class ImageCacheResponse<T>(
    val success: Boolean,
    val data: T? = null,
    val errorCode: String? = null,
    val message: String? = null
)

private suspend fun ApplicationCall.imageError(message: String, status: HttpStatusCode) {
    val code = when (status) {
        HttpStatusCode.BadRequest -> "invalid_request"
        HttpStatusCode.NotFound -> "not_found"
        else -> "image_cache_error"
    }
    respondLensJson(
        ImageCacheResponse<JsonElement>(false, errorCode = code, message = message),
        status, LensJsonWithNulls
    )
}

private suspend inline fun <reified T : Any> ApplicationCall.imageResult(
    result: T,
    operationSucceeded: Boolean = true,
    errorMessage: String? = null
) {
    if (!operationSucceeded) {
        imageError(errorMessage ?: "Image cache operation failed", HttpStatusCode.InternalServerError)
        return
    }
    val response = ImageCacheResponse(success = true, data = result)
    respondLensJson(response, format = LensJsonWithNulls)
}

private suspend fun ApplicationCall.imageFailure(error: Exception) {
    Log.e("ImageCache", "Image cache request failed", error)
    imageError("Image cache operation failed", HttpStatusCode.InternalServerError)
}

internal data class ImagePagination(val page: Int, val pageSize: Int)

internal fun parseImagePagination(page: String?, pageSize: String?): ImagePagination? {
    val parsedPage = if (page == null) 0 else page.toIntOrNull() ?: return null
    val parsedSize = if (pageSize == null) 50 else pageSize.toIntOrNull() ?: return null
    return if (parsedPage >= 0 && parsedSize in 1..100) ImagePagination(parsedPage, parsedSize) else null
}

private suspend fun ApplicationCall.imagePagination(): ImagePagination? {
    val pagination = parseImagePagination(request.queryParameters["page"], request.queryParameters["pageSize"])
    if (pagination == null) {
        imageError("Page must be non-negative and pageSize must be between 1 and 100", HttpStatusCode.BadRequest)
    }
    return pagination
}

/**
 * Routes for ImageCache feature.
 */
internal fun Route.configureImageCacheRoutes(
    context: Context
) {
    // ==================== Image Cache API endpoints ====================

    // Get all cached images with pagination
    get("/api/imagecache/list") {
        try {
            val pagination = call.imagePagination() ?: return@get

            val result = ImageCacheService
                .getAllCachedImages(context, pagination.page, pagination.pageSize)

            call.imageResult(result)
        } catch (e: Exception) {
            call.imageFailure(e)
        }
    }

    // Get cached images filtered by library
    get("/api/imagecache/library/{library}") {
        try {
            val library = call.parameters["library"] ?: "all"
            val pagination = call.imagePagination() ?: return@get

            val result = ImageCacheService
                .getImagesByLibrary(context, library, pagination.page, pagination.pageSize)

            call.imageResult(result)
        } catch (e: Exception) {
            call.imageFailure(e)
        }
    }

    // Search cached images
    get("/api/imagecache/search") {
        try {
            val query = call.request.queryParameters["query"] ?: ""
            val pagination = call.imagePagination() ?: return@get

            val result = ImageCacheService
                .searchImages(context, query, pagination.page, pagination.pageSize)

            call.imageResult(result)
        } catch (e: Exception) {
            call.imageFailure(e)
        }

    }

    // Get cache statistics
    get("/api/imagecache/stats") {
        try {
            val result = ImageCacheService
                .getCacheStats(context)

            call.imageResult(result)
        } catch (e: Exception) {
            call.imageFailure(e)
        }
    }

    // Serve cached image file
    get("/api/imagecache/image") {
        try {
            val path = call.request.queryParameters["path"] ?: ""

            if (path.isEmpty()) {
                call.imageError("Path required", HttpStatusCode.BadRequest)
                return@get
            }

            val imageBytes = ImageCacheService
                .getImageBytes(context, path)

            if (imageBytes != null) {
                // Determine content type based on file extension or magic bytes
                val extension = java.io.File(path).extension.lowercase()
                val contentType = when (extension) {
                    "jpg", "jpeg" -> ContentType.Image.JPEG
                    "png" -> ContentType.Image.PNG
                    "gif" -> ContentType.Image.GIF
                    "webp" -> ContentType("image", "webp")
                    "bmp" -> ContentType("image", "bmp")
                    else -> ContentType.Application.OctetStream
                }

                call.respondBytes(imageBytes, contentType)
            } else {
                call.imageError("Image not found", HttpStatusCode.NotFound)
            }
        } catch (e: Exception) {
            call.imageFailure(e)
        }
    }

    // Get image metadata
    get("/api/imagecache/metadata") {
        try {
            val path = call.request.queryParameters["path"] ?: ""

            if (path.isEmpty()) {
                call.imageError("Path required", HttpStatusCode.BadRequest)
                return@get
            }

            val result = ImageCacheService
                .getImageMetadata(context, path)

            call.imageResult(result)
        } catch (e: ImageCacheService.ImageCachePathException) {
            call.imageError(e.message ?: "Image not found", HttpStatusCode.NotFound)
        } catch (e: Exception) {
            call.imageFailure(e)
        }
    }

    // Delete a specific cached image
    post("/api/imagecache/delete") {
        try {
            val params = call.receiveParameters()
            val path = params["path"] ?: ""

            if (path.isEmpty()) {
                call.imageError("Path required", HttpStatusCode.BadRequest)
                return@post
            }

            val result = ImageCacheService
                .deleteImage(context, path)

            call.imageResult(result, result.success, result.error)
        } catch (e: ImageCacheService.ImageCachePathException) {
            call.imageError(e.message ?: "Image not found", HttpStatusCode.NotFound)
        } catch (e: Exception) {
            call.imageFailure(e)
        }
    }

    // Clear cache for a specific library or all
    post("/api/imagecache/clear") {
        try {
            val params = call.receiveParameters()
            val library = params["library"] ?: "all"

            val result = ImageCacheService
                .clearLibraryCache(context, library)

            call.imageResult(result, result.success, result.error)
        } catch (e: Exception) {
            call.imageFailure(e)
        }
    }


}
