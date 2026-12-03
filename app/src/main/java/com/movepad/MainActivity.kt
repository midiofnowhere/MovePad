package com.movepad

import android.app.Activity
import android.app.AlertDialog
import android.content.SharedPreferences
import android.graphics.Color
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Toast

/**
 * MPC-2000XL-flavoured UI: LCD + raised plastic keys on the left, rubber pads on the right.
 * Move Stock sends Note On/Off, Poly Aftertouch and Clock/Transport. Schwung mode swaps the LCD
 * for an XY plot (note + poly AT + pitch bend) and adds four raw-hex macro keys.
 */
class MainActivity : Activity() {

    companion object {
        val BODY = Color.parseColor("#3B3B3D")
        val NOTE_NAMES = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")
        val SCALE_NAMES = arrayOf("Chromatic", "Minor", "Dorian", "Phrygian", "Pentatonic")
        val SCALES = arrayOf(
            intArrayOf(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11),
            intArrayOf(0, 2, 3, 5, 7, 8, 10),
            intArrayOf(0, 2, 3, 5, 7, 9, 10),
            intArrayOf(0, 1, 3, 5, 7, 8, 10),
            intArrayOf(0, 3, 5, 7, 10)
        )
        val DEFAULT_MACROS = arrayOf("F0 7D 01 F7", "F0 7D 02 F7", "90 3C 7F", "80 3C 00")
        fun noteName(n: Int) = NOTE_NAMES[n % 12] + (n / 12 - 1)
    }

    private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT

    private lateinit var engine: MidiEngine
    private lateinit var prefs: SharedPreferences

    private lateinit var lcd: LcdView
    private lateinit var xy: XYPadView
    private lateinit var gridA: PadGridView
    private lateinit var gridB: PadGridView
    private lateinit var keysA: LinearLayout
    private lateinit var keysB: LinearLayout
    private lateinit var lcdLp: LinearLayout.LayoutParams
    private lateinit var keysLp: LinearLayout.LayoutParams
    private lateinit var left: LinearLayout

    private val playKeys = ArrayList<KeyView>()
    private val allKeys = ArrayList<KeyView>()
    private val chKeys = ArrayList<KeyView>()
    private val modeKeys = ArrayList<KeyView>()
    private val trkKeys = ArrayList<KeyView>()

    // state
    private var connected = false
    private var statusText = "NO DEVICE"
    private var devName = ""
    private var schwung = false
    private var drumLayout = true
    private var rootPc = 0
    private var scaleIdx = 1
    private var octave = 3
    private var stripBase = 36
    private var xyNote = 48
    private val heldA = IntArray(16) { -1 }
    private val heldB = IntArray(16) { -1 }
    private var xyHeld = -1
    private var lastBend = -1
    private var lastAt = -1
    private var dispNote = -1
    private var dispVel = 0
    private var dispAft = 0

    // ---------------------------------------------------------------- lifecycle

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        hideSystemBars()
        prefs = getSharedPreferences("movepad", MODE_PRIVATE)
        engine = MidiEngine(this) { c, text ->
            connected = c
            statusText = text.uppercase()
            devName = text.removePrefix("CONNECTED: ").uppercase().take(16)
            refreshLcd()
        }
        buildUi()
        engine.start()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    override fun onPause() {
        releaseAllHeld()
        super.onPause()
    }

    override fun onDestroy() {
        releaseAllHeld()
        engine.shutdown()
        super.onDestroy()
    }

    @Suppress("DEPRECATION")
    private fun hideSystemBars() {
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
            View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
    }

    // ---------------------------------------------------------------- UI building

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun key(label: String, onClick: () -> Unit): KeyView {
        val k = KeyView(this, label)
        k.setOnClickListener { onClick() }
        return k
    }

    private fun keyRow(vararg keys: KeyView): LinearLayout {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        for (k in keys) {
            val lp = LinearLayout.LayoutParams(0, MATCH, 1f)
            lp.setMargins(dp(3), dp(3), dp(3), dp(3))
            row.addView(k, lp)
        }
        return row
    }

    private fun keyBlock(vararg rows: LinearLayout): LinearLayout {
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        for (r in rows) col.addView(r, LinearLayout.LayoutParams(MATCH, 0, 1f))
        return col
    }

    private fun modeKey(): KeyView { val k = key("MODE") { setMode(!schwung) }; modeKeys.add(k); return k }
    private fun playKey(): KeyView { val k = key("PLAY") { engine.startClock(); refreshLeds() }; playKeys.add(k); return k }
    private fun stopKey() = key("STOP") { engine.stopClock(); refreshLeds() }
    private fun allKey(): KeyView { val k = key("ALL") { setChannel(-1) }; allKeys.add(k); return k }
    private fun chKey(): KeyView {
        val k = key("CH") {
            pickFrom("MIDI channel", Array(16) { "Channel ${it + 1}" }) { setChannel(it) }
        }
        chKeys.add(k)
        return k
    }

    private fun buildUi() {
        val root = LinearLayout(this)
        root.orientation = LinearLayout.HORIZONTAL
        root.setBackgroundColor(BODY)
        root.setPadding(dp(8), dp(6), dp(8), dp(6))

        // ---- left column: LCD / XY plot, then keys
        left = LinearLayout(this)
        left.orientation = LinearLayout.VERTICAL

        val lcdFrame = FrameLayout(this)
        lcd = LcdView(this)
        xy = XYPadView(this)
        xy.visibility = View.GONE
        lcdFrame.addView(lcd, FrameLayout.LayoutParams(MATCH, MATCH))
        lcdFrame.addView(xy, FrameLayout.LayoutParams(MATCH, MATCH))
        lcdLp = LinearLayout.LayoutParams(MATCH, 0, 3f)
        lcdLp.bottomMargin = dp(4)
        left.addView(lcdFrame, lcdLp)

        buildKeysA()
        buildKeysB()
        val keysFrame = FrameLayout(this)
        keysFrame.addView(keysA, FrameLayout.LayoutParams(MATCH, MATCH))
        keysFrame.addView(keysB, FrameLayout.LayoutParams(MATCH, MATCH))
        keysLp = LinearLayout.LayoutParams(MATCH, 0, 5f)
        left.addView(keysFrame, keysLp)

        root.addView(left, LinearLayout.LayoutParams(0, MATCH, 1.5f))

        // ---- right column: pads
        buildGrids()
        val pads = FrameLayout(this)
        pads.addView(gridA, FrameLayout.LayoutParams(MATCH, MATCH))
        pads.addView(gridB, FrameLayout.LayoutParams(MATCH, MATCH))
        val padLp = LinearLayout.LayoutParams(0, MATCH, 1f)
        padLp.leftMargin = dp(8)
        root.addView(pads, padLp)

        val frame = FrameLayout(this)
        frame.addView(root, FrameLayout.LayoutParams(MATCH, MATCH))
        val rain = MatrixRainView(this)
        rain.onFinished = { frame.removeView(rain) }
        frame.addView(rain, FrameLayout.LayoutParams(MATCH, MATCH))
        setContentView(frame)
        rain.start()
        applyMode()
        refreshLcd()
        refreshLeds()
    }

    private fun buildKeysA() {
        val trk = (0..3).map { i -> key("TRK${i + 1}") { setChannel(i) } }
        trkKeys.addAll(trk)
        val layoutKey = key("LAYOUT") {
            drumLayout = !drumLayout; releaseAllHeld(); refreshLcd()
        }
        layoutKey.setOnLongClickListener { pickScaleAndRoot(); true }
        val bpmMinus = key("BPM-") { setBpm(engine.bpm - 1) }
        bpmMinus.setOnLongClickListener { setBpm(engine.bpm - 10); true }
        val bpmPlus = key("BPM+") { setBpm(engine.bpm + 1) }
        bpmPlus.setOnLongClickListener { setBpm(engine.bpm + 10); true }

        keysA = keyBlock(
            keyRow(playKey(), stopKey(), bpmMinus, bpmPlus),
            keyRow(trk[0], trk[1], trk[2], trk[3]),
            keyRow(allKey(), chKey(), key("RESCAN") { engine.autoConnect() }, key("PORT") { choosePort() }),
            keyRow(
                key("OCT-") { octave = (octave - 1).coerceAtLeast(-1); releaseAllHeld(); refreshLcd() },
                key("OCT+") { octave = (octave + 1).coerceAtMost(8); releaseAllHeld(); refreshLcd() },
                layoutKey,
                modeKey()
            )
        )
    }

    private fun buildKeysB() {
        val m = (0..3).map { i ->
            val k = key("M${i + 1}") { sendMacro(i) }
            k.setOnLongClickListener { editMacro(i); true }
            k
        }
        val xyMinus = key("XY-") { xyNote = (xyNote - 1).coerceAtLeast(0); refreshLcd() }
        xyMinus.setOnLongClickListener { xyNote = (xyNote - 12).coerceAtLeast(0); refreshLcd(); true }
        val xyPlus = key("XY+") { xyNote = (xyNote + 1).coerceAtMost(127); refreshLcd() }
        xyPlus.setOnLongClickListener { xyNote = (xyNote + 12).coerceAtMost(127); refreshLcd(); true }
        val strip = key("STRIP") {
            stripBase = if (stripBase == 36) 0 else 36
            releaseAllHeld(); refreshLcd()
        }

        keysB = keyBlock(
            keyRow(m[0], m[1], m[2], m[3]),
            keyRow(xyMinus, xyPlus, strip, modeKey()),
            keyRow(playKey(), stopKey(), allKey(), chKey())
        )
    }

    private fun buildGrids() {
        gridA = PadGridView(this, 4, 4)
        gridA.labelFor = { idx ->
            val n = padNoteA(idx)
            if (n in 0..127) noteName(n) else ""
        }
        gridA.onDown = { pad, vel ->
            val n = padNoteA(pad)
            if (n in 0..127) {
                heldA[pad] = n
                engine.noteOn(n, vel)
                dispNote = n; dispVel = vel; dispAft = 0
                refreshLcd()
            }
        }
        gridA.onPressure = { pad, v ->
            if (heldA[pad] >= 0) { engine.polyAftertouch(heldA[pad], v); dispAft = v; refreshLcd() }
        }
        gridA.onUp = { pad -> if (heldA[pad] >= 0) { engine.noteOff(heldA[pad]); heldA[pad] = -1 } }

        gridB = PadGridView(this, 4, 4)
        gridB.labelFor = { idx -> (stripBase + idx).toString() }
        gridB.onDown = { pad, vel ->
            heldB[pad] = stripBase + pad
            engine.noteOn(stripBase + pad, vel)
        }
        gridB.onPressure = { pad, v -> if (heldB[pad] >= 0) engine.polyAftertouch(heldB[pad], v) }
        gridB.onUp = { pad -> if (heldB[pad] >= 0) { engine.noteOff(heldB[pad]); heldB[pad] = -1 } }

        xy.onStart = {
            xyHeld = xyNote
            lastBend = -1; lastAt = -1
            engine.noteOn(xyHeld, 100)
        }
        xy.onMove = { x, y ->
            if (xyHeld >= 0) {
                val bend = (x * 16383f).toInt()
                if (bend != lastBend) { lastBend = bend; engine.pitchBend(bend) }
                val at = ((1f - y) * 127f).toInt().coerceIn(0, 127)
                if (at != lastAt) { lastAt = at; engine.polyAftertouch(xyHeld, at) }
            }
        }
        xy.onEnd = {
            if (xyHeld >= 0) {
                engine.pitchBend(8192)
                engine.noteOff(xyHeld)
                xyHeld = -1
            }
        }
    }

    // ---------------------------------------------------------------- state -> UI

    private fun padNoteA(idx: Int): Int {
        if (drumLayout) return 36 + idx
        val iv = SCALES[scaleIdx]
        return 12 * (octave + 1) + rootPc + (idx / iv.size) * 12 + iv[idx % iv.size]
    }

    private fun trkText() = if (engine.channel < 0) "ALL" else "${engine.channel + 1}"

    private fun refreshLcd() {
        if (!::lcd.isInitialized) return
        val bpm = String.format("%.1f", engine.bpm)
        lcd.header = "MOVEPAD  TRK:${trkText()}  $bpm"
        val usb = if (connected) "USB:$devName OK" else "USB:" + statusText.take(20)
        val mode = if (drumLayout) "LAYOUT:DRUM 36-51"
        else "KEY:${NOTE_NAMES[rootPc]} ${SCALE_NAMES[scaleIdx].uppercase()} OCT $octave"
        val note = if (dispNote < 0) "---" else noteName(dispNote)
        val last = String.format("NOTE:%s VEL:%03d AFT:%03d", note, dispVel, dispAft)
        lcd.lines = listOf(usb, mode, last)
        xy.header = "SCHWUNG  STRIP:$stripBase  XY:$xyNote ${noteName(xyNote)}  TRK:${trkText()}"
        gridA.invalidate()
        gridB.invalidate()
    }

    private fun refreshLeds() {
        val c = engine.channel
        for (k in playKeys) k.lit = engine.isPlaying
        for (k in allKeys) k.lit = c == -1
        for (k in chKeys) k.lit = c >= 4
        for (k in modeKeys) k.lit = schwung
        for (i in trkKeys.indices) trkKeys[i].lit = c == i
    }

    private fun applyMode() {
        lcd.visibility = if (schwung) View.GONE else View.VISIBLE
        xy.visibility = if (schwung) View.VISIBLE else View.GONE
        keysA.visibility = if (schwung) View.GONE else View.VISIBLE
        keysB.visibility = if (schwung) View.VISIBLE else View.GONE
        gridA.visibility = if (schwung) View.GONE else View.VISIBLE
        gridB.visibility = if (schwung) View.VISIBLE else View.GONE
        lcdLp.weight = if (schwung) 4.2f else 3f
        keysLp.weight = if (schwung) 4f else 5f
        left.requestLayout()
    }

    // ---------------------------------------------------------------- actions

    private fun releaseAllHeld() {
        if (!::gridA.isInitialized) return
        gridA.releaseAll(); gridB.releaseAll(); xy.releaseTouch()
    }

    private fun setChannel(c: Int) {
        releaseAllHeld()
        engine.channel = c
        refreshLeds()
        refreshLcd()
    }

    private fun setMode(s: Boolean) {
        releaseAllHeld()
        schwung = s
        applyMode()
        refreshLeds()
        refreshLcd()
    }

    private fun setBpm(v: Double) {
        engine.bpm = v.coerceIn(30.0, 300.0)
        refreshLcd()
    }

    private fun pickFrom(title: String, items: Array<String>, onPick: (Int) -> Unit) {
        AlertDialog.Builder(this).setTitle(title).setItems(items) { _, w -> onPick(w) }.show()
    }

    private fun pickScaleAndRoot() {
        pickFrom("Scale", SCALE_NAMES) { s ->
            pickFrom("Root note", NOTE_NAMES) { r ->
                scaleIdx = s; rootPc = r; drumLayout = false
                releaseAllHeld(); refreshLcd()
            }
        }
    }

    private fun choosePort() {
        val targets = engine.listTargets()
        if (targets.isEmpty()) {
            Toast.makeText(this, "No USB MIDI ports found", Toast.LENGTH_SHORT).show()
            return
        }
        pickFrom("MIDI output port", Array(targets.size) { targets[it].first }) { targets[it].second() }
    }

    // ---------------------------------------------------------------- Schwung macros

    private fun macroText(i: Int) = prefs.getString("macro$i", DEFAULT_MACROS[i]) ?: DEFAULT_MACROS[i]

    /** Parses "F0 7D 01 F7" / "0x90,0x3C,0x7F" into bytes; null if invalid. */
    private fun parseHex(s: String): ByteArray? {
        val tokens = s.trim().split(Regex("[\\s,]+")).filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return null
        val out = ByteArray(tokens.size)
        for ((i, t) in tokens.withIndex()) {
            val v = t.removePrefix("0x").removePrefix("0X").toIntOrNull(16) ?: return null
            if (v !in 0..255) return null
            out[i] = v.toByte()
        }
        if ((out[0].toInt() and 0xFF) < 0x80) return null
        return out
    }

    private fun sendMacro(i: Int) {
        val data = parseHex(macroText(i))
        if (data == null) Toast.makeText(this, "Invalid hex in M${i + 1}", Toast.LENGTH_SHORT).show()
        else engine.sendRaw(data)
    }

    private fun editMacro(i: Int) {
        val et = EditText(this)
        et.setText(macroText(i))
        et.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
        AlertDialog.Builder(this)
            .setTitle("M${i + 1} raw hex (first byte must be a status byte)")
            .setView(et)
            .setPositiveButton("Save") { _, _ ->
                val t = et.text.toString()
                if (parseHex(t) == null) {
                    Toast.makeText(this, "Invalid hex, not saved", Toast.LENGTH_SHORT).show()
                } else {
                    prefs.edit().putString("macro$i", t.trim().uppercase()).apply()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }
}
