package com.crowleysimon.rss.ui

import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** A Clock whose instant can be moved, so a ticker can be observed over time. */
private class MutableClock(private var millis: Long) : Clock() {
    fun set(value: Long) {
        millis = value
    }

    override fun getZone(): ZoneId = ZoneId.of("UTC")
    override fun withZone(zone: ZoneId?): Clock = this
    override fun instant(): Instant = Instant.ofEpochMilli(millis)
    override fun millis(): Long = millis
}

@OptIn(ExperimentalCoroutinesApi::class)
class NowTickerTest {
    @Test
    fun `the ticker reads the injected clock`() = runTest {
        // TimelineScreen used to build its own ticker inline and call
        // System.currentTimeMillis() inside it, so the value it displayed could
        // not be controlled from a test. The clock is the only source now.
        assertEquals(42L, nowTicker(MutableClock(42L), 60_000L).first())
    }

    @Test
    fun `an article published in the future is not yet relative-elapsed`() = runTest {
        val clock = MutableClock(1_000L)
        val now = nowTicker(clock, 60_000L).first()
        assertEquals(false, 2_000L <= now)
        assertEquals(true, 500L <= now)
    }
}
