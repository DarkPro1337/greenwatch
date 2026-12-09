package io.github.darkpro1337.poller

import io.github.darkpro1337.db.WatchRecord
import io.github.darkpro1337.greenhouse.dto.GreenhouseJob

fun interface JobSender {
    /**
     * @return null when Telegram accepted the message, otherwise a description of the failure.
     */
    suspend fun send(watch: WatchRecord, job: GreenhouseJob): String?
}
