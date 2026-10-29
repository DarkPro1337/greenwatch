package io.github.darkpro1337.stats

import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.auth.Authentication
import io.ktor.server.auth.UserIdPrincipal
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.bearer
import io.ktor.server.cio.CIO
import io.ktor.server.engine.embeddedServer
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.response.respond
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import kotlinx.serialization.json.Json
import java.security.MessageDigest

internal fun Application.installStatusRoutes(
    snapshot: () -> StatusSnapshot,
    token: String,
) {
    install(Authentication) {
        bearer("stats") {
            realm = "greenwatch-stats"
            authenticate { credential ->
                if (constantTimeEquals(credential.token, token)) {
                    UserIdPrincipal("stats")
                } else {
                    null
                }
            }
        }
    }
    install(ContentNegotiation) {
        json(Json {
            encodeDefaults = true
            explicitNulls = true
        })
    }
    routing {
        authenticate("stats") {
            get("/status") {
                call.respond(snapshot())
            }
        }
    }
}

fun startStatusServer(
    host: String,
    port: Int,
    token: String,
    snapshot: () -> StatusSnapshot,
) {
    embeddedServer(CIO, host = host, port = port) {
        installStatusRoutes(snapshot, token)
    }.start(wait = false)
}

internal fun constantTimeEquals(provided: String, expected: String): Boolean =
    MessageDigest.isEqual(
        provided.toByteArray(Charsets.UTF_8),
        expected.toByteArray(Charsets.UTF_8),
    )
