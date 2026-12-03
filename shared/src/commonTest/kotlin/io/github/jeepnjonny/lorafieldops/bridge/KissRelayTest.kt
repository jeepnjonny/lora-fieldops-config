package io.github.jeepnjonny.lorafieldops.bridge

import io.github.jeepnjonny.lorafieldops.platform.encodeLatin1
import io.github.jeepnjonny.lorafieldops.serial.Ax25
import io.github.jeepnjonny.lorafieldops.serial.Ax25Address
import io.github.jeepnjonny.lorafieldops.serial.KISS_CMD_SET_HARDWARE
import io.github.jeepnjonny.lorafieldops.serial.kissEncode
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class KissRelayTest {

    private fun ui(info: String, src: String = "K7ABC", ssid: Int = 9): ByteArray =
        Ax25.encode(Ax25Address("APDR16", 0), Ax25Address(src, ssid), listOf(Ax25Address("WIDE1", 1)), info.encodeLatin1())

    @Test
    fun trackerDataFramesPassThrough() {
        val frame = kissEncode(ui(":N0CALL   :hello{01"))
        val out = KissRelay().fromTracker(frame)
        assertEquals(1, out.size)
        assertContentEquals(frame, out[0])
    }

    @Test
    fun trackerSignalReportsAreDropped() {
        val data = kissEncode(ui(">status"))
        val report = kissEncode("RSSI:-97,SNR:7.5".encodeLatin1(), command = KISS_CMD_SET_HARDWARE)
        val out = KissRelay().fromTracker(data + report)
        assertEquals(1, out.size)
        assertContentEquals(data, out[0])
    }

    @Test
    fun framesSplitAcrossReadsAreReassembled() {
        val frame = kissEncode(ui(":N0CALL   :a longer message that spans pieces{42"))
        val relay = KissRelay()
        val pieces = frame.toList().chunked(7).map { it.toByteArray() }
        val out = pieces.flatMap { relay.fromClient(it) }
        assertEquals(1, out.size)
        assertContentEquals(frame, out[0])
    }

    @Test
    fun clientFrameOnOtherPortIsSentOnPortZero() {
        val payload = ui(":N0CALL   :hi{1")
        val out = KissRelay().fromClient(kissEncode(payload, port = 3))
        assertEquals(1, out.size)
        assertContentEquals(kissEncode(payload), out[0])
    }

    @Test
    fun clientParameterAndJunkFramesAreDropped() {
        val txDelay = kissEncode(byteArrayOf(50), command = 0x01)
        val junk = kissEncode("not ax25".encodeLatin1())
        assertTrue(KissRelay().fromClient(txDelay + junk).isEmpty())
    }

    @Test
    fun escapedBytesSurviveTheRoundTrip() {
        // FEND and FESC inside the info field must be escaped again on the way out.
        val payload = ui(":N0CALL   :xÀyÛz")
        val out = KissRelay().fromClient(kissEncode(payload))
        assertEquals(1, out.size)
        assertContentEquals(kissEncode(payload), out[0])
    }

    @Test
    fun portValidation() {
        assertNull(bridgePortError("8001"))
        assertNull(bridgePortError(" 65535 "))
        assertNotNull(bridgePortError(""))
        assertNotNull(bridgePortError("80"))
        assertNotNull(bridgePortError("70000"))
        assertNotNull(bridgePortError("abc"))
    }
}
