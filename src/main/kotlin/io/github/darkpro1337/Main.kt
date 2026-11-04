package io.github.darkpro1337

import io.github.darkpro1337.bot.BotFactory
import io.github.darkpro1337.config.AppConfig
import io.github.darkpro1337.db.DatabaseFactory
import io.github.darkpro1337.db.WatchRepository
import io.github.darkpro1337.greenhouse.GreenhouseClient
import io.github.darkpro1337.stats.StatsRegistry
import io.github.darkpro1337.stats.startStatusServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

fun main() {
    val log = AppMain.logger()
    val config = AppConfig.fromEnv()
    DatabaseFactory.init(config.databasePath)

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val greenhouseClient = GreenhouseClient()
    val watchRepository = WatchRepository()
    val stats = StatsRegistry(config.databasePath)

    val (bot, poller) = BotFactory(
        botToken = config.botToken,
        greenhouseClient = greenhouseClient,
        watchRepository = watchRepository,
        scope = scope,
        pollInterval = config.pollInterval,
        stats = stats,
        adminIds = config.stats.adminIds,
        statsZone = config.stats.zone,
    ).create()

    when {
        !config.stats.enabled -> log.info("Stats HTTP endpoint disabled")
        config.stats.token.isEmpty() ->
            log.warn("Stats HTTP endpoint not started: set STATS_TOKEN or STATS_ENABLED=false")
        else -> {
            startStatusServer(
                host = config.stats.host,
                port = config.stats.port,
                token = config.stats.token,
                snapshot = stats::snapshot,
            )
            log.info(
                "Stats HTTP endpoint on http://{}:{}/status",
                config.stats.host,
                config.stats.port,
            )
        }
    }

    log.info("Greenwatch started. Poll interval: {}", config.pollInterval)
    poller.start()
    bot.startPolling()
}

/** Marker for the application entry-point logger. */
private object AppMain
