package io.github.darkpro1337.stats

import io.github.darkpro1337.db.DatabaseFactory
import io.github.darkpro1337.db.WatchRepository
import io.github.darkpro1337.db.tables.DailyMetricsTable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.jetbrains.exposed.sql.selectAll
import org.jetbrains.exposed.sql.transactions.transaction
import java.io.File
import java.time.Instant
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds

class StatsRegistryTest {
    private lateinit var dbFile: File

    @BeforeTest
    fun setUp() {
        dbFile = File.createTempFile("greenwatch-stats", ".db")
        DatabaseFactory.init(dbFile.absolutePath)
    }

    @AfterTest
    fun tearDown() {
        dbFile.delete()
        File(dbFile.absolutePath + "-wal").delete()
        File(dbFile.absolutePath + "-shm").delete()
    }

    @Test
    fun `increments today and since start, then drops buckets older than 30 days`() {
        var now = Instant.parse("2026-09-28T12:00:00Z")
        val registry = StatsRegistry(dbFile.absolutePath, clock = { now })

        registry.increment(Metrics.command("add"))
        now = Instant.parse("2026-09-29T12:00:00Z")
        registry.increment(Metrics.command("list"), delta = 2)
        now = Instant.parse("2026-10-29T12:00:00Z")
        registry.increment(Metrics.command("check"))

        assertEquals(setOf("2026-09-29", "2026-10-29"), storedDays())

        val snapshot = registry.snapshot()
        assertEquals(1, snapshot.version)
        assertEquals(0, snapshot.today.commands.getValue("add"))
        assertEquals(0, snapshot.today.commands.getValue("list"))
        assertEquals(1, snapshot.today.commands.getValue("check"))
        assertEquals(1, snapshot.sinceStart.commands.getValue("add"))
        assertEquals(2, snapshot.sinceStart.commands.getValue("list"))
        assertEquals(1, snapshot.sinceStart.commands.getValue("check"))
        assertEquals(Metrics.commandNames, snapshot.today.commands.keys.toList())

        val restarted = StatsRegistry(dbFile.absolutePath, clock = { now })
        val afterRestart = restarted.snapshot()
        assertEquals(0, afterRestart.sinceStart.commands.getValue("check"))
        assertEquals(1, afterRestart.today.commands.getValue("check"))
    }

    @Test
    fun `snapshot counts inventory without ids and keeps polling errors out of daily buckets`() {
        val userId = 424242424242L
        val board = "zzboardtokenzz"
        val repo = WatchRepository()
        val first = repo.createWatch(userId, board, "one", emptyList(), emptyList())
        repo.createWatch(userId, board, "two", emptyList(), emptyList())
        repo.markSeen(first.id, listOf(7L))

        var now = Instant.parse("2026-10-29T00:00:00Z")
        val registry = StatsRegistry(dbFile.absolutePath, clock = { now })
        registry.increment(Metrics.NOTIFICATIONS, delta = 3)
        registry.recordPoll(
            duration = 15.milliseconds,
            ok = true,
            boardsFailed = 1,
            notifications = 3,
        )
        registry.recordPollingError()
        registry.recordPollingError()
        now = Instant.parse("2026-10-29T00:00:01Z")

        val snapshot = registry.snapshot()
        assertEquals(1, snapshot.inventory.users)
        assertEquals(2, snapshot.inventory.activeWatches)
        assertEquals(1, snapshot.inventory.boards)
        assertEquals(1, snapshot.inventory.seenJobs)
        assertEquals(3, snapshot.today.notifications)
        assertEquals(1, snapshot.today.pollsOk)
        assertEquals(0, snapshot.today.pollsFailed)
        assertEquals(3, snapshot.sinceStart.notifications)
        assertEquals(2, snapshot.telegramPollingErrors)
        assertEquals("2026-10-29T00:00:00Z", snapshot.lastPoll?.at)
        assertEquals(15, snapshot.lastPoll?.durationMs)
        assertEquals(true, snapshot.lastPoll?.ok)
        assertEquals(1, snapshot.lastPoll?.boardsFailed)
        assertEquals(3, snapshot.lastPoll?.notifications)
        assertTrue(snapshot.process.databaseBytes > 0)
        assertTrue(snapshot.uptimeSeconds >= 1)

        val encoded = json.encodeToString(snapshot)
        val root = json.parseToJsonElement(encoded).jsonObject
        assertFalse(encoded.contains(userId.toString()))
        assertFalse(encoded.contains(board))
        assertEquals(
            setOf(
                "version",
                "uptimeSeconds",
                "process",
                "inventory",
                "lastPoll",
                "today",
                "sinceStart",
                "telegramPollingErrors",
            ),
            root.keys,
        )
        assertEquals(
            setOf("users", "activeWatches", "boards", "seenJobs"),
            root.getValue("inventory").jsonObject.keys,
        )
        assertTrue(storedMetrics().none { it == "telegram.polling_error" })
        assertFailsWith<IllegalArgumentException> {
            registry.increment("user.$userId")
        }
    }

    private fun storedDays(): Set<String> = transaction {
        DailyMetricsTable.selectAll().map { it[DailyMetricsTable.day] }.toSet()
    }

    private fun storedMetrics(): Set<String> = transaction {
        DailyMetricsTable.selectAll().map { it[DailyMetricsTable.metric] }.toSet()
    }

    companion object {
        private val json = Json { encodeDefaults = true }
    }
}
