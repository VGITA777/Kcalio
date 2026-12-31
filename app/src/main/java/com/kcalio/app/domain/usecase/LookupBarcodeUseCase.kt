package com.kcalio.app.domain.usecase

import com.kcalio.app.data.ai.NetworkMonitor
import com.kcalio.app.data.barcode.OpenFoodFactsClient
import com.kcalio.app.data.barcode.OpenFoodFactsFetchResult
import com.kcalio.app.data.barcode.OpenFoodFactsParseResult
import com.kcalio.app.data.barcode.OpenFoodFactsParser
import com.kcalio.app.data.local.preferences.UserPreferencesStore
import com.kcalio.app.data.repository.BarcodeRepository
import com.kcalio.app.domain.model.BarcodeLookupResult
import com.kcalio.app.domain.model.BarcodeMissReason
import com.kcalio.app.domain.model.BarcodeNormalizer

class LookupBarcodeUseCase(
    private val barcodeRepository: BarcodeRepository,
    private val openFoodFactsClient: OpenFoodFactsClient,
    private val openFoodFactsParser: OpenFoodFactsParser = OpenFoodFactsParser,
    private val userPreferencesStore: UserPreferencesStore,
    private val networkMonitor: NetworkMonitor,
) {

    suspend operator fun invoke(rawBarcode: String): BarcodeLookupResult {
        val normalized = BarcodeNormalizer.normalize(rawBarcode)
            ?: return BarcodeLookupResult.NotFound(
                barcode = rawBarcode.trim(),
                onlineAttempted = false,
                reason = BarcodeMissReason.NOT_IN_DATABASE,
            )

        val cached = barcodeRepository.findCachedProduct(normalized)
        if (cached != null) {
            return BarcodeLookupResult.LocalCacheHit(
                product = cached,
                isLinkedCustomFood = cached.linkedCustomFoodId != null,
            )
        }

        if (!userPreferencesStore.getBarcodeOnlineLookupEnabled()) {
            return BarcodeLookupResult.NotFound(
                barcode = normalized,
                onlineAttempted = false,
                reason = BarcodeMissReason.ONLINE_LOOKUP_DISABLED,
            )
        }

        if (!networkMonitor.isOnline.value) {
            return BarcodeLookupResult.NotFound(
                barcode = normalized,
                onlineAttempted = false,
                reason = BarcodeMissReason.OFFLINE,
            )
        }

        return when (val fetchResult = openFoodFactsClient.fetchProduct(normalized)) {
            OpenFoodFactsFetchResult.NotFound -> BarcodeLookupResult.NotFound(
                barcode = normalized,
                onlineAttempted = true,
                reason = BarcodeMissReason.NOT_IN_DATABASE,
            )

            OpenFoodFactsFetchResult.RateLimited -> BarcodeLookupResult.NotFound(
                barcode = normalized,
                onlineAttempted = true,
                reason = BarcodeMissReason.RATE_LIMITED,
            )

            is OpenFoodFactsFetchResult.NetworkError -> BarcodeLookupResult.NotFound(
                barcode = normalized,
                onlineAttempted = true,
                reason = BarcodeMissReason.NETWORK_ERROR,
            )

            is OpenFoodFactsFetchResult.Found -> {
                when (
                    val parseResult = openFoodFactsParser.parse(
                        rawJson = fetchResult.rawJson,
                        queriedBarcode = normalized,
                    )
                ) {
                    is OpenFoodFactsParseResult.Complete -> {
                        val effectiveBarcode = barcodeRepository.cacheProduct(parseResult.product)
                        BarcodeLookupResult.OpenFoodFactsHit(
                            product = parseResult.product.copy(barcode = effectiveBarcode),
                        )
                    }

                    is OpenFoodFactsParseResult.Partial -> parseResult.metadata

                    OpenFoodFactsParseResult.Empty -> BarcodeLookupResult.NotFound(
                        barcode = normalized,
                        onlineAttempted = true,
                        reason = BarcodeMissReason.NOT_IN_DATABASE,
                    )
                }
            }
        }
    }
}
