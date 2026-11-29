package com.orbitforge.mobile.agent

import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentToolBatchExecutorTest {
    @Test
    fun cancellationAfterFirstCallStopsRemainingBatch() = runBlocking {
        val executed = mutableListOf<Int>()
        val job = launch {
            executeToolCallsCancellable(listOf(1, 2, 3)) { call ->
                executed += call
                if (call == 1) currentCoroutineContext()[Job]?.cancel()
            }
        }

        job.join()

        assertEquals(listOf(1), executed)
        assertTrue(job.isCancelled)
    }

    @Test
    fun emptyBatchDoesNotInvokeExecutor() = runBlocking {
        var invoked = false

        executeToolCallsCancellable(emptyList<Int>()) { invoked = true }

        assertFalse(invoked)
    }

    @Test
    fun cancellationBeforeFirstCallExecutesNothing() = runBlocking {
        val executed = mutableListOf<Int>()
        val job = launch {
            currentCoroutineContext()[Job]?.cancel()
            executeToolCallsCancellable(listOf(9)) { executed += it }
        }

        job.join()

        assertTrue(executed.isEmpty())
        assertTrue(job.isCancelled)
    }
}
