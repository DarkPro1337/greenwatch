package io.github.darkpro1337.greenhouse

import io.github.darkpro1337.greenhouse.dto.GreenhouseJob

/**
 * Fields required to mark the jobs that already exist when a watch is created.
 * The wizard keeps this instead of the full Greenhouse payload.
 */
data class BaselineJob(
    val id: Long,
    val officeIds: Set<Long>,
    val metadataByField: Map<Long, Set<String>>,
)

fun GreenhouseJob.toBaselineJob(): BaselineJob {
    val metadata = LinkedHashMap<Long, MutableSet<String>>()
    for (meta in this.metadata.orEmpty()) {
        val values = meta.valueAsStrings()
        if (values.isEmpty()) continue
        metadata.getOrPut(meta.id) { linkedSetOf() }.addAll(values)
    }
    return BaselineJob(
        id = id,
        officeIds = offices.mapTo(mutableSetOf()) { it.id },
        metadataByField = metadata,
    )
}
