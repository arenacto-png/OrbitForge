package com.orbitforge.mobile.diagnostics

import android.content.Context
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Lightweight diagnostic log. Never pass raw API keys, Authorization headers, or full prompts here.
 * The redactor is defense-in-depth, not a substitute for avoiding secret logging.
 */
object DiagnosticLog {
    private const val PREFS = "orbitforge_diagnostics"
    private const val KEY_LINES = "lines"
    private const val MAX_LINES = 300

    @Synchronized
    fun add(context: Context, level: String, tag: String, message: String) {
        val safe = redact(message).replace('\n', ' ').take(700)
        val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date())
        val line = "$stamp [$level] [$tag] $safe"
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val old = sanitizeStoredLines(prefs.getString(KEY_LINES, "").orEmpty())
        val lines = (old.lines().filter { it.isNotBlank() } + line).takeLast(MAX_LINES)
        prefs.edit().putString(KEY_LINES, lines.joinToString("\n")).apply()
    }

    fun recordCrash(context: Context, throwable: Throwable) {
        add(context, "FATAL", "Crash", "Uncaught ${throwable.javaClass.name}: ${throwable.message ?: "no message"}")
        throwable.stackTrace.take(12).forEach { frame ->
            add(context, "FATAL", "Crash", "at $frame")
        }
        throwable.cause?.let { cause ->
            add(context, "FATAL", "Crash", "Caused by ${cause.javaClass.name}: ${cause.message ?: "no message"}")
            cause.stackTrace.take(6).forEach { frame -> add(context, "FATAL", "Crash", "at $frame") }
        }
    }

    @Synchronized
    fun read(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_LINES, "").orEmpty()
        val safe = sanitizeStoredLines(raw)
        if (safe != raw) prefs.edit().putString(KEY_LINES, safe).apply()
        return safe.ifBlank { "Пока нет диагностических записей." }
    }

    // Redact the complete stored payload so multi-line private-key blocks cannot survive line-by-line cleanup.
    internal fun sanitizeStoredLines(input: String): String = redact(input)

    fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY_LINES).apply()
        add(context, "INFO", "Diagnostics", "Журнал очищен")
    }

    fun redact(input: String): String {
        var result = input
        // Process multi-line private-key blocks before single-line assignment patterns can split their markers.
        PRIVATE_KEY_BLOCKS.forEach { pattern -> result = pattern.replace(result, "[REDACTED_PRIVATE_KEY]") }
        result = DOUBLE_QUOTED_SECRET_ASSIGNMENT.replace(result, "$1\"[REDACTED]\"")
        result = SINGLE_QUOTED_SECRET_ASSIGNMENT.replace(result, "$1'[REDACTED]'")
        result = UNQUOTED_SECRET_ASSIGNMENT.replace(result, "$1[REDACTED]")
        result = AUTHORIZATION_HEADER.replace(result, "$1[REDACTED]")
        result = COOKIE_HEADER.replace(result, "$1[REDACTED]")

        val patterns = listOf(
            Regex("(?i)(sk-[A-Za-z0-9_-]{8,})") to "[REDACTED_API_KEY]",
            Regex("(?i)(gh[pousr]_[A-Za-z0-9]{20,}|github_pat_[A-Za-z0-9_]{20,})") to "[REDACTED_GITHUB_TOKEN]",
            Regex("(?i)(Bearer\\s+)[A-Za-z0-9._~+/=-]{8,}") to "$1[REDACTED]",
            Regex("(?<![A-Za-z0-9])(?:AKIA|ASIA)[A-Z0-9]{16}(?![A-Za-z0-9])") to "[REDACTED_AWS_KEY]",
            Regex("(?<![A-Za-z0-9])AIza[0-9A-Za-z_-]{30,}(?![A-Za-z0-9_-])") to "[REDACTED_GOOGLE_API_KEY]",
            Regex("(?<![A-Za-z0-9])xox[a-z]-[A-Za-z0-9-]{10,}(?![A-Za-z0-9-])") to "[REDACTED_SLACK_TOKEN]",
            Regex("(?<![A-Za-z0-9_-])eyJ[A-Za-z0-9_-]{5,}\\.[A-Za-z0-9_-]{5,}\\.[A-Za-z0-9_-]{5,}(?![A-Za-z0-9_-])") to "[REDACTED_JWT]",
        )
        patterns.forEach { (regex, replacement) -> result = regex.replace(result, replacement) }
        return result
    }

    private val PRIVATE_KEY_BLOCKS = listOf(
        Regex("(?s)-----BEGIN [A-Z0-9 ]*PRIVATE KEY-----.*?-----END [A-Z0-9 ]*PRIVATE KEY-----"),
        Regex("(?s)-----BEGIN PGP PRIVATE KEY BLOCK-----.*?-----END PGP PRIVATE KEY BLOCK-----")
    )

    private const val SECRET_ASSIGNMENT_KEY =
        """(?<![A-Za-z0-9])["']?(?:api[_-]?key|access[_-]?token|refresh[_-]?token|client[_-]?secret|private[_-]?key|authorization|token|secret|password|cookie)["']?\s*[:=]\s*"""

    private val AUTHORIZATION_HEADER =
        Regex("(?i)((?:proxy-)?authorization\\s*[:=]\\s*)[^\\r\\n]+")

    private val COOKIE_HEADER =
        Regex("(?i)((?:set-)?cookie\\s*[:=]\\s*)[^\\r\\n]+")

    private val DOUBLE_QUOTED_SECRET_ASSIGNMENT =
        Regex("(?i)($SECRET_ASSIGNMENT_KEY)\"(?:\\\\.|[^\"\\\\])*\"")

    private val SINGLE_QUOTED_SECRET_ASSIGNMENT =
        Regex("(?i)($SECRET_ASSIGNMENT_KEY)'(?:\\\\.|[^'\\\\])*'")

    private val UNQUOTED_SECRET_ASSIGNMENT =
        Regex("(?i)($SECRET_ASSIGNMENT_KEY)(?![\"']|\\[REDACTED(?:_[A-Z_]+)?\\])([^\\s,;{}\\]]+)")
}
