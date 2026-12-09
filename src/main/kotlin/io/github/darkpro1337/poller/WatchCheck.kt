package io.github.darkpro1337.poller

import io.github.darkpro1337.db.WatchRecord
import io.github.darkpro1337.greenhouse.JobMatcher
import io.github.darkpro1337.greenhouse.dto.GreenhouseJob
import kotlinx.coroutines.CancellationException

internal suspend fun checkBoards(
    watches: List<WatchRecord>,
    listJobs: suspend (boardToken: String) -> List<GreenhouseJob>,
    onMatch: suspend (watch: WatchRecord, matching: List<GreenhouseJob>) -> Unit,
    onError: suspend (watch: WatchRecord, error: Exception) -> Unit,
) {
    val byBoard = watches.groupBy { it.boardToken }
    for ((boardToken, boardWatches) in byBoard) {
        val jobs = try {
            listJobs(boardToken)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            for (watch in boardWatches) onError(watch, e)
            continue
        }

        for (watch in boardWatches) {
            try {
                onMatch(watch, JobMatcher.filter(jobs, watch.toFilters()))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onError(watch, e)
            }
        }
    }
}
