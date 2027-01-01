package com.orbitforge.mobile.agent

/**
 * Serializes app-controlled workspace mutations within this process.
 *
 * The monitor is reentrant so a multi-file operation can hold the lock while calling
 * the ordinary atomic single-file writer. It does not protect against external processes,
 * SAF providers, or a process crash between separate file replacements.
 */
internal object WorkspaceMutationLock {
    private val monitor = Any()

    fun <T> withLock(block: () -> T): T = synchronized(monitor, block)
}
