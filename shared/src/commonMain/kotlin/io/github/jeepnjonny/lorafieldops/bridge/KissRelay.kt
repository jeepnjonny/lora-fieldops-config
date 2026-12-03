package io.github.jeepnjonny.lorafieldops.bridge

import io.github.jeepnjonny.lorafieldops.serial.Ax25
import io.github.jeepnjonny.lorafieldops.serial.KissDeframer
import io.github.jeepnjonny.lorafieldops.serial.kissEncode

/**
 * Filters KISS traffic between the tracker and a KISS client. Each direction keeps its
 * own [KissDeframer], since frames can arrive split across BLE notifications or TCP reads.
 * Not thread-safe; use one instance per stream.
 */
class KissRelay {
    private val deframer = KissDeframer()

    /**
     * Tracker → client. Passes on data frames only, re-encoded on port 0. The tracker
     * may follow a received frame with a SetHardware frame carrying its RSSI/SNR; that is
     * this firmware's own extension, and a generic KISS client shouldn't have to parse it.
     */
    fun fromTracker(bytes: ByteArray): List<ByteArray> =
        deframer.feed(bytes).filter { it.isData && it.payload.isNotEmpty() }.map { kissEncode(it.payload) }

    /**
     * Client → tracker. Passes on data frames that hold a decodable AX.25 UI frame,
     * re-encoded on port 0 (the tracker has one radio). KISS parameter frames (TX delay,
     * persistence…) are dropped: the tracker sets its own radio timing.
     */
    fun fromClient(bytes: ByteArray): List<ByteArray> =
        deframer.feed(bytes).filter { it.isData && Ax25.decode(it.payload) != null }.map { kissEncode(it.payload) }
}
