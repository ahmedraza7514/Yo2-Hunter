package com.yo2.autoclaim

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter

/**
 * v3.0.2: plain Android Views UI (no Compose / no AndroidX).
 * The Compose build crashed on open on the user's phone; the engine never
 * needed Compose, so the UI is now programmatic Views only.
 * onCreate is wrapped in try/catch: any crash shows its stack trace on
 * screen (and writes crash.txt) so it can be diagnosed from a screenshot.
 */
class MainActivity : Activity() {

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var prefs: AppPreferences

    private var statusView: TextView? = null
    private var startStopButton: Button? = null
    private var statsView: TextView? = null
    private var logsView: TextView? = null
    private var permView: TextView? = null
    private var settingsBox: LinearLayout? = null

    private val refreshRunnable = object : Runnable {
        override fun run() {
            try { refresh() } catch (e: Throwable) { /* UI refresh is best-effort */ }
            handler.postDelayed(this, 500)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            prefs = AppPreferences(this)
            setContentView(buildUi())
            showPreviousCrashIfAny()
        } catch (t: Throwable) {
            showCrash(t)
        }
    }

    override fun onResume() {
        super.onResume()
        handler.removeCallbacks(refreshRunnable)
        handler.post(refreshRunnable)
    }

    override fun onPause() {
        handler.removeCallbacks(refreshRunnable)
        super.onPause()
    }

    // ---------- crash safety ----------
    private fun showCrash(t: Throwable) {
        val sw = StringWriter()
        t.printStackTrace(PrintWriter(sw))
        val text = "Yo2 Hunter crash ho gaya. Ye screenshot Muse ko bhej dein:\n\n$sw"
        try { File(filesDir, "crash.txt").writeText(text) } catch (e: Throwable) { }
        try {
            val tv = TextView(this)
            tv.text = text
            tv.setTextColor(Color.RED)
            tv.textSize = 12f
            tv.setPadding(dp(16), dp(16), dp(16), dp(16))
            tv.setTextIsSelectable(true)
            val scroll = ScrollView(this)
            scroll.addView(tv)
            setContentView(scroll)
        } catch (e: Throwable) { }
    }

    private fun showPreviousCrashIfAny() {
        try {
            val f = File(filesDir, "crash.txt")
            if (f.exists()) {
                val old = f.readText()
                f.delete()
                logsView?.text = "Pichla crash:\n$old"
            }
        } catch (e: Throwable) { }
    }

    // ---------- UI ----------
    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun text(s: String, size: Float, color: Int, bold: Boolean = false): TextView {
        val tv = TextView(this)
        tv.text = s
        tv.textSize = size
        tv.setTextColor(color)
        if (bold) tv.typeface = Typeface.DEFAULT_BOLD
        return tv
    }

    private fun card(): LinearLayout {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        val bg = GradientDrawable()
        bg.setColor(Color.parseColor("#121A2E"))
        bg.cornerRadius = dp(12).toFloat()
        box.background = bg
        box.setPadding(dp(14), dp(12), dp(14), dp(12))
        val lp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        lp.topMargin = dp(10)
        box.layoutParams = lp
        return box
    }

    private fun button(label: String, bgColor: String, onClick: () -> Unit): Button {
        val b = Button(this)
        b.text = label
        b.setTextColor(Color.WHITE)
        b.isAllCaps = false
        val bg = GradientDrawable()
        bg.setColor(Color.parseColor(bgColor))
        bg.cornerRadius = dp(10).toFloat()
        b.background = bg
        val lp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        lp.topMargin = dp(8)
        b.layoutParams = lp
        b.setOnClickListener { try { onClick() } catch (t: Throwable) { showCrash(t) } }
        return b
    }

    private fun buildUi(): View {
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Color.parseColor("#0B0F19"))
        root.setPadding(dp(16), dp(16), dp(16), dp(24))

        root.addView(text("Yo2 Hunter v3.0.2", 22f, Color.WHITE, true))
        root.addView(text("Priority: Open > 599999 > 99999 > 39999 > 9999", 13f, Color.parseColor("#94A3B8")))

        statusView = text("SERVICE IDLE", 14f, Color.parseColor("#94A3B8"), true)
        statusView!!.setPadding(0, dp(12), 0, 0)
        root.addView(statusView)

        startStopButton = button("Start Automation", "#16A34A") {
            if (AutomationStateMachine.isRunning()) {
                ForegroundAutomationService.stop(this)
                AutomationStateMachine.stop("main screen stop")
            } else {
                ForegroundAutomationService.start(this)
            }
            refresh()
        }
        root.addView(startStopButton)

        // Stats
        val statsCard = card()
        statsView = text("", 15f, Color.WHITE)
        statsCard.addView(statsView)
        statsCard.addView(button("Reset Counters", "#334155") {
            AutomationStateMachine.resetStats(); refresh()
        })
        root.addView(statsCard)

        // Setup checklist (Roman Urdu)
        val setupCard = card()
        setupCard.addView(text("Pehli Dafa Setup", 16f, Color.WHITE, true))
        setupCard.addView(text(
            "1) Neeche Accessibility Service ON karein (Yo2 Hunter select karke Allow).\n" +
            "2) Overlay / doosri apps ke upar dikhai dene ki permission ON karein.\n" +
            "3) Battery optimization OFF karein (app ko Unrestricted / No restrictions par rakhein), warna mobile app ko band kar dega.\n" +
            "4) Phir Start Automation dabayein aur Yo2 app khol kar home/profile screen par intezar karein.\n" +
            "Note: Android 11 ya us se naya mobile behtar hai; purane mobile par banner detection kamzor ho sakti hai. Xiaomi/Oppo/Vivo par Autostart bhi ON karein.",
            13f, Color.parseColor("#CBD5E1")
        ))
        root.addView(setupCard)

        // Permissions
        val permCard = card()
        permCard.addView(text("Permissions", 16f, Color.WHITE, true))
        permView = text("", 14f, Color.WHITE)
        permCard.addView(permView)
        permCard.addView(button("Accessibility Settings Kholein", "#E11D48") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        })
        permCard.addView(button("Overlay Permission Kholein", "#E11D48") {
            startActivity(Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            ))
        })
        permCard.addView(button("Battery Optimization Kholein", "#E11D48") {
            startActivity(Intent(
                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                Uri.parse("package:$packageName")
            ))
        })
        root.addView(permCard)

        // Settings (collapsed)
        settingsBox = buildSettings()
        settingsBox!!.visibility = View.GONE
        root.addView(button("Settings (Detection & Timing)", "#334155") {
            settingsBox!!.visibility =
                if (settingsBox!!.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        })
        root.addView(settingsBox)

        // Logs
        val logsCard = card()
        logsCard.addView(text("Live Activity Logs", 16f, Color.WHITE, true))
        logsView = text("No activity yet.", 12f, Color.parseColor("#CBD5E1"))
        logsView!!.typeface = Typeface.MONOSPACE
        logsView!!.setTextIsSelectable(true)
        logsCard.addView(logsView)
        logsCard.addView(button("Clear Logs", "#334155") {
            AutomationStateMachine.clearLogs(); refresh()
        })
        root.addView(logsCard)

        val scroll = ScrollView(this)
        scroll.setBackgroundColor(Color.parseColor("#0B0F19"))
        scroll.addView(root)
        return scroll
    }

    private fun buildSettings(): LinearLayout {
        val box = card()
        box.addView(text("Detection & Timing Configuration", 16f, Color.WHITE, true))

        fun field(label: String, value: String): EditText {
            val tv = text(label, 12f, Color.parseColor("#94A3B8"))
            tv.setPadding(0, dp(10), 0, 0)
            box.addView(tv)
            val et = EditText(this)
            et.setText(value)
            et.setTextColor(Color.WHITE)
            et.setHintTextColor(Color.parseColor("#64748B"))
            et.textSize = 13f
            et.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            box.addView(et)
            return et
        }

        val fPackages = field("Target Packages (comma separated)", prefs.targetPackages)
        val fEnvelope = field("Envelope Match Keywords", prefs.envelopeKeywords)
        val fOpen = field("Open Button Keywords", prefs.openKeywords)
        val fSuccess = field("Success Keywords", prefs.successKeywords)

        val scanLabel = text("Scan Loop Interval: ${prefs.scanIntervalMs} ms", 13f, Color.WHITE)
        scanLabel.setPadding(0, dp(10), 0, 0)
        box.addView(scanLabel)
        val seek = SeekBar(this)
        seek.max = 850 // 150..1000 ms
        seek.progress = (prefs.scanIntervalMs - 150).toInt().coerceIn(0, 850)
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                scanLabel.text = "Scan Loop Interval: ${p + 150} ms"
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })
        box.addView(seek)

        fun toggle(label: String, checked: Boolean): Switch {
            val row = LinearLayout(this)
            row.orientation = LinearLayout.HORIZONTAL
            row.gravity = Gravity.CENTER_VERTICAL
            val tv = text(label, 13f, Color.WHITE)
            tv.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            row.addView(tv)
            val sw = Switch(this)
            sw.isChecked = checked
            row.addView(sw)
            box.addView(row)
            return sw
        }

        val tSound = toggle("Claim Success Sound", prefs.enableSound)
        val tVibration = toggle("Claim Success Vibration", prefs.enableVibration)
        val tOverlay = toggle("Show Floating Overlay", prefs.showFloatingOverlay)

        val savedMsg = text("", 12f, Color.parseColor("#4ADE80"))
        box.addView(button("Save Settings", "#E11D48") {
            prefs.targetPackages = fPackages.text.toString()
            prefs.envelopeKeywords = fEnvelope.text.toString()
            prefs.openKeywords = fOpen.text.toString()
            prefs.successKeywords = fSuccess.text.toString()
            prefs.scanIntervalMs = (seek.progress + 150).toLong()
            prefs.enableSound = tSound.isChecked
            prefs.enableVibration = tVibration.isChecked
            prefs.showFloatingOverlay = tOverlay.isChecked
            savedMsg.text = "Settings saved"
            AutomationStateMachine.addLog("Settings updated", "INFO")
        })
        box.addView(savedMsg)
        return box
    }

    private fun refresh() {
        val running = AutomationStateMachine.isRunning()
        val state = AutomationStateMachine.currentState
        val stats = AutomationStateMachine.getStats()
        val logs = AutomationStateMachine.getLogs()

        statusView?.text = when {
            !running -> "SERVICE IDLE"
            state == AutomationState.PAUSED -> "PAUSED"
            else -> "SERVICE RUNNING"
        }
        statusView?.setTextColor(when {
            !running -> Color.parseColor("#94A3B8")
            state == AutomationState.PAUSED -> Color.parseColor("#FBBF24")
            else -> Color.parseColor("#4ADE80")
        })

        startStopButton?.text = if (running) "Stop Automation" else "Start Automation"
        val bg = GradientDrawable()
        bg.setColor(Color.parseColor(if (running) "#E11D48" else "#16A34A"))
        bg.cornerRadius = dp(10).toFloat()
        startStopButton?.background = bg

        statsView?.text =
            "Claimed: ${stats.claimed}    Failed/Missed: ${stats.failed}\n" +
            "Detected: ${stats.detected}    Session: ${formatDuration(AutomationStateMachine.sessionElapsedMs())}\n" +
            "Accessibility: ${if (AutomationAccessibilityService.isServiceConnected) "Connected" else "Off"}"

        permView?.text =
            "${mark(isAccessibilityEnabled(this))} Accessibility Service\n" +
            "${mark(Settings.canDrawOverlays(this))} Display Over Other Apps\n" +
            "${mark(isBatteryIgnored(this))} Ignore Battery Optimization"

        logsView?.text = if (logs.isEmpty()) "No activity yet."
            else logs.take(40).joinToString("\n") { "${it.time}  ${it.message}" }
    }

    private fun mark(ok: Boolean): String = if (ok) "[ON] " else "[OFF]"

    private fun formatDuration(ms: Long): String {
        if (ms <= 0) return "00:00"
        val totalSec = ms / 1000
        return "%02d:%02d".format(totalSec / 60, totalSec % 60)
    }

    private fun isAccessibilityEnabled(context: Context): Boolean {
        return try {
            val enabled = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false
            enabled.contains(context.packageName, ignoreCase = true)
        } catch (e: Exception) {
            false
        }
    }

    private fun isBatteryIgnored(context: Context): Boolean {
        return try {
            val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
            pm.isIgnoringBatteryOptimizations(context.packageName)
        } catch (e: Exception) {
            false
        }
    }
}
