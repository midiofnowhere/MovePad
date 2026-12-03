package com.movepad

import android.content.Context
import android.media.midi.MidiDevice
import android.media.midi.MidiDeviceInfo
import android.media.midi.MidiInputPort
import android.media.midi.MidiManager
import android.os.Handler
import android.os.Looper
import android.os.Process
import java.io.IOException
import java.util.concurrent.locks.LockSupport

/**
 * Wraps android.media.midi. The phone is the USB host; we open the Move's *input* port
 * (the port that receives data from us) and write raw MIDI bytes to it.
 * Only the messages Move Standalone understands are exposed: Note On/Off, Poly Aftertouch,
 * Pitch Bend, Clock/Start/Stop, plus raw bytes for Schwung macros.
 */
class MidiEngine(
    context: Context,
    private val onStatus: (connected: Boolean, text: String) -> Unit
) {
    private val manager = context.getSystemService(Context.MIDI_SERVICE) as MidiManager
    private val main = Handler(Looper.getMainLooper())
    private val lock = Any()

    private var device: MidiDevice? = null
    private var port: MidiInputPort? = null
    private var currentId = -1

    /** 0..15 = single channel, -1 = send on all 16 channels. */
    @Volatile var channel = 0
    @Volatile var bpm = 120.0
    @Volatile private var clockRunning = false
    private var clockThread: Thread? = null

    val isPlaying: Boolean get() = clockRunning

    private val callback = object : MidiManager.DeviceCallback() {
        override fun onDeviceAdded(info: MidiDeviceInfo) {
            if (port == null) autoConnect()
        }

        override fun onDeviceRemoved(info: MidiDeviceInfo) {
            if (info.id == currentId) closePort("DISCONNECTED")
        }
    }

    // ---------------------------------------------------------------- connection

    fun start() {
        manager.registerDeviceCallback(callback, main)
        autoConnect()
    }

    fun shutdown() {
        try { manager.unregisterDeviceCallback(callback) } catch (_: Exception) {}
        stopClock()
        closePort(null)
    }

    private fun deviceName(info: MidiDeviceInfo): String {
        val p = info.properties
        return p.getString(MidiDeviceInfo.PROPERTY_NAME)
            ?: p.getString(MidiDeviceInfo.PROPERTY_PRODUCT)
            ?: "USB MIDI"
    }

    private fun isMove(info: MidiDeviceInfo): Boolean {
        val p = info.properties
        val t = listOfNotNull(
            p.getString(MidiDeviceInfo.PROPERTY_NAME),
            p.getString(MidiDeviceInfo.PROPERTY_PRODUCT),
            p.getString(MidiDeviceInfo.PROPERTY_MANUFACTURER)
        ).joinToString(" ").lowercase()
        return t.contains("move")
    }

    private fun inputPorts(info: MidiDeviceInfo) =
        info.ports.filter { it.type == MidiDeviceInfo.PortInfo.TYPE_INPUT }

    /** Finds the Move (preferring a port named "Standalone") and connects. */
    fun autoConnect() {
        @Suppress("DEPRECATION")
        val move = manager.devices.firstOrNull { isMove(it) && inputPorts(it).isNotEmpty() }
        if (move == null) {
            if (port == null) status(false, "DISCONNECTED")
            return
        }
        val ports = inputPorts(move)
        val chosen = ports.firstOrNull { (it.name ?: "").lowercase().contains("standalone") } ?: ports.first()
        connect(move, chosen.portNumber)
    }

    /** All openable output targets (device + port) for the manual selector. */
    fun listTargets(): List<Pair<String, () -> Unit>> {
        val out = ArrayList<Pair<String, () -> Unit>>()
        @Suppress("DEPRECATION")
        for (info in manager.devices) {
            for (p in inputPorts(info)) {
                val label = deviceName(info) + " / " + (p.name?.takeIf { it.isNotEmpty() } ?: "port ${p.portNumber}")
                out.add(label to { connect(info, p.portNumber) })
            }
        }
        return out
    }

    private fun connect(info: MidiDeviceInfo, portNumber: Int) {
        closePort(null)
        val name = deviceName(info)
        manager.openDevice(info, { dev ->
            if (dev == null) {
                status(false, "DISCONNECTED (open failed)")
            } else {
                val p = dev.openInputPort(portNumber)
                if (p == null) {
                    try { dev.close() } catch (_: IOException) {}
                    status(false, "DISCONNECTED (port busy)")
                } else {
                    synchronized(lock) { device = dev; port = p }
                    currentId = info.id
                    status(true, "CONNECTED: $name")
                }
            }
        }, main)
    }

    private fun closePort(statusText: String?) {
        synchronized(lock) {
            try { port?.close() } catch (_: IOException) {}
            try { device?.close() } catch (_: IOException) {}
            port = null
            device = null
        }
        currentId = -1
        if (statusText != null) status(false, statusText)
    }

    private fun status(c: Boolean, t: String) = main.post { onStatus(c, t) }

    // ---------------------------------------------------------------- sending

    fun sendRaw(data: ByteArray) {
        synchronized(lock) {
            try { port?.send(data, 0, data.size) } catch (_: IOException) {}
        }
    }

    private fun sendBytes(vararg b: Int) = sendRaw(ByteArray(b.size) { b[it].toByte() })

    private inline fun eachChannel(f: (Int) -> Unit) {
        val c = channel
        if (c < 0) for (i in 0..15) f(i) else f(c)
    }

    fun noteOn(note: Int, vel: Int) = eachChannel { sendBytes(0x90 or it, note, vel.coerceIn(1, 127)) }
    fun noteOff(note: Int) = eachChannel { sendBytes(0x80 or it, note, 0) }
    fun polyAftertouch(note: Int, value: Int) = eachChannel { sendBytes(0xA0 or it, note, value.coerceIn(0, 127)) }

    /** value 0..16383, centre 8192. */
    fun pitchBend(value: Int) {
        val v = value.coerceIn(0, 16383)
        eachChannel { sendBytes(0xE0 or it, v and 0x7F, (v shr 7) and 0x7F) }
    }

    // ---------------------------------------------------------------- clock / transport

    /** Sends Start (0xFA) then 24 PPQN clock (0xF8) from a dedicated high-priority thread. */
    fun startClock() {
        if (clockRunning) return
        clockRunning = true
        sendBytes(0xFA)
        clockThread = Thread {
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            var next = System.nanoTime()
            while (clockRunning) {
                sendBytes(0xF8)
                next += (60_000_000_000.0 / (bpm * 24.0)).toLong()
                var rem = next - System.nanoTime()
                if (rem < -50_000_000L) { next = System.nanoTime(); continue } // fell behind: resync
                while (clockRunning && rem > 0) {
                    if (rem > 2_000_000L) LockSupport.parkNanos(rem - 1_500_000L) // coarse sleep
                    rem = next - System.nanoTime()                                  // fine spin
                }
            }
        }.also { it.name = "midi-clock"; it.isDaemon = true; it.start() }
    }

    fun stopClock() {
        if (!clockRunning) return
        clockRunning = false
        try { clockThread?.join(100) } catch (_: InterruptedException) {}
        clockThread = null
        sendBytes(0xFC)
    }
}
