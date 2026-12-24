package com.example.cellmonitor

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    private val requestCode = 410
    private val requiredPermissions: Array<String>
        get() = buildList {
            add(Manifest.permission.READ_PHONE_STATE)
            add(Manifest.permission.ACCESS_FINE_LOCATION)
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        }.toTypedArray()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 36, 28, 28)
            setBackgroundColor(0xFFF5F6F8.toInt())
        }
        val title = TextView(this).apply { text = "CellMonitor"; textSize = 26f; setTextColor(0xFF18212B.toInt()) }
        val desc = TextView(this).apply {
            text = "LTE 4G / NR 5G 实时信号悬浮监测\n\n读取 RSRP、SINR、PCI 和 EARFCN / NR-ARFCN。\n不会修改网络配置，也不会主动扫描或切换小区。\n\n提示：Android 系统和手机基带可能限制信号数据的更新频率或可见字段。"
            textSize = 15f; setTextColor(0xFF46515C.toInt()); setPadding(0, 18, 0, 22)
        }
        val start = Button(this).apply { text = "开启信号悬浮窗"; setOnClickListener { begin() } }
        val stop = Button(this).apply { text = "关闭悬浮窗"; setOnClickListener { stopService(Intent(this@MainActivity, OverlayService::class.java)); Toast.makeText(this@MainActivity, "悬浮窗已关闭", Toast.LENGTH_SHORT).show() } }
        root.addView(title); root.addView(desc); root.addView(start); root.addView(stop)
        setContentView(root)
    }

    private fun begin() {
        val missing = requiredPermissions.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) { requestPermissions(missing.toTypedArray(), requestCode); return }
        if (!Settings.canDrawOverlays(this)) {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            Toast.makeText(this, "请允许 CellMonitor 显示在其他应用上层，然后返回再点开启", Toast.LENGTH_LONG).show()
            return
        }
        startOverlay()
    }

    private fun startOverlay() {
        val intent = Intent(this, OverlayService::class.java)
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(intent) else startService(intent)
        Toast.makeText(this, "信号悬浮监测已启动", Toast.LENGTH_SHORT).show()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == this.requestCode) {
            if (requiredPermissions.all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }) begin()
            else Toast.makeText(this, "缺少电话状态或精确位置权限，无法读取完整小区信息", Toast.LENGTH_LONG).show()
        }
    }

    override fun onResume() { super.onResume() }
}
