package com.phonepe.appandroid.lens.feature.datastore

import android.content.Context
import com.phonepe.appandroid.lens.feature.BuiltInFeatureIds
import com.phonepe.appandroid.lens.core.api.AssetLensWebBundle
import com.phonepe.appandroid.lens.core.api.LensFeature
import com.phonepe.appandroid.lens.feature.datastore.routes.configureDataStoreRoutes
import io.ktor.server.routing.Route

internal object DataStoreFeature : LensFeature {
    override val id = BuiltInFeatureIds.DATA_STORE
    override val description = "Inspect Preferences DataStore files and their typed values. Add, edit or remove entries and review recent changes."
    override val displayName = "DataStore"
    override val icon = "🗃️"
    override val webBundle = AssetLensWebBundle("datastore")

    override fun Route.configureRoutes(context: Context) {
        configureDataStoreRoutes(context)
    }
}
