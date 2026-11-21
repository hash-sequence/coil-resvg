package com.hashsequence.coilresvg

import java.lang.ref.PhantomReference
import java.lang.ref.ReferenceQueue
import java.util.concurrent.atomic.AtomicBoolean

/** Reference-queue cleanup also works on Android API 23, without java.lang.ref.Cleaner. */
internal object NativeCleaner {
    private val queue = ReferenceQueue<Any>()
    private val lock = Any()
    private val references = mutableSetOf<Cleanable>()
    private var worker: Thread? = null

    fun register(owner: Any, action: Runnable): Cleanable = synchronized(lock) {
        val reference = Cleanable(owner, action)
        references.add(reference)
        if (worker == null) {
            try {
                val thread = Thread(::drain, "coil-resvg-cleaner").apply { isDaemon = true }
                worker = thread
                thread.start()
            } catch (failure: Throwable) {
                worker = null
                references.remove(reference)
                reference.clear()
                throw failure
            }
        }
        reference
    }

    private fun drain() {
        while (true) {
            try {
                (queue.remove(1_000) as? Cleanable)?.clean()
            } catch (_: Throwable) {
                // One failing cleanup must not prevent later resources from being released.
            }
            synchronized(lock) {
                if (references.isEmpty()) {
                    // Do not keep a library class loader alive with a permanently running thread.
                    worker = null
                    return
                }
            }
        }
    }

    class Cleanable internal constructor(owner: Any, private val action: Runnable) : PhantomReference<Any>(owner, queue) {
        private val cleaned = AtomicBoolean(false)

        fun clean() {
            if (cleaned.compareAndSet(false, true)) {
                try {
                    action.run()
                } finally {
                    synchronized(lock) { references.remove(this) }
                    clear()
                }
            }
        }
    }
}
