package io.github.darkpro1337.poller

import com.github.kotlintelegrambot.Bot
import com.github.kotlintelegrambot.entities.ChatId
import com.github.kotlintelegrambot.entities.LinkPreviewOptions
import com.github.kotlintelegrambot.entities.ParseMode
import io.github.darkpro1337.bot.JobFormatter
import io.github.darkpro1337.db.WatchRecord
import io.github.darkpro1337.db.WatchRepository
import io.github.darkpro1337.greenhouse.GreenhouseClient
import io.github.darkpro1337.greenhouse.JobMatcher
import io.github.darkpro1337.greenhouse.dto.GreenhouseJob
import io.github.darkpro1337.logger
import io.github.darkpro1337.net.isTransientNetworkFailure
import io.github.darkpro1337.stats.Metrics
import io.github.darkpro1337.stats.StatsRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.nanoseconds

class JobPoller(
    private val greenhouseClient: GreenhouseClient,
    private val watchRepository: WatchRepository,
    private val bot: Bot,
    private val scope: CoroutineScope,
    private val interval: Duration,
    private val stats: StatsRegistry,
) {
    private val log = logger()

    fun start() {
        scope.launch {
            delay(5_000.milliseconds)
            while (isActive) {
                val progress = PollProgress()
                val startedNanos = System.nanoTime()
                val outcome = runCatching { pollOnce(progress) }
                    .onFailure { log.error("JobPoller error: {}", it.message, it) }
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
                progress.notifications += deliverNewJobs(watch, jobs)
            }
        }
    }

    suspend fun checkWatch(watch: WatchRecord): Int {
        val jobs = greenhouseClient.listJobs(watch.boardToken, content = true)
        return deliverNewJobs(watch, jobs)
    }

    private fun deliverNewJobs(watch: WatchRecord, jobs: List<GreenhouseJob>): Int {
        val matching = JobMatcher.filter(jobs, watch.toFilters())
        val seen = watchRepository.seenJobIds(watch.id)
        val fresh = matching.filter { it.id !in seen }
        fresh.forEach { job ->
            bot.sendMessage(
                chatId = ChatId.fromId(watch.userId),
                text = JobFormatter.formatNewJob(watch, job),
                parseMode = ParseMode.MARKDOWN,
                linkPreviewOptions = LinkPreviewOptions(isDisabled = true),
            )
        }

        watchRepository.markSeen(watch.id, matching.map { it.id })
        if (fresh.isNotEmpty()) {
            runCatching { stats.increment(Metrics.NOTIFICATIONS, fresh.size.toLong()) }
                .onFailure { log.warn("Failed to record notifications: {}", it.message) }
        }
        return fresh.size
    }
}

class PollProgress {
    var boardsFailed: Int = 0
    var notifications: Int = 0
}
