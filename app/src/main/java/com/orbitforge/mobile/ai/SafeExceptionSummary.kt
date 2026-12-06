package com.orbitforge.mobile.ai

import com.orbitforge.mobile.diagnostics.DiagnosticLog

/** Produces bounded, credential-redacted exception text for user-visible and diagnostic surfaces. */
internal object SafeExceptionSummary {
    fun configuration(error: Throwable): String =
        "Некорректная конфигурация API (${error.javaClass.simpleName})."

    fun detail(error: Throwable, maxChars: Int = 300): String {
        require(maxChars in 1..2_000)
        return DiagnosticLog.redact(error.message.orEmpty())
            .replace(Regex("[\\r\\n\\t]+"), " ")
            .take(maxChars)
            .ifBlank { error.javaClass.simpleName }
    }
}
