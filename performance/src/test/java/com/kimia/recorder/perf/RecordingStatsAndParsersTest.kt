package com.kimia.recorder.perf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class RecordingStatsAndParsersTest {

    @Test
    fun steady60FpsIsMeasuredAs60() {
        val stats = RecordingStatsCollector(targetFps = 60)
        // 3 seconds at exactly 60fps, PTS step = 16666us (rounded).
        var pts = 0L
        repeat(181) {
            stats.onVideoFrame(pts)
            pts += 16_666
        }
        val snap = stats.snapshot()
        assertEquals(60.0, snap.recordingFps, 0.5)
        assertEquals(0L, snap.droppedFramesEstimate)
        assertEquals(181L, snap.totalFrames)
    }

    @Test
    fun ptsGapCountsAsDroppedEstimate() {
        val stats = RecordingStatsCollector(targetFps = 60)
        stats.onVideoFrame(0)
        stats.onVideoFrame(16_666)
        stats.onVideoFrame(116_666) // 100ms gap at 60fps ~ 5 missing frames
        val snap = stats.snapshot()
        // delta 100_000 / 16_666.7 = 6 intervals -> 5 dropped (rounded).
        assertEquals(5L, snap.droppedFramesEstimate)
        assertEquals(100_000L, snap.maxGapUs)
    }

    @Test
    fun nonMonotonicPtsIsCountedNotFedToFpsWindow() {
        val stats = RecordingStatsCollector(targetFps = 30)
        stats.onVideoFrame(1_000_000)
        stats.onVideoFrame(1_000_000) // duplicate
        assertEquals(1L, stats.snapshot().nonMonotonicFrames)
    }

    @Test
    fun latencyEmaTracksSamples() {
        val stats = RecordingStatsCollector(targetFps = 60)
        assertEquals(-1.0, stats.snapshot().encoderLatencyEmaMs, 1e-9)
        stats.onEncoderLatencySample(10.0)
        assertEquals(10.0, stats.snapshot().encoderLatencyEmaMs, 1e-9)
        stats.onEncoderLatencySample(20.0) // EMA: 10 + 0.2*(20-10) = 12
        assertEquals(12.0, stats.snapshot().encoderLatencyEmaMs, 1e-9)
    }

    @Test
    fun parseSelfStatWithTrickyComm() {
        // comm contains a ')' and a space - parser must anchor on the LAST ')'.
        val line = "1234 (weird ) comm) R 1 2 3 4 5 6 7 8 9 10 300 25 0 0 0 0 20 0"
        val ticks = ProcFileParsers.parseSelfStat(line)
        assertNotNull(ticks)
        assertEquals(300L, ticks!!.utime)
        assertEquals(25L, ticks.stime)
    }

    @Test
    fun parseSelfStatRejectsGarbage() {
        assertNull(ProcFileParsers.parseSelfStat("not a stat line"))
        assertNull(ProcFileParsers.parseSelfStat(""))
    }

    @Test
    fun cpuPercentMath() {
        val pct = ProcFileParsers.cpuPercentOfOneCore(
            prev = ProcFileParsers.CpuTicks(utime = 100, stime = 50),
            curr = ProcFileParsers.CpuTicks(utime = 200, stime = 100),
            elapsedSeconds = 1.0,
            ticksPerSecond = 100.0,
        )
        // delta = 150 ticks = 1.5s of CPU in 1.0s wall = 150% of one core.
        assertEquals(150.0, pct, 1e-9)
    }

    @Test
    fun vmRssParsing() {
        val status = "Name:\tapp\nVmRSS:\t   123456 kB\nVmSize:\t999 kB\n"
        assertEquals(123_456L, ProcFileParsers.parseVmRssKb(status))
        assertNull(ProcFileParsers.parseVmRssKb("Name:\tapp\n"))
    }

    @Test
    fun thermalParsing() {
        assertEquals(42.5, ProcFileParsers.parseThermalMillidegrees("42500")!!, 1e-9)
        val zones = ProcFileParsers.parseThermalZoneLines(
            listOf("cpu-thermal=42.5", "badline", "gpu-thermal=notanumber", "=1.0"),
        )
        assertEquals(1, zones.size)
        assertEquals("cpu-thermal", zones[0].type)
    }
}
