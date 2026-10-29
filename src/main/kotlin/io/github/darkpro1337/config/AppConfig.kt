package io.github.darkpro1337.config

import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

data class StatsSettings(
    val enabled: Boolean = true,
    val host: String = DEFAULT_HOST,
    val port: Int = DEFAULT_PORT,
    val token: String = "",
    val adminIds: Set<Long> = emptySet(),
) {
    val httpConfigured: Boolean get() = enabled && token.isNotEmpty()

    companion object {
        const val DEFAULT_HOST: String = "127.0.0.1"
        const val DEFAULT_PORT: Int = 8765

        fun parse(
            enabledRaw: String?,
            hostRaw: String?,
            portRaw: String?,
            tokenRaw: String?,
            adminIdsRaw: String?,
        ): StatsSettings {
            val enabled = when (enabledRaw?.trim()?.lowercase()) {
                null, "" -> true
                "true" -> true
                "false" -> false
                else -> error("STATS_ENABLED must be true or false")
            }
            val host = hostRaw?.trim().orEmpty().ifEmpty { DEFAULT_HOST }
            val port = if (portRaw.isNullOrBlank()) {
                DEFAULT_PORT
            } else {
                val parsed = portRaw.trim().toIntOrNull()
                require(parsed != null && parsed in 1..65535) {
                    "STATS_PORT must be a port between 1 and 65535"
                }
                parsed
            }
            val adminIds = if (adminIdsRaw.isNullOrBlank()) {
                emptySet()
            } else {
                adminIdsRaw.split(',')
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .map { part ->
                        part.toLongOrNull()
                            ?: error("ADMIN_TELEGRAM_IDS must be a comma-separated list of Telegram user ids")
                    }
                    .toSet()
            }
            return StatsSettings(
                enabled = enabled,
                host = host,
                port = port,
                token = tokenRaw?.trim().orEmpty(),
                adminIds = adminIds,
            )
        }
    }
}

data class AppConfig(
    val botToken: String,
    val databasePath: String = "greenwatch.db",
    val pollInterval: Duration = 10.minutes,
    val stats: StatsSettings = StatsSettings(),
) {
    companion object {
        fun fromEnv(): AppConfig {
            val token = System.getenv("BOT_TOKEN")?.trim().orEmpty()
            require(token.isNotEmpty()) { "Set BOT_TOKEN environment variable (from @BotFather)" }

            val dbPath = System.getenv("DATABASE_PATH")?.trim().orEmpty().ifEmpty { "greenwatch.db" }
            val minutes = System.getenv("POLL_INTERVAL_MINUTES")?.toLongOrNull() ?: 10L
            require(minutes > 0) { "POLL_INTERVAL_MINUTES must be > 0" }

            return AppConfig(
                botToken = token,
                databasePath = dbPath,
                pollInterval = minutes.minutes,
                stats = StatsSettings.parse(
                    enabledRaw = System.getenv("STATS_ENABLED"),
                    hostRaw = System.getenv("STATS_BIND"),
                    portRaw = System.getenv("STATS_PORT"),
                    tokenRaw = System.getenv("STATS_TOKEN"),
                    adminIdsRaw = System.getenv("ADMIN_TELEGRAM_IDS"),
                ),
            )
        }
    }
}
