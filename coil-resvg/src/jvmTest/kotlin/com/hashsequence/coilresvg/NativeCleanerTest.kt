package com.hashsequence.coilresvg

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class NativeCleanerTest {
    @Test
    fun `queued and explicit cleanup release a resource exactly once`() {
        val calls = AtomicInteger()
        val finished = CountDownLatch(1)
        val cleanable = NativeCleaner.register(Any()) {
            calls.incrementAndGet()
            finished.countDown()
        }
        cleanable.enqueue()
        assertTrue(finished.await(5, TimeUnit.SECONDS))
        cleanable.clean()
        cleanable.clean()
        assertEquals(1, calls.get())
    }

    @Test
    fun `a failed callback does not stop later cleanup`() {
        val failed = CountDownLatch(1)
        NativeCleaner.register(Any()) {
            failed.countDown()
            error("Expected cleanup failure")
        }.enqueue()
        assertTrue(failed.await(5, TimeUnit.SECONDS))
        val finished = CountDownLatch(1)
        NativeCleaner.register(Any()) { finished.countDown() }.enqueue()
        assertTrue(finished.await(5, TimeUnit.SECONDS))
    }
}
