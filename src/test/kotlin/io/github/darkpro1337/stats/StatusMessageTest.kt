package io.github.darkpro1337.stats

import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class StatusMessageTest {
    @Test
    fun `renders readable sections and a local telegram time`() {
        val snapshot = StatusSnapshot(
            version = 1,
            uptimeSeconds = 516792,
            process = ProcessStats(heapUsedBytes = 69_150_552, databaseBytes = 53_248),
            inventory = InventoryStats(users = 2, activeWatches = 2, boards = 1, seenJobs = 108),
            lastPoll = LastPollStats(
                at = "2026-11-04T20:34:15.655060751Z",
                durationMs = 558,
                ok = true,
                boardsFailed = 0,
                notifications = 0,
            ),
            today = UsageWindow(commands = mapOf("stats" to 2), pollsOk = 124),
            sinceStart = UsageWindow(commands = mapOf("stats" to 6), pollsOk = 861),
            telegramPollingErrors = 8,
        )

        val text = snapshot.toAdminMessage(ZoneOffset.ofHours(4))

        assertTrue(text.contains("Uptime: 143 hours, 33 minutes, and 12 seconds"))
        assertTrue(text.contains("Heap: 65.95 MiB"))
        assertTrue(text.contains("Database: 52 KiB"))
        assertTrue(
            text.contains(
                "<tg-time unix=\"1793824455\" format=\"dT\">05.11.2026 00:34:15</tg-time>",
            ),
        )
        assertTrue(text.contains("<blockquote><b>Today</b>"))
        assertTrue(text.contains("/stats — 2"))
        assertTrue(text.contains("Polls: 124 ok, 0 failed"))
        assertEquals("1 hour and 1 second", formatUptime(3601))
        assertEquals("0 seconds", formatUptime(0))
    }
}
