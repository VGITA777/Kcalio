package com.kcalio.app.data.repository

import androidx.room3.withWriteTransaction
import com.kcalio.app.data.local.user.UserDatabase
import com.kcalio.app.data.local.user.entity.WeightLogEntity
import com.kcalio.app.domain.model.WeightLogEntry
import java.time.LocalDate

interface WeightRepository {
    suspend fun getLatestWeightAsOf(dateIso: String): WeightLogEntry?

    suspend fun upsertWeight(date: LocalDate, weightKg: Double)
}

class RoomWeightRepository(
    private val database: UserDatabase,
    private val nowEpochMs: () -> Long = System::currentTimeMillis,
) : WeightRepository {

    private val weightDao = database.weightDao()

    override suspend fun getLatestWeightAsOf(dateIso: String): WeightLogEntry? {
        val canonicalDate = ValidationGuards.requireCanonicalDateIso(dateIso)
        return weightDao.getLatestWeightAsOf(canonicalDate)?.toDomain()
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

    private fun WeightLogEntity.toDomain(): WeightLogEntry = WeightLogEntry(
        dateIso = dateIso,
        weightKg = weightKg,
        updatedAt = updatedAt,
    )
}
