package dev.hopline.client

import org.junit.jupiter.api.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertEquals

class PresenceCacheTest {
    private var clock = 5_000L

    @Test
    fun `second call within ttl does not probe again`() {
        val cache = PresenceCache(30_000) { clock }
        val calls = AtomicInteger()
        val probe = { calls.incrementAndGet(); PresenceResult.Online(12) }
        assertEquals(PresenceResult.Online(12), cache.get("k", probe))
        clock += 29_000
        cache.get("k", probe)
        assertEquals(1, calls.get())
    }

    @Test
    fun `probes again after ttl`() {
        val cache = PresenceCache(30_000) { clock }
        val calls = AtomicInteger()
        val probe = { calls.incrementAndGet(); PresenceResult.Offline }
        cache.get("k", probe)
        clock += 30_001
        cache.get("k", probe)
        assertEquals(2, calls.get())
    }

    @Test
    fun `concurrent callers share one probe`() {
        val cache = PresenceCache(30_000) { clock }
        val calls = AtomicInteger()
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val probe = {
            calls.incrementAndGet()
            started.countDown()
            release.await(5, TimeUnit.SECONDS)
            PresenceResult.Online(7)
        }
        val pool = Executors.newFixedThreadPool(2)
        try {
            val first = pool.submit<PresenceResult> { cache.get("k", probe) }
            started.await(5, TimeUnit.SECONDS)
            val second = pool.submit<PresenceResult> { cache.get("k", probe) }
            Thread.sleep(100)
            release.countDown()
            assertEquals(PresenceResult.Online(7), first.get(5, TimeUnit.SECONDS))
            assertEquals(PresenceResult.Online(7), second.get(5, TimeUnit.SECONDS))
            assertEquals(1, calls.get())
        } finally {
            pool.shutdownNow()
        }
    }
}
