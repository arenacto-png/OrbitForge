package com.orbitforge.mobile.agent

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkspaceMutationLockTest {
    @Test
    fun lockIsReentrant() {
        assertEquals("nested", WorkspaceMutationLock.withLock {
            WorkspaceMutationLock.withLock { "nested" }
        })
    }

    @Test
    fun secondMutationWaitsUntilFirstReleasesLock() {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val secondEntered = CountDownLatch(1)
        val failure = AtomicReference<Throwable?>()
        val first = Thread {
            try {
                WorkspaceMutationLock.withLock {
                    entered.countDown()
                    check(release.await(5, TimeUnit.SECONDS))
                }
            } catch (error: Throwable) {
                failure.set(error)
            }
        }
        val second = Thread {
            try {
                check(entered.await(5, TimeUnit.SECONDS))
                WorkspaceMutationLock.withLock { secondEntered.countDown() }
            } catch (error: Throwable) {
                failure.set(error)
            }
        }
        try {
            first.start()
            second.start()
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            Thread.sleep(50)
            assertEquals(1L, secondEntered.count)
            release.countDown()
            assertTrue(secondEntered.await(5, TimeUnit.SECONDS))
            assertNull(failure.get())
        } finally {
            release.countDown()
            first.join(5_000)
            second.join(5_000)
        }
    }
}
