package com.phonepe.appandroid.lens.core.routing

import android.content.Context
import com.phonepe.appandroid.lens.core.api.LensFeatureRegistry
import com.phonepe.appandroid.lens.core.api.LensOptions
import com.phonepe.appandroid.lens.core.auth.LensAuthGate
import com.phonepe.appandroid.lens.core.auth.LensAuthManager
import com.phonepe.appandroid.lens.core.auth.configureAuthRoutes
import com.phonepe.appandroid.lens.core.auth.installLensAuthGate
import com.phonepe.appandroid.lens.core.logging.LensLogger as Log
import com.phonepe.appandroid.lens.core.runtime.LensAdbPort
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.application.call
import io.ktor.server.request.httpMethod
import io.ktor.server.request.uri
import io.ktor.server.routing.routing

/**
 * Everything the Lens HTTP server does: request logging, the auth gate, Lens's own routes, auth
 * and health routes, then the routes of every registered feature.
 *
 * @param context the application context
 * @param port the port the server is bound to
 * @param deviceIp the device's current IP, read when an analytics event is sent
 * @param onAdbBrowserPort receives the computer port a desktop browser used through `adb forward`
 */
internal fun Application.lensServerModule(
    context: Context,
    options: LensOptions,
    auth: LensAuthManager,
    port: Int,
    deviceIp: () -> String,
    onAdbBrowserPort: (Int) -> Unit = {}
) {
    intercept(ApplicationCallPipeline.Monitoring) {
        val remoteHost = call.request.local.remoteHost
        Log.d("Lens", "Request: ${call.request.httpMethod.value} ${call.request.uri} from $remoteHost")
        if (LensAuthGate.isLocalhost(remoteHost)) {
            LensAdbPort.fromRequest(call.request.headers["Host"], call.request.headers["User-Agent"])
                ?.let(onAdbBrowserPort)
        }
    }

    installLensAuthGate(options.requirePinForAdb, auth)

    routing {
        configureLensCoreRoutes(context, options, deviceIp)
        configureAuthRoutes(context, auth)
        configureHealthCheckRoutes(port)
        for (feature in LensFeatureRegistry.features) {
            with(feature) { configureRoutes(context) }
        }
    }
}
