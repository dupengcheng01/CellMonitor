package com.example.cellmonitor

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.*
import android.graphics.Color

class MainActivity : Activity() {
    private val requestCode = 410
    private val prefs by lazy { getSharedPreferences("display", MODE_PRIVATE) }
    private val fields = listOf("RAT" to "LTE / NR", "RSRP" to "RSRP", "SINR" to "SINR", "PCI" to "PCI", "FREQ" to "频点", "RSRQ" to "RSRQ", "RATE" to "实时速率")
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
            setPadding(dp(18), dp(18), dp(18), dp(24))
            setBackgroundColor(0xFFF5F6F8.toInt())
        }
        root.addView(TextView(this).apply { text="CellMonitor"; textSize=26f; setTextColor(0xFF18212B.toInt()) })
        root.addView(TextView(this).apply {
            text="LTE / NR 信号悬浮监测 · 设置即时保存\n不会修改网络配置，也不会接管 WalkTour 或 Cellular Pro。"
            textSize=14f; setTextColor(0xFF46515C.toInt()); setPadding(0,dp(8),0,dp(12))
        })
        root.addView(Button(this).apply { text="开启信号悬浮窗"; setOnClickListener { begin() } })
        root.addView(Button(this).apply { text="关闭悬浮窗"; setOnClickListener { stopService(Intent(this@MainActivity, OverlayService::class.java)); Toast.makeText(this@MainActivity,"悬浮窗已关闭",Toast.LENGTH_SHORT).show() } })
        root.addView(section("悬浮窗外观"))
        addSeek(root,"背景透明度","bg_alpha",0,255,0) { "$it / 255" }
        addSeek(root,"字段间隔","gap",0,24,4) { "$it dp" }
        addSeek(root,"行间距","line_gap",0,20,2) { "$it dp" }
        addSeek(root,"全局字号","font_size",8,30,13) { "$it sp" }
        addSeek(root,"悬浮窗最大宽度","max_width",120,900,340) { "$it dp" }
        root.addView(TextView(this).apply { text="悬浮窗文本整体对齐"; textSize=14f; setTextColor(Color.DKGRAY) })
        val alignChoices=listOf("左对齐","右对齐")
        root.addView(Spinner(this).apply {
            adapter=ArrayAdapter(this@MainActivity,android.R.layout.simple_spinner_dropdown_item,alignChoices)
            setSelection(if(prefs.getString("text_align","left")=="right") 1 else 0)
            onItemSelectedListener=object:AdapterView.OnItemSelectedListener {
                override fun onNothingSelected(parent:AdapterView<*>?) {}
                override fun onItemSelected(parent:AdapterView<*>?,view:View?,position:Int,id:Long) { prefs.edit().putString("text_align",if(position==1) "right" else "left").apply() }
            }
        })
        root.addView(section("字体描边"))
        root.addView(CheckBox(this).apply {
            text="启用字体描边"
            isChecked=prefs.getBoolean("outline_enabled",true)
            setOnCheckedChangeListener { _,checked -> prefs.edit().putBoolean("outline_enabled",checked).apply() }
        })
        addSeek(root,"描边粗细","outline_width",0,6,1) { "$it dp" }
        val outlineColors = listOf(
            "黑色" to Color.BLACK, "白色" to Color.WHITE, "红色" to Color.RED,
            "黄色" to Color.YELLOW, "青色" to Color.CYAN, "蓝色" to Color.BLUE,
            "绿色" to Color.GREEN, "洋红" to Color.MAGENTA
        )
        root.addView(TextView(this).apply { text="描边颜色"; textSize=14f; setTextColor(Color.DKGRAY) })
        root.addView(Spinner(this).apply {
            adapter=ArrayAdapter(this@MainActivity,android.R.layout.simple_spinner_dropdown_item,outlineColors.map { it.first })
            val selected=prefs.getInt("outline_color",Color.BLACK)
            setSelection(outlineColors.indexOfFirst { it.second==selected }.coerceAtLeast(0))
            onItemSelectedListener=object:AdapterView.OnItemSelectedListener {
                override fun onNothingSelected(parent:AdapterView<*>?) {}
                override fun onItemSelected(parent:AdapterView<*>?,view:View?,position:Int,id:Long) {
                    prefs.edit().putInt("outline_color",outlineColors[position].second).apply()
                }
            }
        })
        root.addView(section("显示字段"))
        val order = fields.map { it.first }.toMutableList()
        val savedOrder = prefs.getString("field_order", null)?.split(",").orEmpty()
        if (savedOrder.isNotEmpty()) { order.clear(); order.addAll(savedOrder.filter { k -> fields.any { it.first == k } }); fields.map { it.first }.filterNot { order.contains(it) }.forEach { order.add(it) } }
        val fieldRows = LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }
        root.addView(fieldRows)
        fun renderFieldRows() {
            fieldRows.removeAllViews()
            order.forEachIndexed { index, key ->
                val label = fields.first { it.first == key }.second
                val row = LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL; gravity=android.view.Gravity.CENTER_VERTICAL }
                row.addView(CheckBox(this).apply { text=label; isChecked=prefs.getBoolean("show_" + key,key!="RSRQ" && key!="RATE"); setOnCheckedChangeListener { _,v -> prefs.edit().putBoolean("show_" + key,v).apply() } }, LinearLayout.LayoutParams(0,dp(48),1f))
                row.addView(Button(this).apply { text="样式"; setOnClickListener { showFieldStyle(key,label) } })
                row.addView(Button(this).apply { text="↑"; isEnabled=index>0; setOnClickListener { if(index>0) { java.util.Collections.swap(order,index,index-1); prefs.edit().putString("field_order",order.joinToString(",")).apply(); renderFieldRows() } } })
                row.addView(Button(this).apply { text="↓"; isEnabled=index<order.lastIndex; setOnClickListener { if(index<order.lastIndex) { java.util.Collections.swap(order,index,index+1); prefs.edit().putString("field_order",order.joinToString(",")).apply(); renderFieldRows() } } })
                fieldRows.addView(row)
                fieldRows.addView(CheckBox(this).apply { text="独立换行"; isChecked=prefs.getBoolean("break_" + key,false); setOnCheckedChangeListener { _,v -> prefs.edit().putBoolean("break_" + key,v).apply() } })
                addSeek(fieldRows,label + " 字号","size_" + key,8,30,prefs.getInt("size_" + key,13)) { it.toString() + " sp" }
            }
        }
        renderFieldRows()
        root.addView(TextView(this).apply { text="RSRP 动态颜色固定：≥ -80 绿色；(-95,-80) 蓝色；(-105,-95] 黄色；≤ -105 红色。RSRP 颜色不可修改。"; textSize=12f; setTextColor(0xFF59636E.toInt()) })
        root.addView(section("实时速率"))
        root.addView(TextView(this).apply {
            text="根据设备总 RX/TX 字节差计算，自动显示流量较大的方向（↑ 上行 / ↓ 下行）。Android TrafficStats 可能包含 Wi-Fi 流量，并非严格蜂窝专用统计。"
            textSize=12f; setTextColor(0xFF59636E.toInt()); setPadding(0,dp(4),0,dp(8))
        })
        val unitOptions=listOf("auto","bps","B/s","KBps","MBps")
        root.addView(TextView(this).apply { text="速率单位"; textSize=14f; setTextColor(Color.DKGRAY) })
        root.addView(Spinner(this).apply {
            adapter=ArrayAdapter(this@MainActivity,android.R.layout.simple_spinner_dropdown_item,unitOptions)
            setSelection(unitOptions.indexOf(prefs.getString("rate_unit","auto")).coerceAtLeast(0))
            onItemSelectedListener=object:AdapterView.OnItemSelectedListener {
                override fun onNothingSelected(parent:AdapterView<*>?) {}
                override fun onItemSelected(parent:AdapterView<*>?,view:View?,position:Int,id:Long) { prefs.edit().putString("rate_unit",unitOptions[position]).apply() }
            }
        })
        root.addView(CheckBox(this).apply {
            text="显示状态提示"; isChecked=prefs.getBoolean("show_status",false)
            setOnCheckedChangeListener { _,checked -> prefs.edit().putBoolean("show_status",checked).apply() }
        })
        setContentView(ScrollView(this).apply { addView(root) })
    }


    private fun showFieldStyle(key:String,label:String) {
        val colors=listOf("白色" to Color.WHITE,"红色" to Color.RED,"绿色" to Color.GREEN,"蓝色" to Color.BLUE,"黄色" to Color.YELLOW,"青色" to Color.CYAN,"橙色" to Color.rgb(255,165,0))
        val fixed=Spinner(this).apply { adapter=ArrayAdapter(this@MainActivity,android.R.layout.simple_spinner_dropdown_item,colors.map { it.first }); setSelection(colors.indexOfFirst { it.second==prefs.getInt("color_" + key,Color.WHITE) }.coerceAtLeast(0)) }
        val dynamic=CheckBox(this).apply { text="启用动态颜色"; isChecked=prefs.getBoolean("dynamic_" + key,false); isEnabled=key!="RSRP" }
        fixed.isEnabled=key!="RSRP"
        val highColor=Spinner(this).apply { adapter=ArrayAdapter(this@MainActivity,android.R.layout.simple_spinner_dropdown_item,colors.map { it.first }); setSelection(colors.indexOfFirst { it.second==prefs.getInt("dynamic_high_color_" + key,Color.GREEN) }.coerceAtLeast(2)) }
        val midColor=Spinner(this).apply { adapter=ArrayAdapter(this@MainActivity,android.R.layout.simple_spinner_dropdown_item,colors.map { it.first }); setSelection(colors.indexOfFirst { it.second==prefs.getInt("dynamic_mid_color_" + key,Color.YELLOW) }.coerceAtLeast(4)) }
        val lowColor=Spinner(this).apply { adapter=ArrayAdapter(this@MainActivity,android.R.layout.simple_spinner_dropdown_item,colors.map { it.first }); setSelection(colors.indexOfFirst { it.second==prefs.getInt("dynamic_low_color_" + key,Color.RED) }.coerceAtLeast(1)) }
        val high=android.widget.EditText(this).apply { hint="高值阈值（≥）"; inputType=android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_SIGNED or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL; setText(prefs.getFloat("threshold_high_" + key,20f).toString()) }
        val low=android.widget.EditText(this).apply { hint="低值阈值（≥）"; inputType=android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_SIGNED or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL; setText(prefs.getFloat("threshold_low_" + key,10f).toString()) }
        val before=android.widget.EditText(this).apply { hint="前间隔 dp"; inputType=android.text.InputType.TYPE_CLASS_NUMBER; setText(prefs.getInt("prefix_gap_" + key,0).toString()) }
        val after=android.widget.EditText(this).apply { hint="后间隔 dp"; inputType=android.text.InputType.TYPE_CLASS_NUMBER; setText(prefs.getInt("suffix_gap_" + key,4).toString()) }
        val box=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(dp(20),dp(8),dp(20),dp(4)); addView(TextView(this@MainActivity).apply { text="固定颜色" }); addView(fixed); addView(dynamic); addView(TextView(this@MainActivity).apply { text="动态颜色分段：高值 ≥ 高阈值；中值 ≥ 低阈值且 < 高阈值；低值 < 低阈值。阈值自动分段，不重叠。" }); addView(high); addView(TextView(this@MainActivity).apply { text="高值颜色" }); addView(highColor); addView(low); addView(TextView(this@MainActivity).apply { text="中值颜色" }); addView(midColor); addView(TextView(this@MainActivity).apply { text="低值颜色" }); addView(lowColor); addView(TextView(this@MainActivity).apply { text="字段专属间隔" }); addView(before); addView(after) }
        android.app.AlertDialog.Builder(this).setTitle(label + " 样式").setView(ScrollView(this).apply { addView(box) }).setNegativeButton("取消",null).setPositiveButton("保存") { _,_ ->
            val h=high.text.toString().toFloatOrNull() ?: 20f
            val l=low.text.toString().toFloatOrNull() ?: 10f
            if(key!="RSRP" && h<=l) { Toast.makeText(this,"高值阈值必须大于低值阈值",Toast.LENGTH_LONG).show(); return@setPositiveButton }
            prefs.edit().putInt("color_" + key,colors[fixed.selectedItemPosition].second).putBoolean("dynamic_" + key,key!="RSRP" && dynamic.isChecked).putFloat("threshold_high_" + key,h) .putFloat("threshold_low_" + key,l).putInt("dynamic_high_color_" + key,colors[highColor.selectedItemPosition].second).putInt("dynamic_mid_color_" + key,colors[midColor.selectedItemPosition].second).putInt("dynamic_low_color_" + key,colors[lowColor.selectedItemPosition].second).putInt("prefix_gap_" + key,(before.text.toString().toIntOrNull() ?: 0).coerceIn(0,40)).putInt("suffix_gap_" + key,(after.text.toString().toIntOrNull() ?: 4).coerceIn(0,40)).apply()
        }.show()
    }

    private fun section(s:String)=TextView(this).apply {
        text=s; textSize=17f; setTextColor(0xFF18212B.toInt())
        setPadding(0,dp(16),0,dp(5)); setTypeface(null,android.graphics.Typeface.BOLD)
    }

    private fun addSeek(parent:LinearLayout,label:String,key:String,min:Int,max:Int,default:Int,format:(Int)->String) {
        val box=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(0,dp(3),0,dp(3)) }
        val title=TextView(this).apply { setTextColor(0xFF34404C.toInt()); textSize=13f }
        val seek=SeekBar(this).apply {
            this.max=max-min
            progress=(prefs.getInt(key,default).coerceIn(min,max)-min)
            setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s:SeekBar?,v:Int,from:Boolean) {
                    val value=v+min; title.text="$label：${format(value)}"
                    if(from) prefs.edit().putInt(key,value).apply()
                }
                override fun onStartTrackingTouch(s:SeekBar?) {}
                override fun onStopTrackingTouch(s:SeekBar?) {}
            })
        }
        title.text="$label：${format(seek.progress+min)}"
        box.addView(title); box.addView(seek); parent.addView(box)
    }

    private fun dp(v:Int)=(v*resources.displayMetrics.density).toInt()

    private fun begin() {
        val missing=requiredPermissions.filter { checkSelfPermission(it)!=PackageManager.PERMISSION_GRANTED }
        if(missing.isNotEmpty()) { requestPermissions(missing.toTypedArray(),requestCode); return }
        if(!Settings.canDrawOverlays(this)) {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:$packageName")))
            Toast.makeText(this,"请允许显示在其他应用上层，然后返回开启",Toast.LENGTH_LONG).show(); return
        }
        val intent=Intent(this,OverlayService::class.java)
        if(Build.VERSION.SDK_INT>=26) startForegroundService(intent) else startService(intent)
    }

    override fun onRequestPermissionsResult(requestCode:Int,permissions:Array<out String>,grantResults:IntArray) {
        super.onRequestPermissionsResult(requestCode,permissions,grantResults)
        if(requestCode==this.requestCode) {
            if(requiredPermissions.all { checkSelfPermission(it)==PackageManager.PERMISSION_GRANTED }) begin()
            else Toast.makeText(this,"缺少电话状态或精确位置权限",Toast.LENGTH_LONG).show()
        }
    }
}