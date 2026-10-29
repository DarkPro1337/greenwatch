package io.github.darkpro1337.stats

object Metrics {
    val commandNames: List<String> = listOf(
        "start",
        "add",
        "cancel",
        "list",
        "remove",
        "check",
        "stats",
    )

    const val NOTIFICATIONS = "notification.sent"
    const val POLL_OK = "poll.ok"
    const val POLL_FAILED = "poll.failed"
    const val WATCH_CREATED = "watch.created"
    const val WATCH_REMOVED = "watch.removed"
    const val WIZARD_STARTED = "wizard.started"
    const val WIZARD_SAVED = "wizard.saved"
    const val WIZARD_CANCELLED = "wizard.cancelled"

    fun command(name: String): String = "command.$name"

    val allowed: Set<String> = buildSet {
        add(NOTIFICATIONS)
        add(POLL_OK)
        add(POLL_FAILED)
        add(WATCH_CREATED)
        add(WATCH_REMOVED)
        add(WIZARD_STARTED)
        add(WIZARD_SAVED)
        add(WIZARD_CANCELLED)
        commandNames.forEach { add(command(it)) }
    }
}
