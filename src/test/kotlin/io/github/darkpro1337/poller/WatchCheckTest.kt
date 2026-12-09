package io.github.darkpro1337.poller

import io.github.darkpro1337.db.WatchRecord
import io.github.darkpro1337.greenhouse.dto.GreenhouseJob
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class WatchCheckTest {
    @Test
    fun `manual check fetches each board once`() = runTest {
        val watches = listOf(
            watch(1, "jetbrains"),
            watch(2, "acme"),
            watch(3, "jetbrains"),
        )
        val fetched = mutableListOf<String>()
        val reported = mutableListOf<Long>()

        checkBoards(
            watches = watches,
            listJobs = { token ->
                fetched += token
                listOf(job)
            },
            onMatch = { watch, matching ->
                reported += watch.id
                assertEquals(listOf(job.id), matching.map { it.id })
            },
            onError = { _, error -> error("unexpected: ${error.message}") },
        )

        assertEquals(listOf("jetbrains", "acme"), fetched)
        assertEquals(listOf(1L, 3L, 2L), reported)
    }

    @Test
    fun `cancellation from a board fetch is not reported as a watch failure`() = runTest {
        val errors = mutableListOf<Long>()
        assertFailsWith<CancellationException> {
            checkBoards(
                watches = listOf(watch(1, "jetbrains")),
                listJobs = { throw CancellationException("stopped") },
                onMatch = { _, _ -> },
                onError = { watch, _ -> errors += watch.id },
            )
        }
        assertTrue(errors.isEmpty())
    }

    private fun watch(id: Long, board: String) = WatchRecord(
        id = id,
        userId = 1L,
        boardToken = board,
        name = "w$id",
        createdAt = 0L,
        active = true,
        offices = emptyList(),
        metadata = emptyList(),
    )

    private val job = GreenhouseJob(
        id = 10L,
        title = "Role",
        absoluteUrl = "https://example.test/10",
    )
}
