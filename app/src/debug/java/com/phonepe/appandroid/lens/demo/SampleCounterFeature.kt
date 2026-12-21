package com.phonepe.appandroid.lens.demo

import android.content.Context
import com.phonepe.appandroid.lens.core.api.LensFeature
import io.ktor.server.response.respondRedirect
import io.ktor.server.routing.Route
import io.ktor.server.routing.post
import kotlinx.html.ButtonType
import kotlinx.html.FlowContent
import kotlinx.html.FormMethod
import kotlinx.html.button
import kotlinx.html.div
import kotlinx.html.form
import kotlinx.html.h1
import kotlinx.html.p
import java.util.concurrent.atomic.AtomicInteger

internal class SampleCounterFeature : LensFeature {
    override val id = "sample-counter"
    override val displayName = "Sample Counter"
    override val icon = "🔢"
    override val description = "Count clicks in the Android app from your browser. The counter resets when the app process stops."

    private val clicks = AtomicInteger()
    private val incrementPath = "/api/$id/increment"

    override fun Route.configureRoutes(context: Context) {
        post(incrementPath) {
            clicks.incrementAndGet()
            call.respondRedirect("/section/$id")
        }
    }

    override fun FlowContent.renderPage() {
        h1 { +displayName }
        div("stat-card") {
            div("stat-info") {
                p("stat-value") { +"Clicks: ${clicks.get()}" }
                p("stat-label") { +description }
            }
            form(action = incrementPath, method = FormMethod.post) {
                button(type = ButtonType.submit) { +"Count a click" }
            }
        }
    }
}
