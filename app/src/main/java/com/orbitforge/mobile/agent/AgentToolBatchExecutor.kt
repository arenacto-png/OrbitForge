package com.orbitforge.mobile.agent

import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.currentCoroutineContext

/**
 * Executes a pre-validated tool batch sequentially and stops at the next call boundary after
 * cancellation. A synchronous tool already in progress cannot be interrupted by this helper.
 */
internal suspend fun <T> executeToolCallsCancellable(
    calls: Iterable<T>,
    execute: suspend (T) -> Unit
) {
    for (call in calls) {
        currentCoroutineContext().ensureActive()
        execute(call)
    }
}
