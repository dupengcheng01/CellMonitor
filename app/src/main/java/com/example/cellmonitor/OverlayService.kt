package com.example.cellmonitor

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.telephony.CellInfo
import android.telephony.CellInfoLte
import android.telephony.CellInfoNr
import android.telephony.CellSignalStrengthLte
import android.telephony.CellSignalStrengthNr
import android.telephony.TelephonyManager
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import java.util.concurrent.Executor

class OverlayService : Service() {
    private lateinit var wm: WindowManager
    private lateinit var panel: LinearLayout
    private lateinit var values: TextView
    private lateinit var status: TextView
    private lateinit var tm: TelephonyManager
    private val handler = Handler(Looper.getMainLooper())
    private var attached = false
    private var requestInFlight = false
    private var lastDataAt = 0L
    private var callbackRegistered = false
    private var telephonyCallback: android.telephony.TelephonyCallback? = null

    private val poll = object : Runnable {
        override fun run() {
            try {
                if (Settings.Global.getInt(contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) == 1) {
                    showUnavailable("飞行模式", "N/A", "N/A", "N/A", "N/A")
                } else if (!hasReadPermissions()) {
                    showUnavailable("缺少权限", "N/A", "N/A", "N/A", "N/A")
                } else {
                    requestCells()
                    if (lastDataAt == 0L || System.currentTimeMillis() - lastDataAt > 12000L) {
                        status.text = "等待基带数据…"
                    }
                }
            } catch (_: SecurityException) {
                showUnavailable("权限不可用", "N/A", "N/A", "N/A", "N/A")
            } catch (_: Exception) {
                showUnavailable("暂不可用", "N/A", "N/A", "N/A", "N/A")
            } finally {
                handler.postDelayed(this, 1000L)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        startForeground(77, buildNotification())
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        tm = getSystemService(TELEPHONY_SERVICE) as TelephonyManager
        if (Settings.canDrawOverlays(this)) createOverlay() else stopSelf()
        registerSignalCallback()
        handler.post(poll)
    }

    private fun hasReadPermissions(): Boolean =
        checkSelfPermission(Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED &&
        checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun createOverlay() {
        panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(9), dp(12), dp(9))
            background = GradientDrawable().apply {
                setColor(0xE91A222C.toInt()); cornerRadius = dp(12).toFloat()
                setStroke(dp(1), 0x8836D399.toInt())
            }
        }
        val header = TextView(this).apply { text = "CELL MONITOR  ·  LTE / NR"; textSize = 10f; setTextColor(0xFF9AA8B6.toInt()) }
        values = TextView(this).apply { text = "RSRP  N/A     SINR  N/A\nPCI   N/A     FREQ  N/A"; textSize = 13f; setTextColor(Color.WHITE); setPadding(0, dp(5), 0, dp(3)); typeface = android.graphics.Typeface.MONOSPACE }
        status = TextView(this).apply { text = "正在初始化…"; textSize = 10f; setTextColor(0xFF36D399.toInt()) }
        panel.addView(header); panel.addView(values); panel.addView(status)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.END; x = dp(10); y = dp(110) }
        panel.setOnTouchListener(DragTouchListener(params))
        try { wm.addView(panel, params); attached = true } catch (_: Exception) { stopSelf() }
    }

    private fun registerSignalCallback() {
        if (Build.VERSION.SDK_INT >= 31) {
            try {
                val cb = object : android.telephony.TelephonyCallback(), android.telephony.TelephonyCallback.SignalStrengthsListener {
                    override fun onSignalStrengthsChanged(signalStrength: android.telephony.SignalStrength) {
                        // CellInfo below is the source for PCI and channel; callback keeps the service informed of signal changes.
                    }
                }
                telephonyCallback = cb
                tm.registerTelephonyCallback(mainExecutor, cb)
                callbackRegistered = true
            } catch (_: Exception) { callbackRegistered = false }
        }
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
                        if (lastDataAt == 0L) showUnavailable("基带暂不可读", "N/A", "N/A", "N/A", "N/A")
                    }
                })
            } catch (_: SecurityException) { requestInFlight = false; showUnavailable("权限不足", "N/A", "N/A", "N/A", "N/A") }
            catch (_: Exception) { requestInFlight = false }
        } else {
            try { consumeCells(tm.allCellInfo ?: emptyList()) } catch (_: Exception) { showUnavailable("暂不可用", "N/A", "N/A", "N/A", "N/A") }
        }
    }

    private fun consumeCells(cells: List<CellInfo>) {
        try {
            val serving = cells.firstOrNull { it.isRegistered } ?: cells.firstOrNull()
            if (serving == null) { showUnavailable("无服务 / 无小区", "N/A", "N/A", "N/A", "N/A"); return }
            when (serving) {
                is CellInfoLte -> {
                    val id = serving.cellIdentity
                    val sig = serving.cellSignalStrength
                    val rsrp = valid(sig.rsrp)
                    val sinr = if (sig.rssnr == CellInfo.UNAVAILABLE || sig.rssnr == Int.MAX_VALUE) "N/A" else String.format(java.util.Locale.US, "%.1f", sig.rssnr / 10.0)
                    showData("LTE", rsrp, sinr, valid(id.pci), valid(id.earfcn), serving.isRegistered)
                }
                is CellInfoNr -> {
                    val id = serving.cellIdentity as? android.telephony.CellIdentityNr
                    val sig = serving.cellSignalStrength as? CellSignalStrengthNr
                    if (id == null || sig == null) { showUnavailable("NR 数据不完整", "N/A", "N/A", "N/A", "N/A"); return }
                    showData("NR 5G", valid(sig.ssRsrp), valid(sig.ssSinr), valid(id.pci), valid(id.nrarfcn), serving.isRegistered)
                }
                else -> showUnavailable("非 LTE / NR 小区", "N/A", "N/A", "N/A", "N/A")
            }
        } catch (_: SecurityException) { showUnavailable("权限不足", "N/A", "N/A", "N/A", "N/A") }
        catch (_: Exception) { showUnavailable("读取异常", "N/A", "N/A", "N/A", "N/A") }
    }

    private fun valid(value: Int): String = if (value == CellInfo.UNAVAILABLE || value == Int.MAX_VALUE) "N/A" else value.toString()

    private fun showData(rat: String, rsrp: String, sinr: String, pci: String, freq: String, registered: Boolean) {
        lastDataAt = System.currentTimeMillis()
        values.text = "RSRP  $rsrp dBm   SINR  $sinr dB\nPCI   $pci       FREQ  $freq"
        status.text = "$rat  ·  ${if (registered) "已注册小区" else "邻区 / 未注册"}"
    }

    private fun showUnavailable(reason: String, rsrp: String, sinr: String, pci: String, freq: String) {
        values.text = "RSRP  $rsrp       SINR  $sinr\nPCI   $pci       FREQ  $freq"
        status.text = reason
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel("cellmonitor", "CellMonitor 信号监测", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, "cellmonitor") else @Suppress("DEPRECATION") Notification.Builder(this)
        return builder.setContentTitle("CellMonitor 正在运行").setContentText("正在监测 LTE / NR 蜂窝信号").setSmallIcon(android.R.drawable.stat_sys_data_bluetooth).setOngoing(true).build()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        if (Build.VERSION.SDK_INT >= 31 && callbackRegistered) {
            try { telephonyCallback?.let { tm.unregisterTelephonyCallback(it) } } catch (_: Exception) {}
        }
        if (attached) try { wm.removeView(panel) } catch (_: Exception) {}
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private inner class DragTouchListener(private val params: WindowManager.LayoutParams) : View.OnTouchListener {
        private var downX = 0f; private var downY = 0f; private var startX = 0; private var startY = 0
        override fun onTouch(v: View, event: MotionEvent): Boolean {
            when (event.action) {
                MotionEvent.ACTION_DOWN -> { downX = event.rawX; downY = event.rawY; startX = params.x; startY = params.y; return true }
                MotionEvent.ACTION_MOVE -> {
                    params.x = startX - (event.rawX - downX).toInt()
                    params.y = startY + (event.rawY - downY).toInt()
                    try { wm.updateViewLayout(panel, params) } catch (_: Exception) {}
                    return true
                }
            }
            return true
        }
    }
}
