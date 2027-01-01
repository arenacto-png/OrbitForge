package com.orbitforge.mobile.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class StructuredWorkspacePatchTest {
    @Test
    fun appliesExactEditsInOrder() {
        assertEquals(
            "fun greet() = \"hello\"\nfun count() = 2\n",
            StructuredWorkspacePatch.apply(
                "fun greet() = \"old\"\nfun count() = 1\n",
                listOf(
                    StructuredTextEdit("\"old\"", "\"hello\""),
                    StructuredTextEdit("count() = 1", "count() = 2")
                )
            )
        )
    }

    @Test
    fun appliesUnicodeTextUsingUtf8Limits() {
        assertEquals("Привет, OrbitForge!", StructuredWorkspacePatch.apply(
            "Привет, мир!", listOf(StructuredTextEdit("мир", "OrbitForge"))
        ))
        val oversized = "я".repeat(StructuredWorkspacePatch.MAX_FILE_BYTES / 2 + 1)
        expectRejected { StructuredWorkspacePatch.apply(oversized, listOf(StructuredTextEdit("я", "Ю"))) }
    }

    @Test
    fun rejectsMissingAmbiguousEmptyAndNoOpEdits() {
        expectRejected { StructuredWorkspacePatch.apply("hello", listOf(StructuredTextEdit("missing", "new"))) }
        expectRejected { StructuredWorkspacePatch.apply("same same", listOf(StructuredTextEdit("same", "new"))) }
        expectRejected { StructuredWorkspacePatch.apply("hello", listOf(StructuredTextEdit("", "x"))) }
        expectRejected { StructuredWorkspacePatch.apply("hello", listOf(StructuredTextEdit("hello", "hello"))) }
    }

    @Test
    fun rejectsOversizedEditAndResult() {
        expectRejected { StructuredWorkspacePatch.apply("needle", listOf(StructuredTextEdit("needle", "x".repeat(4_001)))) }
        val original = "a".repeat(StructuredWorkspacePatch.MAX_FILE_BYTES - 6) + "needle"
        expectRejected { StructuredWorkspacePatch.apply(original, listOf(StructuredTextEdit("needle", "я".repeat(4)))) }
    }

    @Test
    fun rollbackDoesNotOverwriteInterveningChanges() {
        assertTrue(StructuredWorkspacePatch.shouldRestoreOriginal("patched", "original", "patched"))
        assertFalse(StructuredWorkspacePatch.shouldRestoreOriginal("original", "original", "patched"))
        expectRejected { StructuredWorkspacePatch.shouldRestoreOriginal("user edit", "original", "patched") }
    }

    @Test
    fun enforcesPerFileEditCount() {
        val edits = (1..9).map { StructuredTextEdit("token-$it", "value-$it") }
        expectRejected {
            StructuredWorkspacePatch.apply((1..9).joinToString(" ") { "token-$it" }, edits)
        }
    }

    private fun expectRejected(block: () -> Unit) {
        try {
            block()
            fail("Expected patch validation to reject this input")
        } catch (_: IllegalArgumentException) {
            // Expected.
        }
    }
}
