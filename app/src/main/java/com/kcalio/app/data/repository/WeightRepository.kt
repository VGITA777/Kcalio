package com.kcalio.app.data.repository

import androidx.room3.withWriteTransaction
import com.kcalio.app.data.local.user.UserDatabase
import com.kcalio.app.data.local.user.entity.WeightLogEntity
import com.kcalio.app.domain.model.WeightLogEntry
import com.kcalio.app.domain.model.WeightRollingAverage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import java.time.LocalDate

interface WeightRepository {
    suspend fun getLatestWeightAsOf(dateIso: String): WeightLogEntry?

    fun observeWeightForDate(dateIso: String): Flow<WeightLogEntry?>

    fun observeLatestWeightAsOf(dateIso: String): Flow<WeightLogEntry?>

    fun observeSevenDayRollingAverage(dateIso: String): Flow<WeightRollingAverage>

    fun observeWeightsInRange(
        startDateIso: String,
        endDateIso: String,
    ): Flow<List<WeightLogEntry>> = flowOf(emptyList())

    suspend fun upsertWeight(date: LocalDate, weightKg: Double)

    suspend fun softDeleteWeight(date: LocalDate): Int
}

class RoomWeightRepository(
    internal val database: UserDatabase,
    private val nowEpochMs: () -> Long = System::currentTimeMillis,
) : WeightRepository {

    private val weightDao = database.weightDao()

    override suspend fun getLatestWeightAsOf(dateIso: String): WeightLogEntry? {
        val canonicalDate = ValidationGuards.requireCanonicalDateIso(dateIso)
        return weightDao.getLatestWeightAsOf(canonicalDate)?.toDomain()
    }

    override fun observeWeightForDate(dateIso: String): Flow<WeightLogEntry?> {
        val canonicalDate = ValidationGuards.requireCanonicalDateIso(dateIso)
        return weightDao.observeWeightForDate(canonicalDate).map { it?.toDomain() }
    }

    override fun observeLatestWeightAsOf(dateIso: String): Flow<WeightLogEntry?> {
        val canonicalDate = ValidationGuards.requireCanonicalDateIso(dateIso)
        return weightDao.observeLatestWeightAsOf(canonicalDate).map { it?.toDomain() }
    }

    override fun observeSevenDayRollingAverage(dateIso: String): Flow<WeightRollingAverage> {
        val canonicalDate = ValidationGuards.requireCanonicalDateIso(dateIso)
        val endDate = LocalDate.parse(canonicalDate)
        val windowStartIso = endDate.minusDays(6).toString()
        return weightDao.observeWeightsInRange(
            startDateIso = windowStartIso,
            endDateIso = canonicalDate,
        ).map { entities ->
            val entries = entities.map { it.toDomain() }
            WeightRollingAverage(
                windowStartIso = windowStartIso,
                windowEndIso = canonicalDate,
                averageKg = if (entries.isEmpty()) null else entries.sumOf { it.weightKg } / entries.size,
                sampleCount = entries.size,
                entries = entries,
            )
        }
    }

    override fun observeWeightsInRange(
        startDateIso: String,
        endDateIso: String,
    ): Flow<List<WeightLogEntry>> {
        val canonicalStart = ValidationGuards.requireCanonicalDateIso(startDateIso, "startDateIso")
        val canonicalEnd = ValidationGuards.requireCanonicalDateIso(endDateIso, "endDateIso")
        require(canonicalStart <= canonicalEnd) {
            "startDateIso ($canonicalStart) must be <= endDateIso ($canonicalEnd)"
        }
        return weightDao.observeWeightsInRange(
            startDateIso = canonicalStart,
            endDateIso = canonicalEnd,
        )
            .map { entities -> entities.map { it.toDomain() }.sortedBy { it.dateIso } }
            .flowOn(Dispatchers.Default)
    }

    override suspend fun upsertWeight(date: LocalDate, weightKg: Double) {
        val dateIso = ValidationGuards.requireCanonicalDateIso(date.toString(), "date")
        ValidationGuards.requireWeightKg(weightKg)
        val now = ValidationGuards.requireNonNegativeEpochMs(nowEpochMs())
        database.withWriteTransaction {
            weightDao.upsertWeight(
                dateIso = dateIso,
                weightKg = weightKg,
                updatedAt = now,
            )
        }
    }

    override suspend fun softDeleteWeight(date: LocalDate): Int {
        val dateIso = ValidationGuards.requireCanonicalDateIso(date.toString(), "date")
        val now = ValidationGuards.requireNonNegativeEpochMs(nowEpochMs())
        return database.withWriteTransaction {
            weightDao.softDelete(dateIso = dateIso, deletedAt = now)
        }
    }

    private fun WeightLogEntity.toDomain(): WeightLogEntry = WeightLogEntry(
        dateIso = dateIso,
        weightKg = weightKg,
        updatedAt = updatedAt,
    )
}
