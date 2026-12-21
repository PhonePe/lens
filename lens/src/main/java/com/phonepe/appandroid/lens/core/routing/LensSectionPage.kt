package com.phonepe.appandroid.lens.core.routing

import com.phonepe.appandroid.lens.core.api.LensFeatureRegistry
import kotlinx.html.HTML
import kotlinx.html.a
import kotlinx.html.body
import kotlinx.html.div
import kotlinx.html.h1
import kotlinx.html.head
import kotlinx.html.id
import kotlinx.html.lang
import kotlinx.html.link
import kotlinx.html.main
import kotlinx.html.meta
import kotlinx.html.nav
import kotlinx.html.p
import kotlinx.html.script
import kotlinx.html.title

/**
 * Page shell for features that still implement [com.phonepe.appandroid.lens.core.api.LensFeature.renderPage]
 * instead of shipping a web bundle. It uses the same sidebar markup and `navigation.js` as the
 * lens-web pages, so there is a single sidebar implementation.
 */
internal fun HTML.renderLensSectionPage(sectionName: String) {
    val feature = LensFeatureRegistry.getFeature(sectionName)
    lang = "en"
    head {
        meta(charset = "UTF-8")
        meta(name = "viewport", content = "width=device-width, initial-scale=1.0")
        title { +"LENS - ${feature?.displayName ?: "Section Not Found"}" }
        link { rel = "stylesheet"; href = "/assets/core/lens.css" }
        script(src = "/assets/core/navigation.js") { attributes["defer"] = "" }
    }
    body {
        attributes["data-feature"] = sectionName
        nav("sidebar") {
            id = "lensSidebar"
            attributes["aria-label"] = "Lens features"
            div("sidebar-header") { a(href = "/") { +"🔍 LENS" } }
        }
        main("content") {
            if (feature != null) {
                with(feature) { renderPage() }
            } else {
                h1 { +"Section Not Found" }
                p { +"The section '$sectionName' does not exist." }
            }
        }
    }
}
