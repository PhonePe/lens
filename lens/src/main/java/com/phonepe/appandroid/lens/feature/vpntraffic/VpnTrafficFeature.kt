package com.phonepe.appandroid.lens.feature.vpntraffic

import android.content.Context
import com.phonepe.appandroid.lens.feature.BuiltInFeatureIds
import com.phonepe.appandroid.lens.core.api.AssetLensWebBundle
import com.phonepe.appandroid.lens.core.api.LensFeature
import com.phonepe.appandroid.lens.feature.vpntraffic.routes.configureVpnTrafficRoutes
import io.ktor.server.routing.Route

internal object VpnTrafficFeature : LensFeature {
    override val id = BuiltInFeatureIds.VPN_TRAFFIC
    override val description = "Capture app network traffic and inspect connection details. Review requests, responses and timing where available to investigate API issues."
    override val displayName = "Network Traffic"
    override val icon = "🌐"
    override val webBundle = AssetLensWebBundle("vpntraffic")

    override fun Route.configureRoutes(context: Context) {
        configureVpnTrafficRoutes(context)
    }
}
