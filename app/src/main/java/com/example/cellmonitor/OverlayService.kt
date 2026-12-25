package com.example.cellmonitor

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.net.TrafficStats
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.telephony.CellInfo
import android.telephony.CellInfoLte
import android.telephony.CellInfoNr
import android.telephony.TelephonyManager
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import java.util.Locale

class OverlayService : Service() {
    private lateinit var wm: WindowManager
    private lateinit var panel: LinearLayout
    private lateinit var fields: FlowLayout
    private lateinit var status: TextView
    private lateinit var windowParams: WindowManager.LayoutParams
    private lateinit var tm: TelephonyManager
    private val handler = Handler(Looper.getMainLooper())
    private var attached = false
    private var requestInFlight = false
    private var lastDataAt = 0L
    private var lastRx = -1L
    private var lastTx = -1L
    private var lastRateAt = 0L
    private var rxRate = -1.0
    private var txRate = -1.0
    private var currentRat = "N/A"
    private var currentValues = linkedMapOf<String, String>()
    private var currentRegistered = false
    private var lastLteSinrDiagAt = 0L

    private val poll = object : Runnable {
        override fun run() {
            try {
                updateRate()
                if (Settings.Global.getInt(contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) == 1) {
                    currentRat = "N/A"; currentValues.clear()
                    currentValues["RSRP"] = "N/A"; currentValues["SINR"] = "N/A"
                    currentValues["PCI"] = "N/A"; currentValues["FREQ"] = "N/A"; currentValues["RSRQ"] = "N/A"
                    render("飞行模式")
                } else if (!hasReadPermissions()) {
                    render("缺少权限")
                } else {
                    requestCells()
                    if (lastDataAt == 0L || System.currentTimeMillis() - lastDataAt > 12000L) status.text = "等待基带数据…"
                }
            } catch (_: Exception) { status.text = "暂不可用" }
            finally { handler.postDelayed(this, 1000L) }
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        startForeground(77, buildNotification())
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        tm = getSystemService(TELEPHONY_SERVICE) as TelephonyManager
        if (Settings.canDrawOverlays(this)) createOverlay() else { stopSelf(); return }
        handler.post(poll)
    }

    private fun hasReadPermissions() =
        checkSelfPermission(Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED &&
            checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun createOverlay() {
        panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(5), dp(3), dp(5), dp(3))
            background = GradientDrawable().apply {
                setColor(Color.argb(prefs().getInt("bg_alpha", 0), 20, 27, 36))
                cornerRadius = dp(5).toFloat()
            }
        }
        fields = FlowLayout(this)
        status = TextView(this).apply {
            text = "初始化"; textSize = 9f; setTextColor(Color.LTGRAY)
            setPadding(0, dp(1), 0, 0)
        }
        panel.addView(fields, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        panel.addView(status, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val screenWidth = resources.displayMetrics.widthPixels
        val maxWindowWidth = minOf(dp(prefs().getInt("max_width", 340).coerceIn(120, 1000)),
            (screenWidth - dp(20)).coerceAtLeast(dp(110)))
        windowParams = WindowManager.LayoutParams(
            maxWindowWidth, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.END; x = dp(10); y = dp(110) }
        fields.maxWidthPx = (maxWindowWidth - dp(10)).coerceAtLeast(dp(100))
        panel.setOnTouchListener(DragTouchListener(windowParams))
        try { wm.addView(panel, windowParams); attached = true } catch (_: Exception) { stopSelf() }
    }

    private fun requestCells() {
        if (requestInFlight) return
        if (Build.VERSION.SDK_INT >= 29) {
            requestInFlight = true
            try {
                tm.requestCellInfoUpdate(mainExecutor, object : TelephonyManager.CellInfoCallback() {
                    override fun onCellInfo(info: MutableList<CellInfo>) {
                        requestInFlight = false
                        consumeCells(info)
                    }
                    override fun onError(errorCode: Int, detail: Throwable?) {
                        requestInFlight = false
                        if (lastDataAt == 0L) render("基带暂不可读")
                    }
                })
            } catch (_: Exception) { requestInFlight = false; render("读取失败") }
        } else {
            try { consumeCells(tm.allCellInfo ?: emptyList()) } catch (_: Exception) { render("暂不可用") }
        }
    }

    private fun consumeCells(cells: List<CellInfo>) {
        try {
            val serving = cells.firstOrNull { it.isRegistered } ?: cells.firstOrNull()
            if (serving == null) { currentRat = "N/A"; currentValues.clear(); render("无服务 / 无小区"); return }
            currentRegistered = serving.isRegistered
            when (serving) {
                is CellInfoLte -> {
                    val id = serving.cellIdentity; val sig = serving.cellSignalStrength
                    currentRat = "LTE"
                    currentValues = linkedMapOf(
                        "RSRP" to rsrp(sig.rsrp), "SINR" to lteSinr(sig.rssnr, cells),
                        "PCI" to valid(id.pci), "FREQ" to valid(id.earfcn),
                        "RSRQ" to valid(sig.rsrq)
                    )
                }
                is CellInfoNr -> {
                    val id = serving.cellIdentity as? android.telephony.CellIdentityNr
                    val sig = serving.cellSignalStrength as? android.telephony.CellSignalStrengthNr
                    if (id == null || sig == null) { render("NR 数据不完整"); return }
                    currentRat = "NR"
                    currentValues = linkedMapOf(
                        "RSRP" to rsrp(sig.ssRsrp), "SINR" to valid(sig.ssSinr),
                        "PCI" to valid(id.pci), "FREQ" to valid(id.nrarfcn),
                        "RSRQ" to valid(sig.ssRsrq)
                    )
                }
                else -> { currentRat = "N/A"; currentValues.clear(); render("非 LTE / NR 小区"); return }
            }
            lastDataAt = System.currentTimeMillis()
            render(if (currentRegistered) "已注册小区" else "邻区 / 未注册")
        } catch (_: SecurityException) { render("权限不足") }
        catch (_: Exception) { render("读取异常") }
    }

    private fun valid(v: Int) = if (v == CellInfo.UNAVAILABLE || v == Int.MAX_VALUE) "N/A" else v.toString()
    // Some vendor telephony stacks report RSRP as a positive magnitude; normalize it to dBm.
    private fun rsrp(v: Int): String = if (v == CellInfo.UNAVAILABLE || v == Int.MAX_VALUE) "N/A" else (-kotlin.math.abs(v)).toString()

    /**
     * Android's public LTE RSSNR API is expressed in dB. Some vendor RIL paths still
     * expose the legacy 0.1 dB representation, so accept either scale without
     * accidentally turning a normal value such as 15 dB into 1.5 dB.
     */
    private fun normalizeSinr(value: Int, minDb: Int, maxDb: Int): Double? {
        if (value == CellInfo.UNAVAILABLE || value == Int.MAX_VALUE || value == Int.MIN_VALUE) return null
        return when {
            value in minDb..maxDb -> value.toDouble()
            value in (minDb * 10)..(maxDb * 10) -> value / 10.0
            else -> null
        }
    }

    private fun lteSinr(raw: Int, cells: List<CellInfo>): String {
        normalizeSinr(raw, -20, 30)?.let {
            return String.format(Locale.US, "%.1f", it)
        }

        // On some 5G NSA Huawei builds the LTE anchor reports no RSSNR while the
        // registered NR leg has a valid SS-SINR. Use it only when the NR cell is
        // actually registered, never from an arbitrary neighbour cell.
        val registeredNrSinr = cells.asSequence()
            .filterIsInstance<CellInfoNr>()
            .filter { it.isRegistered }
            .mapNotNull { cell ->
                // Keep this reflective: some compile SDK stubs omit getSsSinr even
                // though the runtime framework on Android 10+ exposes it.
                val value = try {
                    cell.cellSignalStrength.javaClass.methods.firstOrNull {
                        it.name == "getSsSinr" && it.parameterCount == 0
                    }?.invoke(cell.cellSignalStrength) as? Int
                } catch (_: Exception) { null }
                value?.let { normalizeSinr(it, -23, 40) }
            }
            .firstOrNull()
        if (registeredNrSinr != null) {
            return String.format(Locale.US, "%.1f", registeredNrSinr)
        }

        // Compatibility fallback for vendor frameworks that populate the legacy
        // SignalStrength object but leave CellInfoLte RSSNR unavailable.
        val legacy = try {
            if (Build.VERSION.SDK_INT >= 28) {
                val strength = tm.signalStrength
                val getter = strength?.javaClass?.methods?.firstOrNull {
                    it.name == "getLteRssnr" && it.parameterCount == 0
                }
                getter?.invoke(strength) as? Int
            } else null
        } catch (_: Exception) { null }
        val legacyValue = legacy?.let { normalizeSinr(it, -20, 30) }
        if (legacyValue != null) return String.format(Locale.US, "%.1f", legacyValue)

        // Android 10+ exposes typed per-RAT strengths through SignalStrength.
        // Some vendor builds leave CellInfoLte RSSNR unavailable but populate
        // the LTE CellSignalStrength inside this aggregate object.
        val aggregateLteRssnr = try {
            val strength = tm.signalStrength
            val getter = strength?.javaClass?.methods?.firstOrNull {
                it.name == "getCellSignalStrengths" && it.parameterCount == 0
            }
            val list = getter?.invoke(strength) as? Iterable<*>
            list?.asSequence()
                ?.filterNotNull()
                ?.filter { it.javaClass.simpleName.contains("CellSignalStrengthLte") }
                ?.mapNotNull { lte ->
                    try {
                        lte.javaClass.methods.firstOrNull {
                            it.name == "getRssnr" && it.parameterCount == 0
                        }?.invoke(lte) as? Int
                    } catch (_: Exception) { null }
                }?.firstOrNull()
        } catch (_: Exception) { null }
        val aggregateValue = aggregateLteRssnr?.let { normalizeSinr(it, -20, 30) }
        if (aggregateValue != null) return String.format(Locale.US, "%.1f", aggregateValue)

        // Diagnostics only: preserve the existing LTE/NR selection and scaling.
        // Throttle logs so a device with unavailable LTE RSSNR does not flood logcat.
        val now = System.currentTimeMillis()
        if (now - lastLteSinrDiagAt >= 15000L) {
            lastLteSinrDiagAt = now
            val nrRaw = cells.asSequence().filterIsInstance<CellInfoNr>()
                .filter { it.isRegistered }
                .mapNotNull { cell ->
                    try {
                        cell.cellSignalStrength.javaClass.methods.firstOrNull {
                            it.name == "getSsSinr" && it.parameterCount == 0
                        }?.invoke(cell.cellSignalStrength) as? Int
                    } catch (_: Exception) { null }
                }.firstOrNull()
            val signal = try { tm.signalStrength } catch (_: Exception) { null }
            val aggregateMethods = signal?.javaClass?.methods?.filter { it.name.contains("CellSignalStrength", true) || it.name.contains("LteRssnr", true) }?.joinToString { it.name + "/" + it.parameterCount }.orEmpty()
            Log.w("CellMonitor-SINR", "LTE SINR unavailable: cellRssnr=$raw, legacyLteRssnr=$legacy, aggregateLteRssnr=$aggregateLteRssnr, registeredNrSsSinr=$nrRaw, signalStrengthClass=${signal?.javaClass?.name}, aggregateMethods=$aggregateMethods, sdk=${Build.VERSION.SDK_INT}, registeredLte=${cells.filterIsInstance<CellInfoLte>().any { it.isRegistered }}")
        }
        return "N/A"
    }
    private fun prefs() = getSharedPreferences("display", android.content.Context.MODE_PRIVATE)

    private fun updateRate() {
        val now = System.currentTimeMillis()
        val rx = TrafficStats.getTotalRxBytes()
        val tx = TrafficStats.getTotalTxBytes()
        if (lastRateAt > 0 && rx >= lastRx && tx >= lastTx && rx != TrafficStats.UNSUPPORTED.toLong() && tx != TrafficStats.UNSUPPORTED.toLong()) {
            val seconds = (now - lastRateAt).coerceAtLeast(1L) / 1000.0
            rxRate = (rx - lastRx) / seconds
            txRate = (tx - lastTx) / seconds
        } else { rxRate = -1.0; txRate = -1.0 }
        lastRx = rx; lastTx = tx; lastRateAt = now
    }

    private fun render(reason: String) {
        if (!attached) return
        val p = prefs()
        val gap = p.getInt("gap", 12).coerceIn(0, 24)
        val lineGap = p.getInt("line_gap", 2).coerceIn(0, 20)
        val alpha = p.getInt("bg_alpha", 0).coerceIn(0, 255)
        (panel.background as? GradientDrawable)?.setColor(Color.argb(alpha, 20, 27, 36))
        fields.removeAllViews()
        val entries = listOf(
            "RAT" to currentRat,
            "RSRP" to currentValues["RSRP"].orEmpty(),
            "SINR" to currentValues["SINR"].orEmpty(),
            "FREQ" to currentValues["FREQ"].orEmpty(),
            "PCI" to currentValues["PCI"].orEmpty(),
            "RSRQ" to currentValues["RSRQ"].orEmpty()
        )
        val rate = if (rxRate < 0 || txRate < 0) "N/A" else {
            val up = txRate > rxRate
            (if (up) "↑ " else "↓ ") + formatRate(if (up) txRate else rxRate)
        }
        val all = entries + listOf("RATE" to rate)
        val defaultOrder = all.map { it.first }
        val savedOrder = p.getString("field_order", null)?.split(",").orEmpty()
        val ordered = (savedOrder.filter { defaultOrder.contains(it) } + defaultOrder.filterNot { savedOrder.contains(it) })
            .distinct().mapNotNull { key -> all.firstOrNull { it.first == key } }
        for ((key, raw) in ordered) {
            if (!p.getBoolean("show_$key", key != "RSRQ" && key != "RATE")) continue
            val value = when (key) {
                "RAT" -> raw
                // Reserve a stable monospaced value slot: RSRP allows a sign plus 3 digits;
                // SINR reserves 2 character positions. Longer/decimal values remain untruncated.
                "RSRP" -> (if (raw.isBlank()) "N/A" else raw).padStart(4)
                "SINR" -> (if (raw.isBlank()) "N/A" else raw).padStart(2)
                "RSRQ" -> if (raw.isBlank()) "N/A" else "$raw dB"
                "RATE" -> raw
                else -> if (raw.isBlank()) "N/A" else raw
            }
            val label = when (key) { "RAT" -> ""; "FREQ" -> "FREQ"; "RATE" -> ""; else -> key }
            val text = if (label.isEmpty()) value else "$label：$value"
            val valueStart = if (label.isEmpty()) 0 else label.length + 1
            val valueColor = fieldColor(key, raw, p)
            val styled = android.text.SpannableString(text).apply {
                if (text.isNotEmpty()) setSpan(ValueColorSpan(valueColor, p.getInt("outline_color", Color.BLACK)), valueStart, text.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            val beforeGap = p.getInt("prefix_gap_$key", 0).coerceIn(0, 40)
            val defaultAfterGap = if (key == "RSRP" || key == "SINR") 15 else 0
            val afterGap = p.getInt("suffix_gap_$key", defaultAfterGap).coerceIn(0, 40)
            val tv = OutlineTextView(this).apply {
                outlineEnabled = p.getBoolean("outline_enabled", true)
                outlineWidthPx = dp(p.getInt("outline_width", 1).coerceIn(0, 6))
                outlineColor = p.getInt("outline_color", Color.BLACK)
                this.text = styled
                textSize = p.getInt("size_$key", p.getInt("font_size", 13)).coerceIn(8, 30).toFloat()
                setTextColor(Color.WHITE)
                typeface = android.graphics.Typeface.MONOSPACE
                // FlowLayout aligns the whole field; keep text and outline internally left-aligned.
                gravity = Gravity.LEFT or Gravity.CENTER_VERTICAL
                // Keep the global field gap active and add the field-specific trailing gap.
                setPadding(dp(beforeGap), 0, dp(gap + afterGap), dp(lineGap))
                setSingleLine(false)
            }
            val lp = ViewGroup.MarginLayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            if (p.getBoolean("break_$key", false)) lp.topMargin = dp(lineGap + 2)
            fields.addView(tv, lp)
        }
        // Constrain the actual overlay window, not only the inner FlowLayout.
        // The panel has 5dp padding on both sides, so reserve 10dp for it.
        val screenWidthPx = resources.displayMetrics.widthPixels
        val configuredWidthPx = dp(p.getInt("max_width", 340).coerceIn(120, 1000))
        val actualWindowWidthPx = minOf(configuredWidthPx,
            (screenWidthPx - dp(20)).coerceAtLeast(dp(110)))
        fields.maxWidthPx = (actualWindowWidthPx - dp(10)).coerceAtLeast(dp(100))
        if (windowParams.width != actualWindowWidthPx) {
            windowParams.width = actualWindowWidthPx
            if (attached) try { wm.updateViewLayout(panel, windowParams) } catch (_: Exception) {}
        }
        status.text = reason
        status.visibility = if (p.getBoolean("show_status", false)) View.VISIBLE else View.GONE
        panel.requestLayout()
    }

    private fun fieldColor(key: String, raw: String, p: android.content.SharedPreferences): Int {
        val fixed = p.getInt("color_$key", Color.WHITE)
        val defaultMode = if (key == "RSRP" || p.getBoolean("dynamic_$key", false)) "range" else "fixed"
        when (p.getString("color_mode_$key", defaultMode) ?: defaultMode) {
            "text" -> {
                val count = p.getInt("text_rule_count_$key", 0).coerceIn(0, 12)
                for (index in 0 until count) {
                    val token = p.getString("text_rule_${index}_value_$key", "").orEmpty()
                    if (token.isBlank()) continue
                    val match = p.getString("text_rule_${index}_match_$key", "contains")
                    val matched = if (match == "equals") raw.equals(token, ignoreCase = true)
                        else raw.contains(token, ignoreCase = true)
                    if (matched) return p.getInt("text_rule_${index}_color_$key", fixed)
                }
                return fixed
            }
            "range" -> {
                val number = Regex("-?\\d+(?:\\.\\d+)?").find(raw)?.value?.toDoubleOrNull()
                    ?: return Color.LTGRAY
                val defaults = when (key) {
                    "RSRP" -> listOf(-200f to -105f, -105f to -95f, -95f to -80f, -80f to 0f)
                    "SINR" -> listOf(-30f to 0f, 0f to 20f, 20f to 60f)
                    "RSRQ" -> listOf(-30f to -15f, -15f to -10f, -10f to 0f)
                    "PCI" -> listOf(0f to 336f, 336f to 672f, 672f to 1008f)
                    "FREQ" -> listOf(0f to 1000000f, 1000000f to 2000000f, 2000000f to 4000000f)
                    "RATE" -> listOf(0f to 10f, 10f to 100f, 100f to 10000f)
                    else -> listOf(-200f to -100f, -100f to -80f, -80f to 0f)
                }
                val count = p.getInt("range_count_$key", if (key == "RSRP") 4 else 3).coerceIn(1, 12)
                for (index in 0 until count) {
                    val fallback = defaults.getOrElse(index) { defaults.last() }
                    val legacyLowKey = if (index == 0) "range1_low_$key" else "range2_low_$key"
                    val legacyHighKey = if (index == 0) "range1_high_$key" else "range2_high_$key"
                    val low = p.getFloat("range_${index}_low_$key",
                        if (index <= 1 && p.contains(legacyLowKey)) p.getFloat(legacyLowKey, fallback.first) else fallback.first)
                    val high = p.getFloat("range_${index}_high_$key",
                        if (index <= 1 && p.contains(legacyHighKey)) p.getFloat(legacyHighKey, fallback.second) else fallback.second)
                    if (number >= low && number < high) {
                        val fallbackColor = if (key == "RSRP") when (index) {
                            0 -> Color.rgb(255, 80, 80); 1 -> Color.rgb(255, 210, 60)
                            2 -> Color.rgb(70, 160, 255); else -> Color.rgb(50, 220, 120)
                        } else when (index) {
                            0 -> Color.GREEN; 1 -> Color.YELLOW; 2 -> Color.rgb(70, 160, 255); else -> Color.WHITE
                        }
                        val legacyColorKey = if (index == 0) "range1_color_$key" else "range2_color_$key"
                        return p.getInt("range_${index}_color_$key",
                            if (index <= 1 && p.contains(legacyColorKey)) p.getInt(legacyColorKey, fallbackColor) else fallbackColor)
                    }
                }
                return fixed
            }
            else -> return fixed
        }
    }

    private fun formatRate(bytesPerSecond: Double): String {
        // Convert bytes/s to decimal megabits/s; the overlay intentionally shows no unit suffix.
        val mbps = (bytesPerSecond * 8.0) / 1_000_000.0
        return String.format(Locale.US, "%.2f", mbps)
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel("cellmonitor", "CellMonitor 信号监测", NotificationManager.IMPORTANCE_LOW))
    }

    private fun buildNotification(): Notification {
        val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, "cellmonitor") else @Suppress("DEPRECATION") Notification.Builder(this)
        return b.setContentTitle("CellMonitor 正在运行").setContentText("正在监测 LTE / NR 蜂窝信号").setSmallIcon(android.R.drawable.stat_sys_data_bluetooth).setOngoing(true).build()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        if (attached) try { wm.removeView(panel) } catch (_: Exception) {}
        super.onDestroy()
    }
    override fun onBind(intent: Intent?): IBinder? = null

    private inner class DragTouchListener(private val params: WindowManager.LayoutParams) : View.OnTouchListener {
        private var downX = 0f; private var downY = 0f; private var startX = 0; private var startY = 0
        override fun onTouch(v: View, e: MotionEvent): Boolean {
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { downX=e.rawX; downY=e.rawY; startX=params.x; startY=params.y; return true }
                MotionEvent.ACTION_MOVE -> { params.x=startX-(e.rawX-downX).toInt(); params.y=startY+(e.rawY-downY).toInt(); try { wm.updateViewLayout(panel,params) } catch (_:Exception) {}; return true }
            }
            return true
        }
    }

    private class FlowLayout(context: android.content.Context) : ViewGroup(context) {
        var maxWidthPx: Int = 1000
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val width = minOf(MeasureSpec.getSize(widthMeasureSpec), maxWidthPx)
            var x = 0
            var y = 0
            var rowHeight = 0
            var rowTopGap = 0
            for (i in 0 until childCount) {
                val child = getChildAt(i)
                measureChild(child, MeasureSpec.makeMeasureSpec(width, MeasureSpec.AT_MOST), heightMeasureSpec)
                val lp = child.layoutParams as MarginLayoutParams
                val cw = child.measuredWidth + lp.leftMargin + lp.rightMargin
                val ch = child.measuredHeight + lp.bottomMargin
                if (x > 0 && (x + cw > width || lp.topMargin > 0)) {
                    y += rowTopGap + rowHeight
                    x = 0
                    rowHeight = 0
                    rowTopGap = 0
                }
                if (x == 0) rowTopGap = maxOf(rowTopGap, lp.topMargin)
                x += cw
                rowHeight = maxOf(rowHeight, ch)
            }
            setMeasuredDimension(resolveSize(width, widthMeasureSpec), resolveSize(y + rowTopGap + rowHeight, heightMeasureSpec))
        }
        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            val width = r - l
            val rightAligned = context.getSharedPreferences("display", MODE_PRIVATE).getString("text_align", "left") == "right"
            var y = 0
            var rowWidth = 0
            var rowHeight = 0
            var rowTopGap = 0
            val row = ArrayList<View>()
            fun placeRow() {
                var x = if (rightAligned) (width - rowWidth).coerceAtLeast(0) else 0
                for (child in row) {
                    val lp = child.layoutParams as MarginLayoutParams
                    val left = x + lp.leftMargin
                    // A forced line break adds spacing above the entire row, not just its first field.
                    // This keeps the first field and all following fields on the same text baseline.
                    val top = y + rowTopGap
                    child.layout(left, top, left + child.measuredWidth, top + child.measuredHeight)
                    x += child.measuredWidth + lp.leftMargin + lp.rightMargin
                }
                y += rowTopGap + rowHeight
                row.clear()
                rowWidth = 0
                rowHeight = 0
                rowTopGap = 0
            }
            for (i in 0 until childCount) {
                val child = getChildAt(i)
                val lp = child.layoutParams as MarginLayoutParams
                val cw = child.measuredWidth + lp.leftMargin + lp.rightMargin
                val ch = child.measuredHeight + lp.bottomMargin
                if (row.isNotEmpty() && (rowWidth + cw > width || lp.topMargin > 0)) placeRow()
                if (row.isEmpty()) rowTopGap = lp.topMargin
                row.add(child)
                rowWidth += cw
                rowHeight = maxOf(rowHeight, ch)
            }
            if (row.isNotEmpty()) placeRow()
        }
        override fun generateDefaultLayoutParams() = MarginLayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
        override fun generateLayoutParams(attrs: android.util.AttributeSet?) = MarginLayoutParams(context, attrs)
        override fun generateLayoutParams(p: LayoutParams?) = MarginLayoutParams(p)
        override fun checkLayoutParams(p: LayoutParams?) = p is MarginLayoutParams
    }
}


private class ValueColorSpan(private val valueColor:Int, private val outlineColor:Int) : android.text.style.ForegroundColorSpan(valueColor) {
    override fun updateDrawState(ds: android.text.TextPaint) {
        ds.color = if (ds.style == Paint.Style.STROKE) outlineColor else valueColor
    }
}

private class OutlineTextView(context: android.content.Context) : TextView(context) {
    var outlineEnabled: Boolean = true
    var outlineWidthPx: Int = 1
    var outlineColor: Int = Color.BLACK

    override fun onDraw(canvas: Canvas) {
        val textLayout = layout
        val textPaint = paint
        if (outlineEnabled && outlineWidthPx > 0 && textLayout != null && text.isNotEmpty()) {
            val oldStyle = textPaint.style
            val oldColor = textPaint.color
            val oldWidth = textPaint.strokeWidth
            val oldJoin = textPaint.strokeJoin
            val oldCap = textPaint.strokeCap
            textPaint.style = Paint.Style.STROKE
            textPaint.color = outlineColor
            textPaint.strokeWidth = outlineWidthPx.toFloat() * 2f
            textPaint.strokeJoin = Paint.Join.ROUND
            textPaint.strokeCap = Paint.Cap.ROUND
            textLayout.draw(canvas)
            textPaint.style = oldStyle
            textPaint.color = oldColor
            textPaint.strokeWidth = oldWidth
            textPaint.strokeJoin = oldJoin
            textPaint.strokeCap = oldCap
        }
        super.onDraw(canvas)
    }
}
