package com.kimia.recorder.core.muxer

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AnnexBConfigTest {

    private fun bytes(vararg values: Int): ByteArray = ByteArray(values.size) { values[it].toByte() }

    private val sps = bytes(0x67, 0x42, 0x00, 0x1E, 0xDA, 0x02, 0x80, 0xB7, 0xFE)
    private val pps = bytes(0x68, 0xCE, 0x38, 0x80)

    private fun annexB(startCodeLen4: Boolean, vararg nals: ByteArray): ByteArray {
        val out = mutableListOf<Byte>()
        fun push(data: ByteArray) {
            for (b in data) out.add(b)
        }
        for (nal in nals) {
            push(if (startCodeLen4) bytes(0, 0, 0, 1) else bytes(0, 0, 1))
            push(nal)
        }
        return out.toByteArray()
    }

    @Test
    fun fourByteStartCodes() {
        val (gotSps, gotPps) = AnnexBConfig.extractAvcSpsPps(annexB(true, sps, pps))!!
        assertArrayEquals(sps, gotSps)
        assertArrayEquals(pps, gotPps)
    }

    @Test
    fun threeByteStartCodes() {
        val (gotSps, gotPps) = AnnexBConfig.extractAvcSpsPps(annexB(false, sps, pps))!!
        assertArrayEquals(sps, gotSps)
        assertArrayEquals(pps, gotPps)
    }

    @Test
    fun mixedStartCodesAndSeiSkipped() {
        val sei = bytes(0x06, 0x05, 0x04, 0xB5, 0x00, 0x31)
        val config = annexB(false, sei, sps) + annexB(true, pps)
        val (gotSps, gotPps) = AnnexBConfig.extractAvcSpsPps(config)!!
        assertArrayEquals(sps, gotSps)
        assertArrayEquals(pps, gotPps)
    }

    @Test
    fun emulationPreventionBytesStayInsideNal() {
        // 00 00 03 sequence inside an SPS payload must not split the NAL.
        val spsWithEp = bytes(0x67, 0x42, 0x00, 0x00, 0x03, 0x00, 0x1E, 0x00, 0x00, 0x03, 0x01)
        val (gotSps, gotPps) = AnnexBConfig.extractAvcSpsPps(annexB(true, spsWithEp, pps))!!
        assertArrayEquals(spsWithEp, gotSps)
        assertArrayEquals(pps, gotPps)
    }

    @Test
    fun missingPpsReturnsNull() {
        assertNull(AnnexBConfig.extractAvcSpsPps(annexB(true, sps)))
    }

    @Test
    fun nonConfigBytesReturnNull() {
        assertNull(AnnexBConfig.extractAvcSpsPps(bytes(1, 2, 3, 4, 5)))
        assertEquals(0, AnnexBConfig.splitNals(ByteArray(0)).size)
    }
}
