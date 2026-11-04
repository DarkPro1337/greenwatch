package io.github.darkpro1337.stats

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

fun StatusSnapshot.toAdminMessage(zone: ZoneId = ZoneId.of("GMT+4")): String = buildString {
    appendLine("<b>Greenwatch</b>")
    appendLine()
    appendQuote(
        "Process",
        buildString {
            appendLine("Uptime: ${formatUptime(uptimeSeconds)}")
            appendLine("Heap: ${formatBytes(process.heapUsedBytes)}")
            append("Database: ${formatBytes(process.databaseBytes)}")
        },
    )
    appendQuote(
        "Inventory",
        buildString {
            appendLine("Users: ${inventory.users}")
            appendLine("Active watches: ${inventory.activeWatches}")
            appendLine("Boards: ${inventory.boards}")
            append("Seen jobs: ${inventory.seenJobs}")
        },
    )
    appendQuote("Last poll", lastPollBody(lastPoll, zone))
    appendQuote("Telegram", "Polling errors: $telegramPollingErrors")
    appendQuote("Today", usageBody(today))
    appendQuote("Since start", usageBody(sinceStart))
}.trimEnd()

internal fun formatUptime(totalSeconds: Long): String {
    val seconds = totalSeconds.coerceAtLeast(0)
    val hours = seconds / 3600
    val minutes = (seconds % 3600) / 60
    val secs = seconds % 60
    val parts = buildList {
        if (hours > 0) add("$hours ${plural(hours, "hour")}")
        if (minutes > 0) add("$minutes ${plural(minutes, "minute")}")
        if (secs > 0 || isEmpty()) add("$secs ${plural(secs, "second")}")
    }
    return when (parts.size) {
        1 -> parts[0]
        2 -> "${parts[0]} and ${parts[1]}"
        else -> "${parts[0]}, ${parts[1]}, and ${parts[2]}"
    }
}

internal fun formatBytes(bytes: Long): String {
    val safe = bytes.coerceAtLeast(0)
    val (value, unit) = when {
        safe >= 1024L * 1024L -> safe / (1024.0 * 1024.0) to "MiB"
        safe >= 1024L -> safe / 1024.0 to "KiB"
        else -> return "$safe bytes"
    }
    val text = String.format(Locale.US, "%.2f", value).trimEnd('0').trimEnd('.')
    return "$text $unit"
}

private fun lastPollBody(poll: LastPollStats?, zone: ZoneId): String {
    if (poll == null) return "No polls yet"
    return buildString {
        val instant = runCatching { Instant.parse(poll.at) }.getOrNull()
        if (instant != null) {
            appendLine(telegramLocalTime(instant, zone))
        } else {
            appendLine(escapeHtml(poll.at))
        }
        appendLine("Took ${formatDurationMs(poll.durationMs)}")
        appendLine("Status: ${if (poll.ok) "ok" else "failed"}")
        appendLine("Boards failed: ${poll.boardsFailed}")
        append("Notifications: ${poll.notifications}")
    }
}

private fun telegramLocalTime(instant: Instant, zone: ZoneId): String {
    val fallback = FALLBACK_TIME.format(instant.atZone(zone))
    return "<tg-time unix=\"${instant.epochSecond}\" format=\"dT\">${escapeHtml(fallback)}</tg-time>"
}

private fun formatDurationMs(durationMs: Long): String {
    val ms = durationMs.coerceAtLeast(0)
    if (ms < 1000) return "$ms ms"
    val text = String.format(Locale.US, "%.1f", ms / 1000.0).trimEnd('0').trimEnd('.')
    return "$text s"
}

private fun usageBody(window: UsageWindow): String = buildString {
    appendLine("<b>Commands</b>")
    Metrics.commandNames.forEach { name ->
        appendLine("/$name — ${window.commands[name] ?: 0L}")
    }
    appendLine("Notifications: ${window.notifications}")
    appendLine("Polls: ${window.pollsOk} ok, ${window.pollsFailed} failed")
    appendLine("Watches: ${window.watchesCreated} created, ${window.watchesRemoved} removed")
    append("Wizard: ${window.wizardStarted} started, ${window.wizardSaved} saved, ${window.wizardCancelled} cancelled")
}

private fun StringBuilder.appendQuote(title: String, body: String) {
    append("<blockquote><b>")
    append(escapeHtml(title))
    append("</b>\n")
    append(body.trimEnd())
    appendLine("</blockquote>")
    appendLine()
}

private fun plural(count: Long, word: String): String = if (count == 1L) word else "${word}s"

private fun escapeHtml(text: String): String =
    text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

private val FALLBACK_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm:ss")
