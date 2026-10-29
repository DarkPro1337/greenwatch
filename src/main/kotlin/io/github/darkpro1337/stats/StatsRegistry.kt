package io.github.darkpro1337.stats

import io.github.darkpro1337.db.tables.DailyMetricsTable
import io.github.darkpro1337.db.tables.SeenJobsTable
import io.github.darkpro1337.db.tables.UsersTable
import io.github.darkpro1337.db.tables.WatchesTable
import org.jetbrains.exposed.sql.SqlExpressionBuilder.less
import org.jetbrains.exposed.sql.and
import org.jetbrains.exposed.sql.deleteWhere
import org.jetbrains.exposed.sql.insert
import org.jetbrains.exposed.sql.selectAll
import org.jetbrains.exposed.sql.transactions.transaction
import org.jetbrains.exposed.sql.update
import java.io.File
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlin.time.Duration

class StatsRegistry(
    private val databasePath: String,
    private val clock: () -> Instant = { Instant.now() },
    private val retentionDays: Long = RETENTION_DAYS,
) {
    private val lock = Any()
    private val startedAt: Instant = clock()
    private val sinceStart = mutableMapOf<String, Long>()
    private var pollingErrors: Long = 0
    private var lastPoll: LastPoll? = null

    fun increment(metric: String, delta: Long = 1) {
        require(metric in Metrics.allowed) { "Unknown metric" }
        require(delta > 0) { "delta must be > 0" }
        synchronized(lock) {
            addSinceStart(metric, delta)
            transaction {
                val day = currentDay()
                addDaily(metric, delta, day)
                prune(day)
            }
        }
    }

    fun recordPoll(duration: Duration, ok: Boolean, boardsFailed: Int, notifications: Int) {
        val metric = if (ok) Metrics.POLL_OK else Metrics.POLL_FAILED
        synchronized(lock) {
            lastPoll = LastPoll(
                at = clock(),
                durationMs = duration.inWholeMilliseconds.coerceAtLeast(0),
                ok = ok,
                boardsFailed = boardsFailed.coerceAtLeast(0),
                notifications = notifications.coerceAtLeast(0),
            )
            addSinceStart(metric, 1)
            transaction {
                val day = currentDay()
                addDaily(metric, 1, day)
                prune(day)
            }
        }
    }

    fun recordPollingError() {
        synchronized(lock) {
            pollingErrors += 1
        }
    }

    fun snapshot(): StatusSnapshot {
        val now = clock()
        val captured = synchronized(lock) {
            val todayCounts = transaction { countsForDay(currentDay()) }
            Captured(todayCounts, sinceStart.toMap(), pollingErrors, lastPoll)
        }

        val uptime = java.time.Duration.between(startedAt, now).seconds.coerceAtLeast(0)
        return StatusSnapshot(
            version = SNAPSHOT_VERSION,
            uptimeSeconds = uptime,
            process = ProcessStats(
                heapUsedBytes = heapUsedBytes(),
                databaseBytes = sqliteBytes(databasePath),
            ),
            inventory = inventory(),
            lastPoll = captured.lastPoll?.toStats(),
            today = usageWindow(captured.today),
            sinceStart = usageWindow(captured.sinceStart),
            telegramPollingErrors = captured.pollingErrors,
        )
    }

    private fun addSinceStart(metric: String, delta: Long) {
        sinceStart[metric] = (sinceStart[metric] ?: 0L) + delta
    }

    private fun addDaily(metric: String, delta: Long, day: String) {
        val existing = DailyMetricsTable.selectAll()
            .where { (DailyMetricsTable.day eq day) and (DailyMetricsTable.metric eq metric) }
            .singleOrNull()
            ?.get(DailyMetricsTable.count)

        if (existing == null) {
            DailyMetricsTable.insert {
                it[DailyMetricsTable.day] = day
                it[DailyMetricsTable.metric] = metric
                it[DailyMetricsTable.count] = delta
            }
        } else {
            DailyMetricsTable.update({
                (DailyMetricsTable.day eq day) and (DailyMetricsTable.metric eq metric)
            }) {
                it[DailyMetricsTable.count] = existing + delta
            }
        }
    }

    private fun prune(today: String) {
        val cutoff = java.time.LocalDate.parse(today).minusDays(retentionDays).toString()
        DailyMetricsTable.deleteWhere { DailyMetricsTable.day less cutoff }
    }

    private fun countsForDay(day: String): Map<String, Long> =
        DailyMetricsTable.selectAll()
            .where { DailyMetricsTable.day eq day }
            .associate { it[DailyMetricsTable.metric] to it[DailyMetricsTable.count] }

    private fun currentDay(): String = dayOf(clock())

    private fun inventory(): InventoryStats = transaction {
        val users = UsersTable.selectAll().count()
        val activeWatches = WatchesTable.selectAll()
            .where { WatchesTable.active eq true }
            .count()

        val boards = WatchesTable.selectAll()
            .where { WatchesTable.active eq true }
            .map { it[WatchesTable.boardToken] }
            .distinct()
            .size
            .toLong()

        val seenJobs = SeenJobsTable.selectAll().count()
        InventoryStats(
            users = users,
            activeWatches = activeWatches,
            boards = boards,
            seenJobs = seenJobs,
        )
    }

    private fun usageWindow(counts: Map<String, Long>): UsageWindow {
        val commands = LinkedHashMap<String, Long>()
        Metrics.commandNames.forEach { name ->
            commands[name] = counts[Metrics.command(name)] ?: 0L
        }
        return UsageWindow(
            commands = commands,
            notifications = counts[Metrics.NOTIFICATIONS] ?: 0L,
            pollsOk = counts[Metrics.POLL_OK] ?: 0L,
            pollsFailed = counts[Metrics.POLL_FAILED] ?: 0L,
            watchesCreated = counts[Metrics.WATCH_CREATED] ?: 0L,
            watchesRemoved = counts[Metrics.WATCH_REMOVED] ?: 0L,
            wizardStarted = counts[Metrics.WIZARD_STARTED] ?: 0L,
            wizardSaved = counts[Metrics.WIZARD_SAVED] ?: 0L,
            wizardCancelled = counts[Metrics.WIZARD_CANCELLED] ?: 0L,
        )
    }

    private data class Captured(
        val today: Map<String, Long>,
        val sinceStart: Map<String, Long>,
        val pollingErrors: Long,
        val lastPoll: LastPoll?,
    )

    private data class LastPoll(
        val at: Instant,
        val durationMs: Long,
        val ok: Boolean,
        val boardsFailed: Int,
        val notifications: Int,
    ) {
        fun toStats(): LastPollStats = LastPollStats(
            at = ISO_INSTANT.format(at),
            durationMs = durationMs,
            ok = ok,
            boardsFailed = boardsFailed,
            notifications = notifications,
        )
    }

    companion object {
        const val SNAPSHOT_VERSION: Int = 1
        const val RETENTION_DAYS: Long = 30

        private val ISO_INSTANT: DateTimeFormatter = DateTimeFormatter.ISO_INSTANT

        private fun dayOf(instant: Instant): String =
            instant.atZone(ZoneOffset.UTC).toLocalDate().toString()

        private fun heapUsedBytes(): Long {
            val runtime = Runtime.getRuntime()
            return (runtime.totalMemory() - runtime.freeMemory()).coerceAtLeast(0)
        }

        internal fun sqliteBytes(databasePath: String): Long {
            if (databasePath.startsWith("jdbc:")) return 0L
            val file = File(databasePath)
            return file.lengthIfExists() +
                File(file.path + "-wal").lengthIfExists() +
                File(file.path + "-shm").lengthIfExists()
        }

        private fun File.lengthIfExists(): Long = if (exists()) length() else 0L
    }
}
