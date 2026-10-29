package io.github.darkpro1337.stats

import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals

class StatusRoutesTest {
    @Test
    fun `status requires the bearer token and returns version 1`() = testApplication {
        application {
            installStatusRoutes(snapshot = { sampleSnapshot() }, token = "secret")
        }

        val missing = client.get("/status")
        assertEquals(HttpStatusCode.Unauthorized, missing.status)

        val wrong = client.get("/status") {
            bearerAuth("nope")
        }
        assertEquals(HttpStatusCode.Unauthorized, wrong.status)

        val ok = client.get("/status") {
            bearerAuth("secret")
        }
        assertEquals(HttpStatusCode.OK, ok.status)
        val snapshot = Json.decodeFromString<StatusSnapshot>(ok.bodyAsText())
        assertEquals(1, snapshot.version)
    }

    private fun sampleSnapshot() = StatusSnapshot(
        version = 1,
        uptimeSeconds = 5,
        process = ProcessStats(heapUsedBytes = 1, databaseBytes = 2),
        inventory = InventoryStats(users = 0, activeWatches = 0, boards = 0, seenJobs = 0),
        lastPoll = null,
        today = UsageWindow(),
        sinceStart = UsageWindow(),
        telegramPollingErrors = 0,
    )
}
