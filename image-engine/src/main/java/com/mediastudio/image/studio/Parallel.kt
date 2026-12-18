package com.mediastudio.image.studio

import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors

/** Splits row work across the processor cores. */
object Parallel {
    private val threads = Runtime.getRuntime().availableProcessors().coerceIn(1, 6)
    private val pool = Executors.newFixedThreadPool(threads) { task ->
        Thread(task, "pixels").apply { isDaemon = true }
    }

    /** A second, smaller and lower priority pool, so that saving never holds up the live picture. */
    private val quietThreads = (threads / 2).coerceAtLeast(1)
    private val quietPool = Executors.newFixedThreadPool(quietThreads) { task ->
        Thread(task, "pixels-quiet").apply {
            isDaemon = true
            priority = Thread.NORM_PRIORITY - 1
        }
    }
    private val quiet = ThreadLocal<Boolean>()

    /** Runs [block], which must not suspend, with its row work kept away from the main pool. */
    fun <T> background(block: () -> T): T {
        val before = quiet.get()
        quiet.set(true)
        try {
            return block()
        } finally {
            quiet.set(before)
        }
    }

    fun rows(height: Int, block: (from: Int, to: Int) -> Unit) {
        if (height < 64 || threads == 1) {
            block(0, height)
            return
        }
        val parts = threads * 2
        val tasks = (0 until parts).map { i ->
            Callable { block(height * i / parts, height * (i + 1) / parts) }
        }
        try {
            (if (quiet.get() == true) quietPool else pool).invokeAll(tasks).forEach { it.get() }
        } catch (e: ExecutionException) {
            throw e.cause ?: e
        }
    }
}
