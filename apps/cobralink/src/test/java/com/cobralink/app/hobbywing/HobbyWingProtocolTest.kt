package com.cobralink.app.hobbywing

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HobbyWingProtocolTest {

    @Test
    fun crc16ModbusMatchesStandardVector() {
        val vector = "123456789".toByteArray(Charsets.US_ASCII)
        assertEquals(0x4B37, HobbyWingProtocol.crc16Modbus(vector))
    }

    @Test
    fun classicReadFrameHasValidHeaderAndCrc() {
        val frame = HobbyWingProtocol.buildClassicRead(0x01, HobbyWingProtocol.ADDR_HAND, 1)
        assertEquals(10, frame.size)
        assertEquals(0x01.toByte(), frame[0])
        assertEquals(0xFE.toByte(), frame[1])
        assertEquals(0x04.toByte(), frame[2])
        assertEquals(0x03.toByte(), frame[3])
        assertEquals(0x24.toByte(), frame[4])
        assertEquals(0x2C.toByte(), frame[5])
        assertTrue(HobbyWingProtocol.verifyModbusCrc(frame))
    }

    @Test
    fun classicWriteSingleFrameHasValidCrc() {
        val frame = HobbyWingProtocol.buildClassicWriteSingle(0x01, HobbyWingProtocol.ADDR_ESC_M_PARAMS_S, 0x05)
        assertEquals(10, frame.size)
        assertEquals(0x06.toByte(), frame[3])
        assertEquals(0x05.toByte(), frame[6])
        assertTrue(HobbyWingProtocol.verifyModbusCrc(frame))
    }

    @Test
    fun slipEncodeDecodeRoundTripEscapesSpecialBytes() {
        val raw = byteArrayOf(0x01, HobbyWingProtocol.SLIP_END, 0x22, HobbyWingProtocol.SLIP_ESC, 0x33)
        val encoded = HobbyWingProtocol.slipEncode(raw)
        assertEquals(HobbyWingProtocol.SLIP_END, encoded.first())
        assertEquals(HobbyWingProtocol.SLIP_END, encoded.last())
        val decoded = HobbyWingProtocol.slipDecodeFrames(encoded)
        assertEquals(1, decoded.size)
        assertArrayEquals(raw, decoded.first())
    }

    @Test
    fun hbusRecognizeFrameRoundTripsCleanly() {
        val slipped = HobbyWingProtocol.buildHbusRecognize()
        val unslipped = HobbyWingProtocol.slipDecodeFrames(slipped)
        assertEquals(1, unslipped.size)
        val parsed = HobbyWingProtocol.parseHbusFrame(unslipped.first())
        assertNotNull(parsed)
        assertEquals(0x3F, parsed!!.deviceId)
        assertEquals(HobbyWingProtocol.FUNC_ID_RECOGNIZE, parsed.funcCode)
        assertArrayEquals(byteArrayOf(0x01), parsed.data)
    }

    @Test
    fun passwordAuthCommandAndResponseVerification() {
        val cmd = HobbyWingProtocol.buildPasswordAuthCommand("000000")
        assertEquals("AT+PWD[000000]", cmd.toString(Charsets.UTF_8))
        assertTrue(HobbyWingProtocol.isPasswordAuthAccepted("OK+PWD".toByteArray()))
        assertTrue(HobbyWingProtocol.isPasswordAuthAccepted("OK+PWD:N".toByteArray()))
        assertTrue(HobbyWingProtocol.isPasswordAuthAccepted("ERR+AT".toByteArray()))
        assertFalse(HobbyWingProtocol.isPasswordAuthAccepted("FAIL".toByteArray()))
    }
}
