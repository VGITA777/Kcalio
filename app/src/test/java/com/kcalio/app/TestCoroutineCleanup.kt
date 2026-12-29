package com.kcalio.app

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.job

/**
 * Cancels [ViewModel.viewModelScope] and suspends until all child coroutines (such as
 * `flowOn(Dispatchers.Default)` or `Dispatchers.IO` producers) have finished completing.
 *
 * Calling `viewModelScope.cancel()` immediately before `Dispatchers.resetMain()` without joining
 * lets background producers run their completion handler after `Dispatchers.Main` is unset,
 * leaking an uncaught `IllegalStateException` into subsequent `runTest` invocations.
 */
internal suspend fun ViewModel.cancelAndJoinScope() {
    viewModelScope.coroutineContext.job.cancelAndJoin()
}
