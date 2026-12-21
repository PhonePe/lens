package com.phonepe.appandroid.lens.feature.filebrowser

import android.content.Context
import com.phonepe.appandroid.lens.feature.BuiltInFeatureIds
import com.phonepe.appandroid.lens.core.api.AssetLensWebBundle
import com.phonepe.appandroid.lens.core.api.LensFeature
import com.phonepe.appandroid.lens.feature.filebrowser.routes.configureFileBrowserRoutes
import io.ktor.server.routing.Route

internal object FileBrowserFeature : LensFeature {
    override val id = BuiltInFeatureIds.FILE_BROWSER
    override val description = "Explore app files and accessible device storage. Preview, download or upload files to inspect data and prepare test scenarios."
    override val displayName = "File Browser"
    override val icon = "📂"
    override val webBundle = AssetLensWebBundle("filebrowser")

    override fun Route.configureRoutes(context: Context) {
        configureFileBrowserRoutes(context)
    }
}
