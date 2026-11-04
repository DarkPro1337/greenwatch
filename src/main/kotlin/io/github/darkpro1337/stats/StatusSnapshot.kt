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
