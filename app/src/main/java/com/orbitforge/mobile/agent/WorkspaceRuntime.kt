package com.orbitforge.mobile.agent

import android.content.Context

/**
 * Execution boundary for agent terminal commands.
 *
 * Implementations must not interpret commandLine through a shell. Mutating
 * commands are identified before execution so the caller can obtain approval.
 */
internal interface WorkspaceRuntime {
    fun isMutating(commandLine: String): Boolean
    fun execute(commandLine: String): String
}

/** Default runtime: the existing allowlisted, app-private Kotlin terminal. */
internal class LocalWorkspaceRuntime(context: Context) : WorkspaceRuntime {
    private val terminal = WorkspaceTerminal(context.applicationContext)

    override fun isMutating(commandLine: String): Boolean {
        val validated = RuntimeCommandPolicy.validate(commandLine)
        return terminal.isMutating(validated)
    }

    override fun execute(commandLine: String): String =
        terminal.execute(RuntimeCommandPolicy.validate(commandLine))
}

/** Validation shared by local and future explicitly enabled runtime adapters. */
internal object RuntimeCommandPolicy {
    const val MAX_COMMAND_CHARS = 1_000

    fun validate(commandLine: String): String {
        require(commandLine.isNotBlank()) { "Команда не может быть пустой." }
        require(commandLine.length <= MAX_COMMAND_CHARS) { "Команда слишком длинная." }
        require('\\n' !in commandLine && '\\r' !in commandLine) {
            "Многострочные команды не поддерживаются."
        }
        require(commandLine.none { it.isISOControl() && it != '\\t' }) {
            "Управляющие символы в команде не поддерживаются."
        }
        return commandLine
    }
}
