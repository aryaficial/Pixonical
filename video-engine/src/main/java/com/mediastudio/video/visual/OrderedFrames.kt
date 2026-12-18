package com.mediastudio.video.visual

import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit

/**
 * Draws frames on several processors and hands them on in their proper order. Each of the
 * [workers] draws one frame at a time into one of the [buffers]; no more frames are in progress
 * or waiting than there are buffers, which bounds the memory used.
 */
class OrderedFrames<W, B>(private val workers: List<W>, private val buffers: List<B>) {
    init {
        require(workers.isNotEmpty() && buffers.isNotEmpty())
    }

    /**
     * Calls [draw] for frames 0 until [count] in the background and [use] for each of them in
     * order on the calling thread. A buffer is drawn over again only after [use] has returned. If
     * either throws, no drawing is still running when this returns.
     */
    fun run(count: Int, draw: (W, B, Int) -> Unit, use: (Int, B) -> Unit) {
        val pool = Executors.newFixedThreadPool(workers.size)
        val free = ArrayDeque(buffers)
        val idle = ArrayBlockingQueue(workers.size, false, workers)
        val waiting = ArrayDeque<Pair<B, Future<*>>>()
        try {
            var next = 0
            var used = 0
            while (used < count) {
                while (next < count && free.isNotEmpty()) {
                    val buffer = free.removeFirst()
                    val index = next++
                    waiting.addLast(buffer to pool.submit {
                        val worker = idle.take()
                        try {
                            draw(worker, buffer, index)
                        } finally {
                            idle.put(worker)
                        }
                    })
                }
                val (buffer, drawing) = waiting.removeFirst()
                try {
                    drawing.get()
                } catch (e: ExecutionException) {
                    throw e.cause ?: e
                }
                use(used, buffer)
                free.addLast(buffer)
                used++
            }
        } finally {
            // Frames not started are dropped; frames being drawn are finished first.
            waiting.forEach { it.second.cancel(false) }
            pool.shutdown()
            while (!pool.awaitTermination(1, TimeUnit.SECONDS)) Unit
        }
    }
}
