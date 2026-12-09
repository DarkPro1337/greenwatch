package io.github.darkpro1337.bot

import com.github.kotlintelegrambot.Bot
import com.github.kotlintelegrambot.entities.ChatId
import com.github.kotlintelegrambot.entities.LinkPreviewOptions
import com.github.kotlintelegrambot.entities.ParseMode
import io.github.darkpro1337.db.WatchRecord
import io.github.darkpro1337.greenhouse.dto.GreenhouseJob
import io.github.darkpro1337.poller.JobSender

class TelegramJobSender(private val bot: Bot) : JobSender {
    override suspend fun send(watch: WatchRecord, job: GreenhouseJob): String? {
        val result = bot.sendMessage(
            chatId = ChatId.fromId(watch.userId),
            text = JobFormatter.formatNewJob(watch, job),
            parseMode = ParseMode.MARKDOWN,
            linkPreviewOptions = LinkPreviewOptions(isDisabled = true),
        )
        return if (result.isSuccess) null else result.toString()
    }
}
