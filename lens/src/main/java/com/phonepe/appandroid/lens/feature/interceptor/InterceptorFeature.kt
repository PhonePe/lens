package com.phonepe.appandroid.lens.feature.interceptor

import android.app.Application
import android.content.Context
import com.phonepe.appandroid.lens.feature.BuiltInFeatureIds
import com.phonepe.appandroid.lens.core.api.AssetLensWebBundle
import com.phonepe.appandroid.lens.feature.ManagedBuiltInFeature
import com.phonepe.appandroid.lens.feature.interceptor.routes.configureInterceptorRoutes
import io.ktor.server.routing.Route

internal class InterceptorFeature : ManagedBuiltInFeature {
    val manager = NetworkInterceptorManager()
    override val id = BuiltInFeatureIds.NETWORK_INTERCEPTOR
    override val description = "Create rules to mock network responses, add delays or return errors. Test loading states and failure handling without changing the backend."
    override val displayName = "Network Interceptor"
    override val icon = "🔀"
    override val webBundle = AssetLensWebBundle("networkinterceptor")

    override fun start(application: Application) = manager.initialize(application)

    override fun Route.configureRoutes(context: Context) {
        configureInterceptorRoutes(context, manager)
    }
}
