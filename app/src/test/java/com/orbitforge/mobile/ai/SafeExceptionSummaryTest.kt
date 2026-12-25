package com.orbitforge.mobile.ai

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SafeExceptionSummaryTest {
    @Test
    fun configurationSummaryNeverEchoesExceptionMessage() {
        val secret = "ghp_" + "A".repeat(36)
        val summary = SafeExceptionSummary.configuration(IllegalArgumentException("bad URL containing $secret"))
        assertTrue(summary.contains("IllegalArgumentException"))
        assertFalse(summary.contains(secret))
        assertFalse(summary.contains("bad URL"))
    }

    @Test
    fun detailRedactsCredentialsAndBoundsOutput() {
        val secret = "ghp_" + "B".repeat(36)
        val summary = SafeExceptionSummary.detail(RuntimeException("request failed with $secret " + "x".repeat(500)))
        assertFalse(summary.contains(secret))
        assertTrue(summary.length <= 300)
    }

    @Test
    fun blankDetailsFallBackToExceptionType() {
        assertTrue(SafeExceptionSummary.detail(IllegalStateException("  ")).contains("IllegalStateException"))
    }
}
