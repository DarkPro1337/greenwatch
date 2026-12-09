package io.github.darkpro1337.poller

import io.github.darkpro1337.db.DatabaseFactory
import io.github.darkpro1337.db.WatchRecord
import io.github.darkpro1337.db.WatchRepository
import io.github.darkpro1337.greenhouse.GreenhouseClient
import io.github.darkpro1337.greenhouse.dto.GreenhouseJob
import io.github.darkpro1337.stats.StatsRegistry
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes

class JobPollerTest {
    private lateinit var dbFile: File
    private lateinit var repo: WatchRepository
    private lateinit var stats: StatsRegistry
    private lateinit var client: GreenhouseClient

    @BeforeTest
    fun setUp() {
        dbFile = File.createTempFile("greenwatch-poller", ".db")
        DatabaseFactory.init(dbFile.absolutePath)
        repo = WatchRepository()
        stats = StatsRegistry(dbFile.absolutePath)
        client = GreenhouseClient(
            HttpClient(MockEngine) {
                engine {
                    addHandler { respond("{}", HttpStatusCode.OK) }
                }
            },
            baseUrl = "https://example.test/v1/boards",
        )
    }

    @AfterTest
    fun tearDown() {
        client.close()
        dbFile.delete()
        File(dbFile.absolutePath + "-wal").delete()
        File(dbFile.absolutePath + "-shm").delete()
    }

    @Test
    fun `failed send does not mark the job and still keeps later successes`() = runTest {
        val watch = createWatch()
        val sender = JobSender { _, job -> if (job.id == 2L) "telegram 429" else null }

        val sent = poller(sender).deliverMatching(watch, listOf(job(1), job(2), job(3)))

        assertEquals(2, sent)
        assertEquals(setOf(1L, 3L), repo.seenJobIds(watch.id))
        assertEquals(2, stats.snapshot().sinceStart.notifications)
    }

    @Test
    fun `successful sends stay marked when a later send throws`() = runTest {
        val watch = createWatch()
        val sender = JobSender { _, job ->
            if (job.id == 3L) error("socket closed") else null
        }

        assertFailsWith<IllegalStateException> {
            poller(sender).deliverMatching(watch, listOf(job(1), job(2), job(3)))
        }

        assertEquals(setOf(1L, 2L), repo.seenJobIds(watch.id))
        assertEquals(2, stats.snapshot().sinceStart.notifications)
    }

    @Test
    fun `duplicate job ids produce one notification`() = runTest {
        val watch = createWatch()
        var sends = 0
        val sender = JobSender { _, _ ->
            sends += 1
            null
        }
        val duplicate = job(5)

        val sent = poller(sender).deliverMatching(watch, listOf(duplicate, duplicate))

        assertEquals(1, sent)
        assertEquals(1, sends)
        assertEquals(setOf(5L), repo.seenJobIds(watch.id))
    }

    @Test
    fun `overlapping deliveries of one watch do not notify twice`() = runTest {
        val watch = createWatch()
        val firstHoldingSend = CompletableDeferred<Unit>()
        val releaseFirst = CompletableDeferred<Unit>()
        var sends = 0
        val sender = JobSender { _, _ ->
            sends += 1
            if (sends == 1) {
                firstHoldingSend.complete(Unit)
                releaseFirst.await()
            }
            null
        }
        val poller = poller(sender)
        val opening = job(9)

        val first = async { poller.deliverMatching(watch, listOf(opening)) }
        firstHoldingSend.await()
        val second = async { poller.deliverMatching(watch, listOf(opening)) }
        yield()
        releaseFirst.complete(Unit)

        assertEquals(1, first.await())
        assertEquals(0, second.await())
        assertEquals(1, sends)
        assertEquals(setOf(9L), repo.seenJobIds(watch.id))
        assertEquals(1, stats.snapshot().sinceStart.notifications)
    }

    private fun poller(sender: JobSender) = JobPoller(
        greenhouseClient = client,
        watchRepository = repo,
        sender = sender,
        scope = CoroutineScope(SupervisorJob()),
        interval = 10.minutes,
        stats = stats,
    )

    private fun createWatch(): WatchRecord = repo.createWatch(
        userId = 1L,
        boardToken = "jetbrains",
        name = "Test",
        offices = emptyList(),
        metadata = emptyList(),
    )

    private fun job(id: Long) = GreenhouseJob(
        id = id,
        title = "Role $id",
        absoluteUrl = "https://example.test/$id",
    )
}
