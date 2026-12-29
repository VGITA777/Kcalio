package com.kcalio.app.data.repository

import com.kcalio.app.data.local.user.UserDatabase
import com.kcalio.app.data.local.user.UserDatabaseHolder
import com.kcalio.app.domain.model.AiSource
import com.kcalio.app.domain.model.AiUsageSummary
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import kotlin.time.Duration.Companion.seconds

class RoomAiUsageRepositoryTest {

    private lateinit var userDatabase: UserDatabase
    private lateinit var repository: RoomAiUsageRepository
    private var nextEpochMs: Long = 1_735_400_000_000L

    @Before
    fun setUp() {
        userDatabase = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        repository = RoomAiUsageRepository(userDatabase, nowEpochMs = { nextEpochMs })
    }

    @After
    fun tearDown() {
        userDatabase.close()
    }

    @Test
    fun recordsAndIsolatesCountsForCloudByokAndOnDeviceNano() = runBlocking {
        val byokId1 = repository.recordUsage(AiSource.CLOUD_BYOK, success = true)
        val byokId2 = repository.recordUsage(AiSource.CLOUD_BYOK, success = false)
        val nanoId1 = repository.recordUsage(AiSource.ON_DEVICE_NANO, success = true)
        val nanoId2 = repository.recordUsage(AiSource.ON_DEVICE_NANO, success = true)

        assertTrue(byokId1 > 0L)
        assertTrue(byokId2 > byokId1)
        assertTrue(nanoId1 > 0L)
        assertTrue(nanoId2 > nanoId1)

        val byokSummary = withTimeout(5.seconds) { repository.observeUsage(AiSource.CLOUD_BYOK).first() }
        val nanoSummary = withTimeout(5.seconds) { repository.observeUsage(AiSource.ON_DEVICE_NANO).first() }

        assertEquals(AiUsageSummary(totalCount = 2, successCount = 1, failureCount = 1), byokSummary)
        assertEquals(AiUsageSummary(totalCount = 2, successCount = 2, failureCount = 0), nanoSummary)
        assertFalse(byokSummary == nanoSummary)
    }

    @Test
    fun rejectsManualAndCatalogEnginesOnRecordAndObserve() = runBlocking {
        for (invalidEngine in listOf(AiSource.MANUAL, AiSource.CATALOG)) {
            try {
                repository.recordUsage(invalidEngine, success = true)
                fail("Expected IllegalArgumentException for recordUsage($invalidEngine)")
            } catch (_: IllegalArgumentException) {
                // Expected
            }
            try {
                repository.observeUsage(invalidEngine)
                fail("Expected IllegalArgumentException for observeUsage($invalidEngine)")
            } catch (_: IllegalArgumentException) {
                // Expected
            }
        }
    }

    @Test
    fun rejectsNegativeEpochTimestampWithoutInsertingRow() = runBlocking {
        nextEpochMs = -1L
        try {
            repository.recordUsage(AiSource.CLOUD_BYOK, success = true)
            fail("Expected IllegalArgumentException for negative epoch timestamp")
        } catch (_: IllegalArgumentException) {
            // Expected
        }
        assertEquals(
            AiUsageSummary(totalCount = 0, successCount = 0, failureCount = 0),
            withTimeout(5.seconds) { repository.observeUsage(AiSource.CLOUD_BYOK).first() },
        )
        assertTrue(userDatabase.aiUsageLogDao().getAllUsageLogs().isEmpty())
    }

    @Test
    fun observeUsage_reactivelyReemitsOnInserts() = runBlocking {
        val seenInitial = CompletableDeferred<Unit>()
        val seenFirstInsert = CompletableDeferred<Unit>()
        val emissionsDeferred = async {
            withTimeout(5.seconds) {
                repository.observeUsage(AiSource.ON_DEVICE_NANO)
                    .onEach { summary ->
                        if (summary.totalCount == 0) seenInitial.complete(Unit)
                        if (summary.totalCount == 1) seenFirstInsert.complete(Unit)
                    }
                    .take(3)
                    .toList()
            }
        }

        withTimeout(5.seconds) { seenInitial.await() }
        repository.recordUsage(AiSource.ON_DEVICE_NANO, success = true)
        withTimeout(5.seconds) { seenFirstInsert.await() }
        repository.recordUsage(AiSource.ON_DEVICE_NANO, success = false)

        val emissions = emissionsDeferred.await()
        assertEquals(
            listOf(
                AiUsageSummary(totalCount = 0, successCount = 0, failureCount = 0),
                AiUsageSummary(totalCount = 1, successCount = 1, failureCount = 0),
                AiUsageSummary(totalCount = 2, successCount = 1, failureCount = 1),
            ),
            emissions,
        )
    }
}
