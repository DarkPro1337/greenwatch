package io.github.darkpro1337.stats

import kotlinx.serialization.Serializable

@Serializable
data class ProcessStats(
    val heapUsedBytes: Long,
    val databaseBytes: Long,
)

@Serializable
data class InventoryStats(
    val users: Long,
    val activeWatches: Long,
    val boards: Long,
    val seenJobs: Long,
)

@Serializable
data class LastPollStats(
    val at: String,
    val durationMs: Long,
    val ok: Boolean,
    val boardsFailed: Int,
    val notifications: Int,
)

@Serializable
data class UsageWindow(
    val commands: Map<String, Long> = emptyMap(),
    val notifications: Long = 0,
    val pollsOk: Long = 0,
    val pollsFailed: Long = 0,
    val watchesCreated: Long = 0,
    val watchesRemoved: Long = 0,
    val wizardStarted: Long = 0,
    val wizardSaved: Long = 0,
    val wizardCancelled: Long = 0,
)

@Serializable
data class StatusSnapshot(
    val version: Int,
    val uptimeSeconds: Long,
    val process: ProcessStats,
    val inventory: InventoryStats,
    val lastPoll: LastPollStats?,
    val today: UsageWindow,
    val sinceStart: UsageWindow,
    val telegramPollingErrors: Long,
)

fun StatusSnapshot.toAdminMessage(): String = buildString {
    appendLine("Greenwatch status")
    appendLine("uptime: ${uptimeSeconds}s")
    appendLine("heap: ${process.heapUsedBytes} bytes")
    appendLine("database: ${process.databaseBytes} bytes")
    appendLine("users: ${inventory.users}")
    appendLine("active watches: ${inventory.activeWatches}")
    appendLine("boards: ${inventory.boards}")
    appendLine("seen jobs: ${inventory.seenJobs}")
    val poll = lastPoll
    if (poll == null) {
        appendLine("last poll: none")
    } else {
        appendLine(
            "last poll: ${poll.at} ${poll.durationMs}ms ok=${poll.ok} " +
                "boardsFailed=${poll.boardsFailed} notifications=${poll.notifications}",
        )
    }
    appendLine("telegram polling errors: $telegramPollingErrors")
    appendLine("today:")
    appendUsage(today)
    appendLine("since start:")
    appendUsage(sinceStart)
}.trimEnd()

private fun StringBuilder.appendUsage(window: UsageWindow) {
    val commands = window.commands.entries.joinToString(" ") { (name, count) -> "$name=$count" }
    appendLine("  commands: $commands")
    appendLine("  notifications: ${window.notifications}")
    appendLine("  polls ok/failed: ${window.pollsOk}/${window.pollsFailed}")
    appendLine("  watches created/removed: ${window.watchesCreated}/${window.watchesRemoved}")
    appendLine(
        "  wizard started/saved/cancelled: " +
            "${window.wizardStarted}/${window.wizardSaved}/${window.wizardCancelled}",
    )
}
