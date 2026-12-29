package com.kimia.recorder.root

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RootExtensionTest {

    private val noFiles = RootHeuristics.FileProbe { false }
    private val noPackages = RootHeuristics.PackageProbe { false }

    @Test
    fun stockDeviceIsNotRoot() {
        val a = RootHeuristics.assessHeuristics(noFiles, noPackages, buildTags = "release-keys")
        assertEquals(RootHeuristics.RootState.NOT_ROOT, a.state)
        assertTrue(a.indicators.isEmpty())
        assertNull(a.suBinaryPath)
    }

    @Test
    fun suBinaryPresenceIsLikelyRoot() {
        val files = RootHeuristics.FileProbe { it == "/system/xbin/su" }
        val a = RootHeuristics.assessHeuristics(files, noPackages, buildTags = "release-keys")
        assertEquals(RootHeuristics.RootState.LIKELY_ROOT, a.state)
        assertEquals("/system/xbin/su", a.suBinaryPath)
        assertTrue(a.indicators.any { "su binary" in it })
    }

    @Test
    fun testKeysAndMagiskAreIndicators() {
        val packages = RootHeuristics.PackageProbe { it == "com.topjohnwu.magisk" }
        val a = RootHeuristics.assessHeuristics(noFiles, packages, buildTags = "test-keys")
        assertEquals(RootHeuristics.RootState.LIKELY_ROOT, a.state)
        assertEquals(2, a.indicators.size)
    }

    @Test
    fun onlyUidZeroProbeConfirmsRoot() {
        val base = RootHeuristics.assessHeuristics(
            RootHeuristics.FileProbe { it == "/system/bin/su" },
            noPackages,
            buildTags = "release-keys",
        )
        assertEquals(
            RootHeuristics.RootState.CONFIRMED_ROOT,
            RootHeuristics.confirmWithSuProbe(base) { "uid=0(root) gid=0(root) groups=0(root)" }.state,
        )
        // Non-zero uid, empty output, and failure must NEVER confirm.
        assertEquals(
            RootHeuristics.RootState.LIKELY_ROOT,
            RootHeuristics.confirmWithSuProbe(base) { "uid=10123(u0_a123)" }.state,
        )
        assertEquals(
            RootHeuristics.RootState.LIKELY_ROOT,
            RootHeuristics.confirmWithSuProbe(base) { null }.state,
        )
        assertEquals(
            RootHeuristics.RootState.LIKELY_ROOT,
            RootHeuristics.confirmWithSuProbe(base) { "" }.state,
        )
    }

    @Test
    fun cpuInfoParsing() {
        val info = RootDiagnostics.parseCpuInfo(
            """
            processor	: 0
            model name	: ARMv8 Processor rev 4 (v8l)
            processor	: 1
            Hardware	: Qualcomm Technologies, Inc SDM732G
            """.trimIndent(),
        )
        assertEquals("ARMv8 Processor rev 4 (v8l)", info.model)
        assertEquals("Qualcomm Technologies, Inc SDM732G", info.hardware)
        assertEquals(2, info.processorCount)
    }

    @Test
    fun memInfoParsing() {
        val mem = RootDiagnostics.parseMemInfo("MemTotal:        8012296 kB\nMemAvailable:    4234567 kB\n")
        assertEquals(8_012_296L, mem.totalKb)
        assertEquals(4_234_567L, mem.availableKb)
    }

    @Test
    fun hottestZoneOrUnavailable() {
        val hot = RootDiagnostics.hottestZone(listOf("cpu-thermal=41.0", "gpu-thermal=55.5"))
        assertEquals("gpu-thermal", hot?.type)
        assertEquals(55.5, hot!!.tempCelsius, 1e-9)
        assertNull(RootDiagnostics.hottestZone(emptyList()))
        assertEquals("unavailable", RootDiagnostics.formatCelsius(null))
        assertEquals("42.5 °C", RootDiagnostics.formatCelsius("42500"))
    }
}
