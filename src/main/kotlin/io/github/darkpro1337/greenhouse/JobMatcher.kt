package io.github.darkpro1337.greenhouse

import io.github.darkpro1337.greenhouse.dto.GreenhouseJob

data class WatchFilters(
    val officeIds: Set<Long> = emptySet(),
    val metadataByField: Map<Long, Set<String>> = emptyMap(),
)

object JobMatcher {
    fun matches(job: GreenhouseJob, filters: WatchFilters): Boolean {
        if (filters.officeIds.isNotEmpty() && job.offices.none { it.id in filters.officeIds }) {
            return false
        }

        for ((fieldId, allowedValues) in filters.metadataByField) {
            if (allowedValues.isEmpty()) continue
            val matches = job.metadata.orEmpty().any { meta ->
                meta.id == fieldId && meta.valueAsStrings().any { it in allowedValues }
            }
            if (!matches) return false
        }

        return true
    }

    fun matches(job: BaselineJob, filters: WatchFilters): Boolean {
        if (filters.officeIds.isNotEmpty() && job.officeIds.none { it in filters.officeIds }) {
            return false
        }

        for ((fieldId, allowedValues) in filters.metadataByField) {
            if (allowedValues.isEmpty()) continue
            val values = job.metadataByField[fieldId] ?: return false
            if (values.none { it in allowedValues }) return false
        }

        return true
    }

    fun filter(jobs: List<GreenhouseJob>, filters: WatchFilters): List<GreenhouseJob> {
        return jobs.filter { matches(it, filters) }
    }
}
