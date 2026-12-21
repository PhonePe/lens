package com.phonepe.appandroid.lens.feature.database

import android.content.Context
import com.phonepe.appandroid.lens.feature.BuiltInFeatureIds
import com.phonepe.appandroid.lens.core.api.AssetLensWebBundle
import com.phonepe.appandroid.lens.core.api.LensFeature
import com.phonepe.appandroid.lens.feature.database.routes.configureDatabaseRoutes
import io.ktor.server.routing.Route

internal object DatabaseFeature : LensFeature {
    override val id = BuiltInFeatureIds.DATABASE
    override val description = "Browse Room/SQLite database files, inspect and edit stored records, and run explicitly confirmed SQL queries and batches."
    override val displayName = "Database"
    override val icon = "🗄️"
    override val webBundle = AssetLensWebBundle("database")

    override fun Route.configureRoutes(context: Context) {
        configureDatabaseRoutes(context)
    }
}
