package com.phonepe.appandroid.lens.feature.database.routes

import android.content.Context
import io.ktor.server.routing.Route

/**
 * Registers the Database API route groups.
 */
internal fun Route.configureDatabaseRoutes(context: Context) {
    configureDatabaseReadRoutes(context)
    configureDatabaseWriteRoutes(context)
    configureDatabaseHistoryRoutes(context)
    configureDatabaseBatchRoutes(context)
}
