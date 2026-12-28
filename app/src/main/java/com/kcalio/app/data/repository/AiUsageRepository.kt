package com.kcalio.app.data.repository

import androidx.room3.withWriteTransaction
import com.kcalio.app.data.local.user.UserDatabase
import com.kcalio.app.data.local.user.entity.AiUsageLogEntity
import com.kcalio.app.domain.model.AiSource
import com.kcalio.app.domain.model.AiUsageSummary
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

interface AiUsageRepository {
    suspend fun recordUsage(engine: AiSource, success: Boolean): Long

    fun observeUsage(engine: AiSource): Flow<AiUsageSummary>
}

class RoomAiUsageRepository(
    private val userDatabase: UserDatabase,
    private val nowEpochMs: () -> Long = System::currentTimeMillis,
) : AiUsageRepository {

    private val aiUsageLogDao = userDatabase.aiUsageLogDao()

    override suspend fun recordUsage(engine: AiSource, success: Boolean): Long {
        requireAiEngine(engine)
        val timestamp = ValidationGuards.requireNonNegativeEpochMs(nowEpochMs())
        return userDatabase.withWriteTransaction {
            aiUsageLogDao.insert(
                AiUsageLogEntity(
                    timestampEpochMs = timestamp,
                    engine = engine.name,
                    success = success,
                )
            )
        }
    }

    override fun observeUsage(engine: AiSource): Flow<AiUsageSummary> {
        requireAiEngine(engine)
        return aiUsageLogDao.observeUsageStats(engine.name).map { row ->
            val total = row.totalCount.coerceAtLeast(0)
            val succeeded = row.successCount.coerceIn(0, total)
            AiUsageSummary(
                totalCount = total,
                successCount = succeeded,
                failureCount = (total - succeeded).coerceAtLeast(0),
            )
        }
    }

    private fun requireAiEngine(engine: AiSource) {
        require(engine == AiSource.CLOUD_BYOK || engine == AiSource.ON_DEVICE_NANO) {
            "AI usage engine must be CLOUD_BYOK or ON_DEVICE_NANO, got $engine"
        }
    }
}
