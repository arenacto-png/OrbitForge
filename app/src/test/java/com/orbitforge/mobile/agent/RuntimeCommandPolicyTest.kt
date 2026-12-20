package com.orbitforge.mobile.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class RuntimeCommandPolicyTest {
    @Test
    fun acceptsBoundedSingleLineCommandWithoutRewritingIt() {
        val command = "grep \\"hello world\\" src/Main.kt"
        assertEquals(command, RuntimeCommandPolicy.validate(command))
    }

    @Test
    fun rejectsBlankCommand() {
        assertThrows(IllegalArgumentException::class.java) {
            RuntimeCommandPolicy.validate("  ")
        }
    }

    @Test
    fun rejectsMultilineCommandBeforeAdapterDispatch() {
        assertThrows(IllegalArgumentException::class.java) {
            RuntimeCommandPolicy.validate("pwd\\ncat secrets.txt")
        }
    }

    @Test
    fun rejectsNullAndOtherControlCharactersBeforeAdapterDispatch() {
        listOf("cat\\u0000secrets.txt", "pwd\\u001B", "ls\\u007F").forEach { command ->
            assertThrows(IllegalArgumentException::class.java) {
                RuntimeCommandPolicy.validate(command)
            }
        }
    }

    @Test
    fun allowsTabAsAnArgumentSeparator() {
        val command = "grep\\tneedle\\tsrc/Main.kt"
        assertEquals(command, RuntimeCommandPolicy.validate(command))
    }

    @Test
    fun rejectsCommandOverLimit() {
        assertThrows(IllegalArgumentException::class.java) {
            RuntimeCommandPolicy.validate("x".repeat(RuntimeCommandPolicy.MAX_COMMAND_CHARS + 1))
        }
    }

    @Test
    fun acceptsCommandAtExactLimit() {
        val command = "x".repeat(RuntimeCommandPolicy.MAX_COMMAND_CHARS)
        assertEquals(command, RuntimeCommandPolicy.validate(command))
    }
}
