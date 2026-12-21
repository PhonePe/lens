package com.phonepe.appandroid.lens.feature.vpntraffic.service

internal object TrafficRedactor {
    private const val REDACTED = "[REDACTED]"

    private val sensitiveHeaders = setOf(
        "authorization",
        "cookie",
        "set-cookie",
        "proxy-authorization",
        "x-api-key",
        "x-auth-token"
    )

    private val jsonSecret = Regex(
        """(?i)(\"(?:password|passcode|pin|token|secret|api[_-]?key|access[_-]?token|refresh[_-]?token)\"\s*:\s*)\"[^\"]*\""""
    )
    private val formSecret = Regex(
        """(?i)((?:^|[&?])(?:password|passcode|pin|token|secret|api[_-]?key|access[_-]?token|refresh[_-]?token)=)[^&\s]*"""
    )

    fun headers(values: Map<String, String>): Map<String, String> =
        values.mapValues { (name, value) ->
            if (name.lowercase() in sensitiveHeaders) REDACTED else value
        }

    fun body(value: String?): String? = value
        ?.replace(jsonSecret) { match -> match.groupValues[1] + "\"$REDACTED\"" }
        ?.replace(formSecret) { match -> match.groupValues[1] + REDACTED }
}
