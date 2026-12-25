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
    private val fields = listOf("RAT" to "LTE / NR", "RSRP" to "RSRP", "SINR" to "SINR", "FREQ" to "频点", "PCI" to "PCI", "RSRQ" to "RSRQ", "RATE" to "实时速率")
    private val requiredPermissions: Array<String>
        get() = buildList {
            add(Manifest.permission.READ_PHONE_STATE)
            add(Manifest.permission.ACCESS_FINE_LOCATION)
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        }.toTypedArray()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!prefs.getBoolean("spacing_preset_v2_applied", false)) {
            prefs.edit().putInt("gap", 12).putInt("suffix_gap_RSRP", 15)
                .putInt("suffix_gap_SINR", 15).putBoolean("spacing_preset_v2_applied", true).apply()
        }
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
        addSeek(root,"字段间隔","gap",0,24,12) { "$it dp" }
        addSeek(root,"行间距","line_gap",0,20,2) { "$it dp" }
        addSeek(root,"全局字号","font_size",8,30,13) { "$it sp" }
        addSeek(root,"悬浮窗最大宽度","max_width",120,1000,340) { "$it dp" }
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
        root.addView(colorSettingButton("描边颜色","outline_color",Color.BLACK))
        root.addView(section("显示字段"))
        val order = fields.map { it.first }.toMutableList()
        val savedOrder = prefs.getString("field_order", null)?.split(",").orEmpty()
        if (savedOrder.isNotEmpty()) { order.clear(); order.addAll(savedOrder.filter { k -> fields.any { it.first == k } }); fields.map { it.first }.filterNot { order.contains(it) }.forEach { order.add(it) } }
        if (order.contains("FREQ") && order.contains("PCI") && order.indexOf("FREQ") > order.indexOf("PCI")) { order.remove("FREQ"); order.add(order.indexOf("PCI"), "FREQ") }
        val fieldRows = LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }
        root.addView(fieldRows)
        fun renderFieldRows() {
            fieldRows.removeAllViews()
            order.forEachIndexed { index, key ->
                val label = fields.first { it.first == key }.second
                val row = LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL; gravity=android.view.Gravity.CENTER_VERTICAL }
                row.addView(CheckBox(this).apply { text=label; isChecked=prefs.getBoolean("show_" + key,key!="RSRQ" && key!="RATE"); setOnCheckedChangeListener { _,v -> prefs.edit().putBoolean("show_" + key,v).apply() } }, LinearLayout.LayoutParams(0,dp(48),1f))
                row.addView(TextView(this).apply {
                    text="样式"; textSize=12f; gravity=android.view.Gravity.CENTER
                    setTextColor(0xFF263238.toInt()); background=android.graphics.drawable.GradientDrawable().apply { setColor(0xFFE5E9EF.toInt()); cornerRadius=dp(4).toFloat() }
                    setPadding(dp(5),dp(5),dp(5),dp(5)); setOnClickListener { showFieldStyle(key,label) }
                }, LinearLayout.LayoutParams(dp(42),dp(32)).apply { marginStart=dp(3) })
                row.addView(TextView(this).apply {
                    text="↑"; textSize=16f; gravity=android.view.Gravity.CENTER; setTextColor(0xFF263238.toInt())
                    background=android.graphics.drawable.GradientDrawable().apply { setColor(0xFFE5E9EF.toInt()); cornerRadius=dp(4).toFloat() }
                    isEnabled=index>0; alpha=if(isEnabled) 1f else 0.35f; setOnClickListener { if(index>0) { java.util.Collections.swap(order,index,index-1); prefs.edit().putString("field_order",order.joinToString(",")).apply(); renderFieldRows() } }
                }, LinearLayout.LayoutParams(dp(32),dp(32)).apply { marginStart=dp(3) })
                row.addView(TextView(this).apply {
                    text="↓"; textSize=16f; gravity=android.view.Gravity.CENTER; setTextColor(0xFF263238.toInt())
                    background=android.graphics.drawable.GradientDrawable().apply { setColor(0xFFE5E9EF.toInt()); cornerRadius=dp(4).toFloat() }
                    isEnabled=index<order.lastIndex; alpha=if(isEnabled) 1f else 0.35f; setOnClickListener { if(index<order.lastIndex) { java.util.Collections.swap(order,index,index+1); prefs.edit().putString("field_order",order.joinToString(",")).apply(); renderFieldRows() } }
                }, LinearLayout.LayoutParams(dp(32),dp(32)).apply { marginStart=dp(3) })
                fieldRows.addView(row)
                fieldRows.addView(CheckBox(this).apply { text="独立换行"; isChecked=prefs.getBoolean("break_" + key,false); setOnCheckedChangeListener { _,v -> prefs.edit().putBoolean("break_" + key,v).apply() } })
            }
        }
        renderFieldRows()
        root.addView(TextView(this).apply { text="RSRP 默认按信号强度动态着色；其他字段可在“样式”中配置范围或文本规则。"; textSize=12f; setTextColor(0xFF59636E.toInt()) })
        root.addView(section("实时速率"))
        root.addView(TextView(this).apply {
            text="根据设备总 RX/TX 字节差计算，自动显示流量较大的方向（↑ 上行 / ↓ 下行）。Android TrafficStats 可能包含 Wi-Fi 流量，并非严格蜂窝专用统计。"
            textSize=12f; setTextColor(0xFF59636E.toInt()); setPadding(0,dp(4),0,dp(8))
        })
        root.addView(TextView(this).apply {
            text="速率统一按 Mbps 换算显示，仅显示数值，不显示单位。"
            textSize=12f; setTextColor(0xFF59636E.toInt()); setPadding(0,dp(2),0,dp(8))
        })
        root.addView(CheckBox(this).apply {
            text="显示状态提示"; isChecked=prefs.getBoolean("show_status",false)
            setOnCheckedChangeListener { _,checked -> prefs.edit().putBoolean("show_status",checked).apply() }
        })
        setContentView(ScrollView(this).apply { addView(root) })
    }


    private val presetColors = listOf(
        Color.WHITE, Color.BLACK, Color.RED, Color.GREEN, Color.BLUE, Color.YELLOW,
        Color.CYAN, Color.MAGENTA, Color.rgb(255,165,0), Color.rgb(156,39,176),
        Color.rgb(233,30,99), Color.GRAY, Color.DKGRAY
    )

    private fun colorSettingButton(label:String,key:String,default:Int): LinearLayout {
        val row=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL; gravity=android.view.Gravity.CENTER_VERTICAL }
        row.addView(TextView(this).apply { text=label; textSize=14f; setTextColor(Color.DKGRAY) },LinearLayout.LayoutParams(0,dp(44),1f))
        row.addView(colorButton(prefs.getInt(key,default)) { color -> prefs.edit().putInt(key,color).apply() })
        return row
    }

    private fun colorButton(initial:Int,onPicked:(Int)->Unit): TextView {
        return TextView(this).apply {
            text=String.format("#%06X",0xFFFFFF and initial); textSize=12f; gravity=android.view.Gravity.CENTER
            setTextColor(if(android.graphics.Color.luminance(initial)<0.45f) Color.WHITE else Color.BLACK)
            background=android.graphics.drawable.GradientDrawable().apply {
                setColor(initial); cornerRadius=dp(6).toFloat(); setStroke(dp(1),0xFF9AA4AE.toInt())
            }
            setPadding(dp(10),dp(8),dp(10),dp(8))
            setOnClickListener { showColorPalette(initial) { color ->
                text=String.format("#%06X",0xFFFFFF and color)
                background=android.graphics.drawable.GradientDrawable().apply {
                    setColor(color); cornerRadius=dp(6).toFloat(); setStroke(dp(1),0xFF9AA4AE.toInt())
                }
                setTextColor(if(android.graphics.Color.luminance(color)<0.45f) Color.WHITE else Color.BLACK)
                onPicked(color)
            } }
        }
    }

    /**
     * Full color picker: saturation/value spectrum, hue strip, hex input and common swatches.
     * Used by every color setting instead of the former fixed 12-color popup.
     */
    private fun showColorPalette(current:Int,onPicked:(Int)->Unit) {
        val hsv=FloatArray(3)
        Color.colorToHSV(current,hsv)
        val picker=ColorSpectrumView(this,hsv)
        val preview=TextView(this).apply {
            text=String.format("#%06X",0xFFFFFF and current)
            gravity=android.view.Gravity.CENTER
            textSize=14f
            setPadding(dp(8),dp(10),dp(8),dp(10))
            setBackgroundColor(current)
            setTextColor(if(Color.luminance(current)<0.45f) Color.WHITE else Color.BLACK)
        }
        val hex=EditText(this).apply {
            setSingleLine(true)
            hint="#RRGGBB"
            inputType=android.text.InputType.TYPE_CLASS_TEXT
            setText(String.format("#%06X",0xFFFFFF and current))
            setSelection(text.length)
        }
        fun updatePreview(color:Int,updateHex:Boolean) {
            preview.text=String.format("#%06X",0xFFFFFF and color)
            preview.setBackgroundColor(color)
            preview.setTextColor(if(Color.luminance(color)<0.45f) Color.WHITE else Color.BLACK)
            if(updateHex && hex.text.toString()!=preview.text) hex.setText(preview.text)
        }
        picker.onColorChanged={ color -> updatePreview(color,true) }
        hex.addTextChangedListener(object:android.text.TextWatcher {
            override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int) {}
            override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int) {
                val raw=s?.toString()?.trim()?.removePrefix("#") ?: return
                if(raw.length==6) try {
                    val color=Color.parseColor("#"+raw)
                    Color.colorToHSV(color,hsv)
                    picker.setColor(color)
                    updatePreview(color,false)
                } catch (_:IllegalArgumentException) {}
            }
            override fun afterTextChanged(s:android.text.Editable?) {}
        })
        val swatches=LinearLayout(this).apply {
            orientation=LinearLayout.HORIZONTAL
            gravity=android.view.Gravity.CENTER_VERTICAL
        }
        presetColors.forEach { color ->
            val chip=View(this).apply {
                background=android.graphics.drawable.GradientDrawable().apply {
                    setColor(color); shape=android.graphics.drawable.GradientDrawable.RECTANGLE
                    cornerRadius=dp(5).toFloat(); setStroke(dp(1),0xFF9AA4AE.toInt())
                }
                setOnClickListener {
                    Color.colorToHSV(color,hsv); picker.setColor(color); updatePreview(color,true)
                }
            }
            swatches.addView(chip,LinearLayout.LayoutParams(dp(27),dp(27)).apply {
                setMargins(dp(3),dp(3),dp(3),dp(3))
            })
        }
        val content=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            setPadding(dp(14),dp(12),dp(14),dp(4))
            addView(picker,LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,dp(210)))
            addView(preview,LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,dp(38)).apply { topMargin=dp(10) })
            addView(hex,LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,dp(48)))
            addView(TextView(this@MainActivity).apply {
                text="常用颜色"; textSize=12f; setTextColor(Color.DKGRAY)
            })
            addView(swatches)
        }
        android.app.AlertDialog.Builder(this).setTitle("颜色调色板")
            .setView(content).setNegativeButton("取消",null)
            .setPositiveButton("确定") { _,_ ->
                val result=try { Color.parseColor(hex.text.toString().trim().let { if(it.startsWith("#")) it else "#$it" }) }
                    catch (_:Exception) { picker.selectedColor() }
                onPicked(result)
            }.show()
    }

    private class ColorSpectrumView(context:android.content.Context, initialHsv:FloatArray) : View(context) {
        private val hsv=initialHsv.copyOf()
        private val paint=android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        private var square=android.graphics.RectF()
        private var hueRect=android.graphics.RectF()
        var onColorChanged:((Int)->Unit)?=null
        private val density=resources.displayMetrics.density
        private fun dp(v:Float)=v*density
        fun selectedColor()=Color.HSVToColor(hsv)
        fun setColor(color:Int) {
            Color.colorToHSV(color,hsv); invalidate(); onColorChanged?.invoke(selectedColor())
        }
        override fun onDraw(canvas:android.graphics.Canvas) {
            super.onDraw(canvas)
            val gap=dp(12f); val barW=dp(24f)
            square.set(0f,0f,width-barW-gap,height.toFloat())
            hueRect.set(width-barW,0f,width.toFloat(),height.toFloat())
            paint.shader=android.graphics.LinearGradient(square.left,square.top,square.right,square.top,
                Color.WHITE,Color.HSVToColor(floatArrayOf(hsv[0],1f,1f)),android.graphics.Shader.TileMode.CLAMP)
            canvas.drawRoundRect(square,dp(5f),dp(5f),paint)
            paint.shader=android.graphics.LinearGradient(0f,square.top,0f,square.bottom,
                0x00000000,Color.BLACK,android.graphics.Shader.TileMode.CLAMP)
            canvas.drawRoundRect(square,dp(5f),dp(5f),paint)
            val hueColors=intArrayOf(Color.RED,Color.MAGENTA,Color.BLUE,Color.CYAN,Color.GREEN,Color.YELLOW,Color.RED)
            paint.shader=android.graphics.LinearGradient(0f,hueRect.top,0f,hueRect.bottom,hueColors,null,android.graphics.Shader.TileMode.CLAMP)
            canvas.drawRoundRect(hueRect,dp(5f),dp(5f),paint)
            paint.shader=null
            val cx=square.left+hsv[1]*square.width()
            val cy=square.top+(1f-hsv[2])*square.height()
            paint.style=android.graphics.Paint.Style.STROKE; paint.strokeWidth=dp(2f); paint.color=Color.WHITE
            canvas.drawCircle(cx,cy,dp(7f),paint)
            paint.color=Color.BLACK; paint.strokeWidth=dp(1f); canvas.drawCircle(cx,cy,dp(8f),paint)
            val hy=hueRect.top+(hsv[0]/360f)*hueRect.height()
            paint.style=android.graphics.Paint.Style.STROKE; paint.strokeWidth=dp(3f); paint.color=Color.WHITE
            canvas.drawRect(hueRect.left-dp(2f),hy-dp(2f),hueRect.right+dp(2f),hy+dp(2f),paint)
            paint.style=android.graphics.Paint.Style.FILL
        }
        override fun onTouchEvent(event:android.view.MotionEvent):Boolean {
            if(event.action!=android.view.MotionEvent.ACTION_DOWN && event.action!=android.view.MotionEvent.ACTION_MOVE) return true
            if(event.x>=hueRect.left) {
                hsv[0]=(((event.y-hueRect.top)/hueRect.height()).coerceIn(0f,1f))*360f
            } else {
                hsv[1]=((event.x-square.left)/square.width()).coerceIn(0f,1f)
                hsv[2]=(1f-(event.y-square.top)/square.height()).coerceIn(0f,1f)
            }
            invalidate(); onColorChanged?.invoke(selectedColor()); return true
        }
    }

    private fun showFieldStyle(key:String,label:String) {
        val defaultMode = if(key=="RSRP" || prefs.getBoolean("dynamic_"+key,false)) "range" else "fixed"
        val mode=prefs.getString("color_mode_"+key,defaultMode) ?: defaultMode
        val choice=android.widget.RadioGroup(this).apply {
            orientation=android.widget.RadioGroup.VERTICAL
            addView(RadioButton(this@MainActivity).apply { text="固定颜色"; id=1 })
            addView(RadioButton(this@MainActivity).apply { text="按范围动态颜色"; id=2 })
            addView(RadioButton(this@MainActivity).apply { text="按包含文本匹配颜色"; id=3 })
            check(when(mode) { "range" -> 2; "text" -> 3; else -> 1 })
        }
        val fixedColor=LinearLayout(this).apply {
            orientation=LinearLayout.HORIZONTAL; gravity=android.view.Gravity.CENTER_VERTICAL
            addView(TextView(this@MainActivity).apply { text="固定颜色"; textSize=13f; setTextColor(Color.DKGRAY) },LinearLayout.LayoutParams(0,dp(44),1f))
            addView(colorButton(prefs.getInt("color_"+key,Color.WHITE)) { prefs.edit().putInt("color_"+key,it).apply() })
        }
        val before=EditText(this).apply { hint="dp"; inputType=android.text.InputType.TYPE_CLASS_NUMBER; setText(prefs.getInt("prefix_gap_"+key,0).toString()) }
        val after=EditText(this).apply { hint="dp"; inputType=android.text.InputType.TYPE_CLASS_NUMBER; setText(prefs.getInt("suffix_gap_"+key,0).toString()) }
        val sizeLabel=TextView(this).apply { text="字段文本字号：${prefs.getInt("size_"+key,prefs.getInt("font_size",13))} sp"; textSize=13f }
        val sizeSeek=SeekBar(this).apply {
            max=22
            progress=(prefs.getInt("size_"+key,prefs.getInt("font_size",13)).coerceIn(8,30)-8)
            setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seek:SeekBar?,progress:Int,fromUser:Boolean) {
                    val value=progress+8; sizeLabel.text="字段文本字号：$value sp"
                    if(fromUser) prefs.edit().putInt("size_"+key,value).apply()
                }
                override fun onStartTrackingTouch(seek:SeekBar?) {}
                override fun onStopTrackingTouch(seek:SeekBar?) {}
            })
        }
        val intervalRow=LinearLayout(this).apply {
            orientation=LinearLayout.HORIZONTAL; gravity=android.view.Gravity.CENTER_VERTICAL
            addView(TextView(this@MainActivity).apply { text="前间隔："; textSize=13f },LinearLayout.LayoutParams(-2,dp(44)))
            addView(before,LinearLayout.LayoutParams(0,dp(44),1f))
            addView(TextView(this@MainActivity).apply { text="后间隔："; textSize=13f; setPadding(dp(8),0,0,0) },LinearLayout.LayoutParams(-2,dp(44)))
            addView(after,LinearLayout.LayoutParams(0,dp(44),1f))
        }
        fun saveStyle() {
            val selected=when(choice.checkedRadioButtonId) { 2 -> "range"; 3 -> "text"; else -> "fixed" }
            prefs.edit().putString("color_mode_"+key,selected)
                .putBoolean("dynamic_"+key,selected=="range")
                .putInt("prefix_gap_"+key,(before.text.toString().toIntOrNull()?:0).coerceIn(0,40))
                .putInt("suffix_gap_"+key,(after.text.toString().toIntOrNull()?:0).coerceIn(0,40))
                .putInt("size_"+key,sizeSeek.progress+8).apply()
        }
        val rangeButton=TextView(this).apply {
            text="设置动态范围…"; textSize=14f; gravity=android.view.Gravity.CENTER_VERTICAL
            setTextColor(0xFF1976D2.toInt()); setPadding(0,dp(8),0,dp(8))
            setOnClickListener {
                choice.check(2); saveStyle(); showRangeStyle(key,label)
            }
        }
        val textRuleButton=TextView(this).apply {
            text="设置文本颜色规则…"; textSize=14f; gravity=android.view.Gravity.CENTER_VERTICAL
            setTextColor(0xFF1976D2.toInt()); setPadding(0,dp(8),0,dp(8))
            setOnClickListener {
                choice.check(3); saveStyle(); showTextColorRules(key,label)
            }
        }
        val body=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL; setPadding(dp(18),dp(8),dp(18),dp(8))
            addView(TextView(this@MainActivity).apply { text="数值颜色模式"; textSize=14f })
            addView(choice); addView(fixedColor)
            addView(rangeButton); addView(textRuleButton)
            addView(TextView(this@MainActivity).apply { text="字段专属间隔（与全局间隔叠加）"; textSize=13f })
            addView(intervalRow); addView(sizeLabel); addView(sizeSeek)
            addView(TextView(this@MainActivity).apply { text="文本规则按列表从上到下匹配，首条命中规则生效；未命中时使用固定颜色。"; textSize=12f })
        }
        android.app.AlertDialog.Builder(this).setTitle(label+" 样式")
            .setView(ScrollView(this).apply { addView(body) })
            .setNegativeButton("取消",null)
            .setPositiveButton("保存") { _,_ -> saveStyle() }
            .show()
    }

    private fun showTextColorRules(key:String,label:String) {
        data class RuleRow(val value:EditText,val match:Spinner,var color:Int,val colorView:TextView)
        val rows=mutableListOf<RuleRow>()
        val list=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }
        val scroll=ScrollView(this).apply { addView(list); isFillViewport=true }
        fun addRule(index:Int) {
            val value=EditText(this).apply {
                hint="匹配文本"; setSingleLine(true); textSize=14f
                setText(prefs.getString("text_rule_${index}_value_$key","") ?: "")
            }
            val match=Spinner(this).apply {
                adapter=ArrayAdapter(this@MainActivity,android.R.layout.simple_spinner_dropdown_item,listOf("包含","等于"))
                setSelection(if(prefs.getString("text_rule_${index}_match_$key","contains")=="equals") 1 else 0)
            }
            val color=prefs.getInt("text_rule_${index}_color_$key",Color.YELLOW)
            val colorView=colorButton(color) { picked ->
                val row=rows.getOrNull(index) ?: return@colorButton
                row.color=picked
            }
            val remove=TextView(this).apply {
                text="×"; textSize=22f; gravity=android.view.Gravity.CENTER
                setTextColor(0xFFB3261E.toInt()); setOnClickListener {
                    val row=rows.getOrNull(index) ?: return@setOnClickListener
                    rows.remove(row); list.removeViewAt(index); refreshRules()
                }
            }
            val row=LinearLayout(this).apply {
                orientation=LinearLayout.HORIZONTAL; gravity=android.view.Gravity.CENTER_VERTICAL
                addView(value,LinearLayout.LayoutParams(0,dp(46),1f))
                addView(match,LinearLayout.LayoutParams(dp(72),dp(46)))
                addView(colorView,LinearLayout.LayoutParams(dp(82),dp(38)).apply { marginStart=dp(4) })
                addView(remove,LinearLayout.LayoutParams(dp(34),dp(42)))
            }
            rows.add(RuleRow(value,match,color,colorView))
            list.addView(row)
        }
        fun refreshRules() {
            val saved=rows.map { Triple(it.value.text.toString(),if(it.match.selectedItemPosition==1) "equals" else "contains",it.color) }
            rows.clear(); list.removeAllViews()
            saved.forEachIndexed { index,item ->
                addRule(index)
                rows[index].value.setText(item.first)
                rows[index].match.setSelection(if(item.second=="equals") 1 else 0)
                rows[index].color=item.third
            }
            // Rebuild color controls after reindexing so each rule edits its own color.
            list.removeAllViews(); rows.clear()
            saved.forEachIndexed { index,item ->
                val value=EditText(this).apply { hint="匹配文本"; setSingleLine(true); textSize=14f; setText(item.first) }
                val match=Spinner(this).apply {
                    adapter=ArrayAdapter(this@MainActivity,android.R.layout.simple_spinner_dropdown_item,listOf("包含","等于"))
                    setSelection(if(item.second=="equals") 1 else 0)
                }
                val holder=RuleRow(value,match,item.third,TextView(this))
                val colorView=colorButton(item.third) { picked -> holder.color=picked }
                val remove=TextView(this).apply {
                    text="×"; textSize=22f; gravity=android.view.Gravity.CENTER; setTextColor(0xFFB3261E.toInt())
                    setOnClickListener { val current=rows.toList(); val pos=current.indexOf(holder); if(pos>=0) { rows.removeAt(pos); refreshRules() } }
                }
                val row=LinearLayout(this).apply {
                    orientation=LinearLayout.HORIZONTAL; gravity=android.view.Gravity.CENTER_VERTICAL
                    addView(value,LinearLayout.LayoutParams(0,dp(46),1f)); addView(match,LinearLayout.LayoutParams(dp(72),dp(46)))
                    addView(colorView,LinearLayout.LayoutParams(dp(82),dp(38)).apply { marginStart=dp(4) })
                    addView(remove,LinearLayout.LayoutParams(dp(34),dp(42)))
                }
                rows.add(holder.copy(colorView=colorView)); list.addView(row)
            }
        }
        val initialCount=prefs.getInt("text_rule_count_$key",0).coerceIn(0,12)
        repeat(initialCount) { index ->
            val value=prefs.getString("text_rule_${index}_value_$key","") ?: ""
            val match=prefs.getString("text_rule_${index}_match_$key","contains") ?: "contains"
            val color=prefs.getInt("text_rule_${index}_color_$key",Color.YELLOW)
            val edit=EditText(this).apply { hint="匹配文本"; setSingleLine(true); textSize=14f; setText(value) }
            val spinner=Spinner(this).apply {
                adapter=ArrayAdapter(this@MainActivity,android.R.layout.simple_spinner_dropdown_item,listOf("包含","等于"))
                setSelection(if(match=="equals") 1 else 0)
            }
            val holder=RuleRow(edit,spinner,color,TextView(this))
            val colorView=colorButton(color) { picked -> holder.color=picked }
            val remove=TextView(this).apply {
                text="×"; textSize=22f; gravity=android.view.Gravity.CENTER; setTextColor(0xFFB3261E.toInt())
                setOnClickListener { val pos=rows.indexOf(holder); if(pos>=0) { rows.removeAt(pos); rebuild() } }
            }
            val row=LinearLayout(this).apply {
                orientation=LinearLayout.HORIZONTAL; gravity=android.view.Gravity.CENTER_VERTICAL
                addView(edit,LinearLayout.LayoutParams(0,dp(46),1f)); addView(spinner,LinearLayout.LayoutParams(dp(72),dp(46)))
                addView(colorView,LinearLayout.LayoutParams(dp(82),dp(38)).apply { marginStart=dp(4) })
                addView(remove,LinearLayout.LayoutParams(dp(34),dp(42)))
            }
            rows.add(holder.copy(colorView=colorView)); list.addView(row)
        }
        fun addNewRule() {
            if(rows.size>=12) { Toast.makeText(this,"最多添加 12 条规则",Toast.LENGTH_SHORT).show(); return }
            val index=rows.size
            val value=EditText(this).apply { hint="匹配文本"; setSingleLine(true); textSize=14f }
            val match=Spinner(this).apply {
                adapter=ArrayAdapter(this@MainActivity,android.R.layout.simple_spinner_dropdown_item,listOf("包含","等于"))
            }
            val holder=RuleRow(value,match,Color.YELLOW,TextView(this))
            val colorView=colorButton(Color.YELLOW) { picked -> holder.color=picked }
            val remove=TextView(this).apply {
                text="×"; textSize=22f; gravity=android.view.Gravity.CENTER; setTextColor(0xFFB3261E.toInt())
                setOnClickListener { val pos=rows.indexOf(holder); if(pos>=0) { rows.removeAt(pos); rebuild() } }
            }
            val row=LinearLayout(this).apply {
                orientation=LinearLayout.HORIZONTAL; gravity=android.view.Gravity.CENTER_VERTICAL
                addView(value,LinearLayout.LayoutParams(0,dp(46),1f)); addView(match,LinearLayout.LayoutParams(dp(72),dp(46)))
                addView(colorView,LinearLayout.LayoutParams(dp(82),dp(38)).apply { marginStart=dp(4) })
                addView(remove,LinearLayout.LayoutParams(dp(34),dp(42)))
            }
            rows.add(holder.copy(colorView=colorView)); list.addView(row)
        }
        fun rebuild() {
            val saved=rows.map { Triple(it.value.text.toString(),it.match.selectedItemPosition,it.color) }
            rows.clear(); list.removeAllViews()
            saved.forEach { item ->
                val value=EditText(this).apply { hint="匹配文本"; setSingleLine(true); textSize=14f; setText(item.first) }
                val match=Spinner(this).apply {
                    adapter=ArrayAdapter(this@MainActivity,android.R.layout.simple_spinner_dropdown_item,listOf("包含","等于"))
                    setSelection(item.second.coerceIn(0,1))
                }
                val holder=RuleRow(value,match,item.third,TextView(this))
                val colorView=colorButton(item.third) { picked -> holder.color=picked }
                val remove=TextView(this).apply {
                    text="×"; textSize=22f; gravity=android.view.Gravity.CENTER; setTextColor(0xFFB3261E.toInt())
                    setOnClickListener { val pos=rows.indexOf(holder); if(pos>=0) { rows.removeAt(pos); rebuild() } }
                }
                val row=LinearLayout(this).apply {
                    orientation=LinearLayout.HORIZONTAL; gravity=android.view.Gravity.CENTER_VERTICAL
                    addView(value,LinearLayout.LayoutParams(0,dp(46),1f)); addView(match,LinearLayout.LayoutParams(dp(72),dp(46)))
                    addView(colorView,LinearLayout.LayoutParams(dp(82),dp(38)).apply { marginStart=dp(4) })
                    addView(remove,LinearLayout.LayoutParams(dp(34),dp(42)))
                }
                rows.add(holder.copy(colorView=colorView)); list.addView(row)
            }
        }
        val add=TextView(this).apply {
            text="+ 添加规则"; textSize=18f; gravity=android.view.Gravity.CENTER
            setTextColor(0xFF1976D2.toInt()); setPadding(0,dp(10),0,dp(10))
            setOnClickListener { addNewRule() }
        }
        list.addView(add,LinearLayout.LayoutParams(-1,dp(48)))
        list.addView(TextView(this).apply {
            text="“包含”按子串匹配，“等于”要求整段文本完全一致（忽略大小写）。从上到下匹配，首条命中规则生效；未命中使用固定颜色。"
            textSize=12f; setTextColor(0xFF59636E.toInt()); setPadding(0,dp(4),0,dp(8))
        })
        android.app.AlertDialog.Builder(this).setTitle(label+" 文本颜色规则")
            .setView(scroll).setNegativeButton("取消",null)
            .setPositiveButton("保存") { _,_ ->
                val valid=rows.filter { it.value.text.toString().isNotBlank() }
                val editor=prefs.edit().putInt("text_rule_count_$key",valid.size)
                valid.forEachIndexed { index,row ->
                    editor.putString("text_rule_${index}_value_$key",row.value.text.toString())
                        .putString("text_rule_${index}_match_$key",if(row.match.selectedItemPosition==1) "equals" else "contains")
                        .putInt("text_rule_${index}_color_$key",row.color)
                }
                editor.apply()
            }.show()
    }

    private fun showRangeStyle(key:String,label:String) {
        val defaults = when (key) {
            "RSRP" -> listOf(-200f to -105f, -105f to -95f, -95f to -80f, -80f to 0f)
            "SINR" -> listOf(-30f to 0f, 0f to 20f, 20f to 60f)
            "RSRQ" -> listOf(-30f to -15f, -15f to -10f, -10f to 0f)
            "PCI" -> listOf(0f to 336f, 336f to 672f, 672f to 1008f)
            "FREQ" -> listOf(0f to 1000000f, 1000000f to 2000000f, 2000000f to 4000000f)
            "RATE" -> listOf(0f to 10f, 10f to 100f, 100f to 10000f)
            else -> listOf(-200f to -100f, -100f to -80f, -80f to 0f)
        }
        val countKey = "range_count_" + key
        val initialCount = prefs.getInt(countKey, if (key == "RSRP") 4 else 3).coerceIn(1, 12)
        data class RangeRow(val low: EditText, val high: EditText, var color: Int, val colorView: TextView)
        val rows = mutableListOf<RangeRow>()
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(this).apply {
            addView(list)
            isFillViewport = true
        }
        fun number(default: Float) = EditText(this).apply {
            inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_SIGNED or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
            setSingleLine(true)
            setText(if (default % 1f == 0f) default.toInt().toString() else default.toString())
            textSize = 14f
            gravity = android.view.Gravity.CENTER
            setPadding(dp(2), 0, dp(2), 0)
        }
        fun addRangeRow(index: Int) {
            val fallback = defaults.getOrElse(index) { defaults.last() }
            val legacyLowKey = if (index == 0) "range1_low_$key" else "range2_low_$key"
            val legacyHighKey = if (index == 0) "range1_high_$key" else "range2_high_$key"
            val lowDefault = prefs.getFloat("range_${index}_low_$key",
                if (index <= 1 && prefs.contains(legacyLowKey)) prefs.getFloat(legacyLowKey, fallback.first) else fallback.first)
            val highDefault = prefs.getFloat("range_${index}_high_$key",
                if (index <= 1 && prefs.contains(legacyHighKey)) prefs.getFloat(legacyHighKey, fallback.second) else fallback.second)
            val defaultColor = when (index) {
                0 -> if (key == "RSRP") Color.rgb(255, 80, 80) else prefs.getInt("range1_color_$key", Color.GREEN)
                1 -> if (key == "RSRP") Color.rgb(255, 210, 60) else prefs.getInt("range2_color_$key", Color.YELLOW)
                2 -> if (key == "RSRP") Color.rgb(70, 160, 255) else Color.rgb(70, 160, 255)
                else -> if (key == "RSRP") Color.rgb(50, 220, 120) else Color.rgb(70, 160, 255)
            }
            val low = number(lowDefault)
            val high = number(highDefault)
            val color = TextView(this).apply {
                text = String.format("#%06X", 0xFFFFFF and defaultColor)
                textSize = 11f
                gravity = android.view.Gravity.CENTER
                setPadding(dp(5), dp(7), dp(5), dp(7))
                setTextColor(if (Color.luminance(defaultColor) < 0.45f) Color.WHITE else Color.BLACK)
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(defaultColor); cornerRadius = dp(5).toFloat(); setStroke(dp(1), 0xFF9AA4AE.toInt())
                }
            }
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                setPadding(0, dp(3), 0, dp(3))
            }
            low.layoutParams = LinearLayout.LayoutParams(dp(66), dp(42))
            high.layoutParams = LinearLayout.LayoutParams(dp(66), dp(42))
            row.addView(low)
            row.addView(TextView(this).apply {
                text = " <  $label < "
                textSize = 12f
                gravity = android.view.Gravity.CENTER
                setTextColor(0xFF34404C.toInt())
            }, LinearLayout.LayoutParams(0, dp(42), 1f))
            row.addView(high)
            row.addView(color, LinearLayout.LayoutParams(dp(82), dp(38)).apply { marginStart = dp(6) })
            color.setOnClickListener {
                showColorPalette(rows.getOrNull(index)?.color ?: defaultColor) { picked ->
                    val target = rows.getOrNull(index) ?: return@showColorPalette
                    target.color = picked
                    target.colorView.text = String.format("#%06X", 0xFFFFFF and picked)
                    target.colorView.setTextColor(if (Color.luminance(picked) < 0.45f) Color.WHITE else Color.BLACK)
                    target.colorView.background = android.graphics.drawable.GradientDrawable().apply {
                        setColor(picked); cornerRadius = dp(5).toFloat(); setStroke(dp(1), 0xFF9AA4AE.toInt())
                    }
                }
            }
            rows.add(RangeRow(low, high, defaultColor, color))
            list.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }
        repeat(initialCount) { addRangeRow(it) }
        val add = TextView(this).apply {
            text = "+ 添加范围"
            textSize = 20f
            gravity = android.view.Gravity.CENTER
            setTextColor(0xFF1976D2.toInt())
            setPadding(0, dp(10), 0, dp(10))
            setOnClickListener {
                if (rows.size >= 12) {
                    Toast.makeText(this@MainActivity, "最多添加 12 条范围", Toast.LENGTH_SHORT).show()
                } else {
                    addRangeRow(rows.size)
                }
            }
        }
        list.addView(add, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(48)))
        list.addView(TextView(this).apply {
            text = "每行：下限 < 字段值 < 上限；颜色按钮可自定义。范围不能交叉或重叠，范围外使用固定颜色。"
            textSize = 12f
            setTextColor(0xFF59636E.toInt())
            setPadding(0, dp(4), 0, dp(8))
        })
        android.app.AlertDialog.Builder(this).setTitle(label + " 动态颜色范围")
            .setView(scroll)
            .setNegativeButton("取消", null)
            .setPositiveButton("保存") { _, _ ->
                val parsed = rows.map { row -> row.low.text.toString().toFloatOrNull() to row.high.text.toString().toFloatOrNull() }
                val invalid = parsed.any { it.first == null || it.second == null || it.first!! >= it.second!! } ||
                    parsed.zipWithNext().any { (a, b) -> a.second!! > b.first!! }
                if (invalid) {
                    Toast.makeText(this, "范围无效：每行下限必须小于上限，且各行按从小到大排列、不能重叠", Toast.LENGTH_LONG).show()
                    return@setPositiveButton
                }
                val editor = prefs.edit().putInt(countKey, rows.size)
                rows.forEachIndexed { index, row ->
                    editor.putFloat("range_${index}_low_$key", parsed[index].first!!)
                        .putFloat("range_${index}_high_$key", parsed[index].second!!)
                        .putInt("range_${index}_color_$key", row.color)
                }
                // Keep legacy keys in sync for compatibility with older app versions.
                if (rows.isNotEmpty()) editor.putFloat("range1_low_$key", parsed[0].first!!)
                    .putFloat("range1_high_$key", parsed[0].second!!)
                    .putInt("range1_color_$key", rows[0].color)
                if (rows.size > 1) editor.putFloat("range2_low_$key", parsed[1].first!!)
                    .putFloat("range2_high_$key", parsed[1].second!!)
                    .putInt("range2_color_$key", rows[1].color)
                editor.apply()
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
                    if(from) {
                        val editor=prefs.edit().putInt(key,value)
                        if(key=="font_size") listOf("RAT","RSRP","SINR","PCI","FREQ","RSRQ","RATE").forEach { editor.remove("size_"+it) }
                        editor.apply()
                    }
                }
                override fun onStartTrackingTouch(s:SeekBar?) {}
                override fun onStopTrackingTouch(s:SeekBar?) {}
            })
        }
        title.text="$label：${format(seek.progress+min)}"
        box.addView(title); box.addView(seek); parent.addView(box)
    }

    private fun screenWidthDp() = (resources.displayMetrics.widthPixels / resources.displayMetrics.density).toInt().coerceAtLeast(120)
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