package com.velocity.browser.downloader

import kotlinx.coroutines.delay
import java.util.concurrent.atomic.AtomicLong

/**
 * Lightweight, lock-free-friendly shared bandwidth limiter used across parallel download workers.
 * Zero overhead when limitBytesPerSec <= 0L (Unlimited).
 */
class SpeedLimiter(
    @Volatile
    private var limitProvider: () -> Long = { 0L }
) {
    private val nextAllowedTimeNs = AtomicLong(0L)

    fun setLimitProvider(provider: () -> Long) {
        limitProvider = provider
    }

    /**
     * Blocks the current IO thread (non-busy sleep) just enough to honor the active bytes/sec cap.
     */
    fun throttleBlocking(bytesRead: Int) {
        if (bytesRead <= 0) return
        val cap = limitProvider()
        if (cap <= 0L) return

        val requiredNs = (bytesRead.toLong() * 1_000_000_000L) / cap
        val now = System.nanoTime()
        while (true) {
            val prev = nextAllowedTimeNs.get()
            val base = if (prev > now) prev else now
            val next = base + requiredNs
            if (nextAllowedTimeNs.compareAndSet(prev, next)) {
                val sleepNs = base - now
                if (sleepNs > 500_000L) {
                    val ms = (sleepNs / 1_000_000L).coerceAtMost(500L)
                    val nanos = (sleepNs % 1_000_000L).toInt()
                    runCatching { Thread.sleep(ms, nanos) }
                }
                return
            }
        }
    }

    suspend fun throttleSuspend(bytesRead: Int) {
        if (bytesRead <= 0) return
        val cap = limitProvider()
        if (cap <= 0L) return
        val sleepMs = reserveSleepMillis(bytesRead, cap)
        if (sleepMs > 0L) delay(sleepMs.coerceAtMost(500L))
    }

    fun reserveSleepMillis(bytesRead: Int, capBytesPerSec: Long): Long {
        if (bytesRead <= 0 || capBytesPerSec <= 0L) return 0L
        val requiredNs = (bytesRead.toLong() * 1_000_000_000L) / capBytesPerSec
        val now = System.nanoTime()
        while (true) {
            val prev = nextAllowedTimeNs.get()
            val base = if (prev > now) prev else now
            val next = base + requiredNs
            if (nextAllowedTimeNs.compareAndSet(prev, next)) {
                val sleepNs = base - now
                return if (sleepNs > 0L) sleepNs / 1_000_000L else 0L
            }
        }
    }

    fun reset() {
        nextAllowedTimeNs.set(0L)
    }
}
