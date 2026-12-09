package io.github.darkpro1337.db

import io.github.darkpro1337.db.tables.*
import io.github.darkpro1337.greenhouse.WatchFilters
import org.jetbrains.exposed.sql.*
import org.jetbrains.exposed.sql.transactions.transaction

private const val FILTER_ID_CHUNK = 500

data class OfficeFilterRecord(
    val officeId: Long,
    val officeName: String,
)

data class MetadataFilterRecord(
    val fieldId: Long,
    val fieldName: String,
    val value: String,
)

data class WatchRecord(
    val id: Long,
    val userId: Long,
    val boardToken: String,
    val name: String,
    val createdAt: Long,
    val active: Boolean,
    val offices: List<OfficeFilterRecord>,
    val metadata: List<MetadataFilterRecord>,
) {
    fun toFilters(): WatchFilters = WatchFilters(
        officeIds = offices.map { it.officeId }.toSet(),
        metadataByField = metadata
            .groupBy({ it.fieldId }, { it.value })
            .mapValues { (_, values) -> values.toSet() },
    )

    fun summary(): String {
        val officePart = if (offices.isEmpty()) {
            "any office"
        } else {
            offices.joinToString { it.officeName }
        }
        val metaPart = if (metadata.isEmpty()) {
            "any category"
        } else {
            metadata.groupBy { it.fieldName }
                .entries
                .joinToString("; ") { (field, values) ->
                    "$field: ${values.joinToString { it.value }}"
                }
        }

        return "#$id · $name · `$boardToken`\nOffices: $officePart\n$metaPart"
    }
}

class WatchRepository {
    fun ensureUser(telegramId: Long) {
        transaction {
            val exists = UsersTable.selectAll()
                .where { UsersTable.telegramId eq telegramId }
                .count() > 0
            if (!exists) {
                UsersTable.insert {
                    it[UsersTable.telegramId] = telegramId
                    it[createdAt] = System.currentTimeMillis()
                }
            }
        }
    }

    fun createWatch(
        userId: Long,
        boardToken: String,
        name: String,
        offices: List<OfficeFilterRecord>,
        metadata: List<MetadataFilterRecord>,
    ): WatchRecord {
        ensureUser(userId)
        return transaction {
            val watchId = WatchesTable.insert {
                it[WatchesTable.userId] = userId
                it[WatchesTable.boardToken] = boardToken
                it[WatchesTable.name] = name
                it[createdAt] = System.currentTimeMillis()
                it[active] = true
            } get WatchesTable.id

            offices.forEach { office ->
                WatchOfficeFiltersTable.insert {
                    it[WatchOfficeFiltersTable.watchId] = watchId
                    it[officeId] = office.officeId
                    it[officeName] = office.officeName
                }
            }

            metadata.forEach { meta ->
                WatchMetadataFiltersTable.insert {
                    it[WatchMetadataFiltersTable.watchId] = watchId
                    it[fieldId] = meta.fieldId
                    it[fieldName] = meta.fieldName
                    it[value] = meta.value
                }
            }

            loadWatch(watchId)!!
        }
    }

    fun listWatches(userId: Long): List<WatchRecord> = transaction {
        val rows = WatchesTable.selectAll()
            .where { (WatchesTable.userId eq userId) and (WatchesTable.active eq true) }
            .orderBy(WatchesTable.id)
            .toList()
        hydrate(rows)
    }

    fun listActiveWatches(): List<WatchRecord> = transaction {
        val rows = WatchesTable.selectAll()
            .where { WatchesTable.active eq true }
            .toList()
        hydrate(rows)
    }

    fun deactivateWatch(userId: Long, watchId: Long): Boolean = transaction {
        val updated = WatchesTable.update({
            (WatchesTable.id eq watchId) and (WatchesTable.userId eq userId) and (WatchesTable.active eq true)
        }) {
            it[active] = false
        }
        updated > 0
    }

    fun markSeen(watchId: Long, jobIds: Collection<Long>) {
        if (jobIds.isEmpty()) return
        val now = System.currentTimeMillis()
        val unique = jobIds.distinct()
        transaction {
            SeenJobsTable.batchInsert(unique, ignore = true, shouldReturnGeneratedValues = false) { id ->
                this[SeenJobsTable.watchId] = watchId
                this[SeenJobsTable.jobId] = id
                this[SeenJobsTable.seenAt] = now
            }
        }
    }

    fun seenJobIds(watchId: Long): Set<Long> = transaction {
        SeenJobsTable.selectAll()
            .where { SeenJobsTable.watchId eq watchId }
            .map { it[SeenJobsTable.jobId] }
            .toSet()
    }

    private fun loadWatch(watchId: Long): WatchRecord? {
        val rows = WatchesTable.selectAll()
            .where { WatchesTable.id eq watchId }
            .toList()
        return hydrate(rows).singleOrNull()
    }

    private fun hydrate(rows: List<ResultRow>): List<WatchRecord> {
        if (rows.isEmpty()) return emptyList()
        val ids = rows.map { it[WatchesTable.id] }
        val offices = HashMap<Long, MutableList<OfficeFilterRecord>>()
        val metadata = HashMap<Long, MutableList<MetadataFilterRecord>>()
        for (chunk in ids.chunked(FILTER_ID_CHUNK)) {
            WatchOfficeFiltersTable.selectAll()
                .where { WatchOfficeFiltersTable.watchId inList chunk }
                .forEach { row ->
                    val watchId = row[WatchOfficeFiltersTable.watchId]
                    offices.getOrPut(watchId) { mutableListOf() } += OfficeFilterRecord(
                        officeId = row[WatchOfficeFiltersTable.officeId],
                        officeName = row[WatchOfficeFiltersTable.officeName],
                    )
                }
            WatchMetadataFiltersTable.selectAll()
                .where { WatchMetadataFiltersTable.watchId inList chunk }
                .forEach { row ->
                    val watchId = row[WatchMetadataFiltersTable.watchId]
                    metadata.getOrPut(watchId) { mutableListOf() } += MetadataFilterRecord(
                        fieldId = row[WatchMetadataFiltersTable.fieldId],
                        fieldName = row[WatchMetadataFiltersTable.fieldName],
                        value = row[WatchMetadataFiltersTable.value],
                    )
                }
        }

        return rows.map { row ->
            val id = row[WatchesTable.id]
            WatchRecord(
                id = id,
                userId = row[WatchesTable.userId],
                boardToken = row[WatchesTable.boardToken],
                name = row[WatchesTable.name],
                createdAt = row[WatchesTable.createdAt],
                active = row[WatchesTable.active],
                offices = offices[id].orEmpty(),
                metadata = metadata[id].orEmpty(),
            )
        }
    }
}
