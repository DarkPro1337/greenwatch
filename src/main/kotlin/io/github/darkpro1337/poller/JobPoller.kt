package io.github.darkpro1337.poller

import io.github.darkpro1337.db.WatchRecord
import io.github.darkpro1337.db.WatchRepository
import io.github.darkpro1337.greenhouse.GreenhouseClient
import io.github.darkpro1337.greenhouse.JobMatcher
import io.github.darkpro1337.greenhouse.dto.GreenhouseJob
import io.github.darkpro1337.logger
import io.github.darkpro1337.net.isTransientNetworkFailure
import io.github.darkpro1337.stats.Metrics
import io.github.darkpro1337.stats.StatsRegistry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.nanoseconds

class JobPoller(
    private val greenhouseClient: GreenhouseClient,
    private val watchRepository: WatchRepository,
    private val sender: JobSender,
    private val scope: CoroutineScope,
    private val interval: Duration,
    private val stats: StatsRegistry,
) {
    private val log = logger()
    private val watchLocks = Array(WATCH_LOCK_STRIPES) { Mutex() }

    fun start() {
        scope.launch {
            delay(5_000.milliseconds)
            while (isActive) {
                val progress = PollProgress()
                val startedNanos = System.nanoTime()
                val outcome = try {
                    pollOnce(progress)
                    Result.success(Unit)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    log.error("JobPoller error: {}", e.message, e)
                    Result.failure(e)
                }
                runCatching {
                    stats.recordPoll(
                        duration = (System.nanoTime() - startedNanos).nanoseconds,
                        ok = outcome.isSuccess,
                        boardsFailed = progress.boardsFailed,
                        notifications = progress.notifications,
                    )
                }.onFailure { log.error("Failed to record poll stats: {}", it.message) }

                delay(interval)
            }
        }
    }

    suspend fun pollOnce(progress: PollProgress = PollProgress()) {
        val watches = watchRepository.listActiveWatches()
        if (watches.isEmpty()) return

        val byBoard = watches.groupBy { it.boardToken }
        byBoard.forEach { (boardToken, boardWatches) ->
            val jobs = try {
                greenhouseClient.listJobs(boardToken, content = true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                progress.boardsFailed += 1
                if (isTransientNetworkFailure(e)) {
                    log.warn("Failed to fetch board {}: {}", boardToken, e.message)
                } else {
                    log.error("Failed to fetch board {}: {}", boardToken, e.message, e)
                }
                return@forEach
            }

            boardWatches.forEach { watch ->
                val matching = JobMatcher.filter(jobs, watch.toFilters())
                progress.notifications += deliverMatching(watch, matching)
            }
        }
    }

    suspend fun deliverMatching(watch: WatchRecord, matching: List<GreenhouseJob>): Int {
        if (matching.isEmpty()) return 0
        return lockFor(watch.id).withLock {
            val seen = watchRepository.seenJobIds(watch.id).toMutableSet()
            val delivered = ArrayList<Long>()
            try {
                for (job in matching) {
                    if (job.id in seen) continue
                    val error = sender.send(watch, job)
                    if (error != null) {
                        log.warn(
                            "Failed to notify watch {} about job {}: {}",
                            watch.id,
                            job.id,
                            error,
                        )
                        continue
                    }
                    seen += job.id
                    delivered += job.id
                }
            } finally {
                if (delivered.isNotEmpty()) {
                    watchRepository.markSeen(watch.id, delivered)
                    runCatching { stats.increment(Metrics.NOTIFICATIONS, delivered.size.toLong()) }
                        .onFailure { log.warn("Failed to record notifications: {}", it.message) }
                }
            }
            delivered.size
        }
    }

    private fun lockFor(watchId: Long): Mutex =
        watchLocks[(watchId.hashCode() and Int.MAX_VALUE) % watchLocks.size]

    private companion object {
        const val WATCH_LOCK_STRIPES = 64
    }
}

class PollProgress {
    var boardsFailed: Int = 0
    var notifications: Int = 0
}
