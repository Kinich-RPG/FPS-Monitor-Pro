package com.kinich.legionoverlay

import android.app.Activity
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.provider.Settings
import android.net.Uri
import android.view.ViewGroup
import android.widget.*
import android.text.InputType
import android.content.pm.PackageManager
import rikka.shizuku.Shizuku

class MainActivity : Activity() {
    private val prefs by lazy { getSharedPreferences("hud_settings", MODE_PRIVATE) }
    private val green = Color.rgb(140, 255, 70)
    private val dark = Color.rgb(16, 18, 17)
    private val metrics = listOf(
        "fps" to "FPS", "avg" to "AVG FPS", "low1" to "LOW 1%",
        "cpu" to "CPU USAGE", "gpu" to "GPU USAGE", "ram" to "RAM USAGE",
        "cpu_temp" to "CPU TEMP", "gpu_temp" to "GPU TEMP",
        "battery_temp" to "BAT TEMP"
    )
    private val fonts = listOf("Default", "Monospace", "Sans Serif", "Serif")
    private var shizukuStatusView: TextView? = null
    private val shizukuPermissionListener = Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
        if (requestCode == 4101) {
            runOnUiThread {
                refreshShizukuStatus()
                Toast.makeText(
                    this,
                    if (grantResult == PackageManager.PERMISSION_GRANTED) "Shizuku permission granted" else "Shizuku permission denied",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = dark
        window.navigationBarColor = dark

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(22, 24, 22, 24)
            setBackgroundColor(dark)
        }
        content.addView(label("FPS MONITOR PRO", 22f, green))
        content.addView(label("CUSTOMIZABLE GAMING HUD", 11f, Color.LTGRAY))

        content.addView(section("SHIZUKU / ADB SHELL DIAGNOSTICS"))
        shizukuStatusView = label("Checking Shizuku service...", 12f, Color.LTGRAY).apply {
            // Make the status panel itself tappable; previously it was a plain TextView.
            isClickable = true
            isFocusable = true
            setOnClickListener {
                refreshShizukuStatus(showFeedback = true)
            }
            contentDescription = "Tap to check Shizuku connection status"
        }
        content.addView(shizukuStatusView)
        content.addView(makeButton("CHECK SHIZUKU STATUS") {
            refreshShizukuStatus(showFeedback = true)
        })
        content.addView(makeButton("GRANT SHIZUKU PERMISSION") {
            requestShizukuPermission()
        })
        content.addView(label(
            "This build expects Wireless Debugging mode (ADB Shell UID 2000). It does not assume Root access. Sensor access is tested separately; unsupported values remain N/A.",
            10f, Color.LTGRAY
        ))

        content.addView(section("OVERLAY CONTROL"))
        val masterOverlay = CheckBox(this).apply {
            text = "ENABLE ALL OVERLAY"
            textSize = 15f
            setTextColor(Color.WHITE)
            buttonTintList = ColorStateList.valueOf(green)
            isChecked = prefs.getBoolean("overlay_enabled", false)
        }
        content.addView(masterOverlay)
        masterOverlay.setOnCheckedChangeListener { _, enabled ->
            prefs.edit().putBoolean("overlay_enabled", enabled).apply()
            if (enabled) {
                if (Settings.canDrawOverlays(this)) startHudService()
                else {
                    masterOverlay.isChecked = false
                    prefs.edit().putBoolean("overlay_enabled", false).apply()
                    startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                    Toast.makeText(this, "Grant overlay permission, then enable HUD again.", Toast.LENGTH_LONG).show()
                }
            } else stopService(Intent(this, OverlayService::class.java))
        }

        content.addView(section("OVERLAY HEADER"))
        val showOverlayName = makeCheck("Show Overlay Name", "show_overlay_name", true)
        content.addView(showOverlayName)
        val overlayNameInput = makeEditText(prefs.getString("hud_name", "FPS Monitor Pro") ?: "FPS Monitor Pro", "Enter overlay name")
        content.addView(overlayNameInput, matchWrap())

        val showDeviceName = makeCheck("Show Device Name", "show_device_name", true)
        content.addView(showDeviceName)
        val deviceNameInput = makeEditText(prefs.getString("device_name", "Lenovo Legion Y700 Gen 3") ?: "Lenovo Legion Y700 Gen 3", "Enter device name")
        content.addView(deviceNameInput, matchWrap())

        content.addView(section("CUSTOM METRIC NAMES"))
        val metricNameInputs = linkedMapOf<String, EditText>()
        val metricLabelColorInputs = linkedMapOf<String, EditText>()
        val metricValueColorInputs = linkedMapOf<String, EditText>()
        metrics.forEach { (key, defaultLabel) ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, 5, 0, 5)
            }
            val enabled = CheckBox(this).apply {
                text = "Show $defaultLabel"
                textSize = 13f
                setTextColor(Color.WHITE)
                buttonTintList = ColorStateList.valueOf(green)
                isChecked = prefs.getBoolean(key, true)
                setOnCheckedChangeListener { _, checked -> prefs.edit().putBoolean(key, checked).apply() }
            }
            val name = makeEditText(
                prefs.getString("metric_label_$key", defaultLabel) ?: defaultLabel,
                "Custom label for $defaultLabel"
            )
            metricNameInputs[key] = name
            val labelColor = makeEditText(
                prefs.getString("metric_label_color_$key", "#8CFF46") ?: "#8CFF46",
                "Label color HEX (e.g. #8CFF46)"
            )
            val valueColor = makeEditText(
                prefs.getString("metric_value_color_$key", "#FFFFFF") ?: "#FFFFFF",
                "Value color HEX (e.g. #FFFFFF)"
            )
            metricLabelColorInputs[key] = labelColor
            metricValueColorInputs[key] = valueColor
            row.addView(enabled)
            row.addView(name)
            row.addView(labelColor)
            row.addView(makeButton("PICK LABEL COLOR") {
                showColorPicker(labelColor.text.toString()) { selected -> labelColor.setText(selected) }
            })
            row.addView(valueColor)
            row.addView(makeButton("PICK VALUE COLOR") {
                showColorPicker(valueColor.text.toString()) { selected -> valueColor.setText(selected) }
            })
            content.addView(row, matchWrap())
        }

        content.addView(section("CUSTOM COLOR FORMAT"))
        val colorFormats = listOf("HEX", "RGB", "HSL")
        val colorFormatSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, colorFormats)
            setSelection(colorFormats.indexOf(prefs.getString("hud_color_format", "HEX")).coerceAtLeast(0))
        }
        content.addView(colorFormatSpinner, matchWrap())

        content.addView(section("CUSTOM ACCENT COLOR"))
        val colorInput = makeEditText(
            prefs.getString("hud_color_input", prefs.getString("hud_color", "#8CFF46")) ?: "#8CFF46",
            "#8CFF46"
        )
        fun updateColorHint() {
            colorInput.hint = when (colorFormatSpinner.selectedItem?.toString()) {
                "RGB" -> "rgb(140, 255, 70)"
                "HSL" -> "hsl(96, 100%, 64%)"
                else -> "#8CFF46"
            }
        }
        colorFormatSpinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: android.view.View?, position: Int, id: Long) = updateColorHint()
        }
        updateColorHint()
        content.addView(colorInput, matchWrap())
        content.addView(makeButton("PICK ACCENT COLOR") {
            showColorPicker(colorInput.text.toString()) { selected -> colorInput.setText(selected) }
        })
        content.addView(label("HEX: #8CFF46  •  RGB: rgb(140, 255, 70)  •  HSL: hsl(96, 100%, 64%)", 10f, Color.LTGRAY))

        content.addView(section("CUSTOM FONT"))
        val fontSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, fonts)
            setSelection(fonts.indexOf(prefs.getString("hud_font", "Monospace")).coerceAtLeast(0))
        }
        content.addView(fontSpinner, matchWrap())

        content.addView(section("OVERLAY SIZE"))
        val scaleLabel = label("Size: ${prefs.getInt("hud_scale", 100)}%", 12f, green)
        content.addView(scaleLabel)
        val scale = SeekBar(this).apply {
            max = 80
            progress = (prefs.getInt("hud_scale", 100) - 70).coerceIn(0, 80)
            progressTintList = ColorStateList.valueOf(green)
            thumbTintList = ColorStateList.valueOf(green)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    scaleLabel.text = "Size: ${progress + 70}%"
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        }
        content.addView(scale, matchWrap())

        content.addView(label(
            "Unsupported FPS and device-specific CPU/GPU telemetry show N/A until a compatible data source is connected.",
            11f, Color.LTGRAY
        ).apply { setPadding(0, 18, 0, 12) })

        content.addView(makeButton("SAVE CUSTOMIZATION") {
            val format = colorFormatSpinner.selectedItem.toString()
            val raw = colorInput.text.toString().trim()
            val parsed = parseCustomColor(format, raw)
            if (parsed == null) {
                val example = when (format) {
                    "RGB" -> "rgb(140, 255, 70)"
                    "HSL" -> "hsl(96, 100%, 64%)"
                    else -> "#8CFF46"
                }
                Toast.makeText(this, "Invalid $format color. Example: $example", Toast.LENGTH_LONG).show()
            } else {
                val editor = prefs.edit()
                    .putString("hud_name", overlayNameInput.text.toString().trim().ifBlank { "FPS Monitor Pro" })
                    .putString("device_name", deviceNameInput.text.toString().trim().ifBlank { "Android Device" })
                    .putString("hud_color", String.format("#%06X", 0xFFFFFF and parsed))
                    .putString("hud_color_input", raw)
                    .putString("hud_color_format", format)
                    .putString("hud_font", fontSpinner.selectedItem.toString())
                    .putInt("hud_scale", scale.progress + 70)
                val invalidMetric = metrics.firstOrNull { (key, _) ->
                    parseCustomColor("HEX", metricLabelColorInputs[key]?.text?.toString()?.trim().orEmpty()) == null ||
                    parseCustomColor("HEX", metricValueColorInputs[key]?.text?.toString()?.trim().orEmpty()) == null
                }
                if (invalidMetric != null) {
                    Toast.makeText(this, "Invalid label/value color for ${invalidMetric.second}. Use HEX, e.g. #FFFFFF", Toast.LENGTH_LONG).show()
                    return@makeButton
                }
                metrics.forEach { (key, defaultLabel) ->
                    editor.putString("metric_label_$key", metricNameInputs[key]?.text?.toString()?.trim().orEmpty().ifBlank { defaultLabel })
                    val labelColor = parseCustomColor("HEX", metricLabelColorInputs[key]?.text?.toString()?.trim().orEmpty())!!
                    val valueColor = parseCustomColor("HEX", metricValueColorInputs[key]?.text?.toString()?.trim().orEmpty())!!
                    editor.putString("metric_label_color_$key", String.format("#%06X", 0xFFFFFF and labelColor))
                    editor.putString("metric_value_color_$key", String.format("#%06X", 0xFFFFFF and valueColor))
                }
                editor.apply()
                Toast.makeText(this, "Saved. Restart HUD to apply changes.", Toast.LENGTH_SHORT).show()
            }
        })
        content.addView(makeButton("GRANT OVERLAY PERMISSION") {
            if (!Settings.canDrawOverlays(this)) {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            }
        })
        content.addView(makeButton("RESTART OVERLAY") {
            if (!Settings.canDrawOverlays(this)) {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            } else {
                prefs.edit().putBoolean("overlay_enabled", true).apply()
                masterOverlay.isChecked = true
                startHudService()
            }
        })
        content.addView(makeButton("HIDE ALL OVERLAY") {
            prefs.edit().putBoolean("overlay_enabled", false).apply()
            masterOverlay.isChecked = false
            stopService(Intent(this, OverlayService::class.java))
        })

        Shizuku.addRequestPermissionResultListener(shizukuPermissionListener)
        setContentView(ScrollView(this).apply { addView(content) })
        refreshShizukuStatus()
    }

    override fun onResume() {
        super.onResume()
        refreshShizukuStatus()
    }

    override fun onDestroy() {
        Shizuku.removeRequestPermissionResultListener(shizukuPermissionListener)
        super.onDestroy()
    }

    private fun requestShizukuPermission() {
        try {
            if (!Shizuku.pingBinder()) {
                shizukuStatusView?.text = "Shizuku service not running. Start Shizuku using Wireless Debugging."
                return
            }
            if (Shizuku.isPreV11()) {
                shizukuStatusView?.text = "Unsupported Shizuku version. Update Shizuku to v11 or newer."
                return
            }
            if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                refreshShizukuStatus()
                Toast.makeText(this, "Shizuku permission already granted", Toast.LENGTH_SHORT).show()
            } else {
                Shizuku.requestPermission(4101)
            }
        } catch (e: Exception) {
            shizukuStatusView?.text = "Shizuku error: ${e.javaClass.simpleName}"
        }
    }

    private fun refreshShizukuStatus(showFeedback: Boolean = false) {
        val view = shizukuStatusView ?: return
        try {
            if (!Shizuku.pingBinder()) {
                view.text = "Service: Not connected\\nMode: Unknown\\nPermission: Not available\\nTap to check again"
                if (showFeedback) {
                    Toast.makeText(this, "Shizuku is not running. Start it from the Shizuku app first.", Toast.LENGTH_LONG).show()
                }
                return
            }
            val uid = Shizuku.getUid()
            val mode = when (uid) {
                2000 -> "ADB Shell (Wireless Debugging)"
                0 -> "Root (not expected for this setup)"
                else -> "Unknown UID ($uid)"
            }
            val permission = if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) "Granted" else "Not granted"
            view.text = "Service: Connected\\nUID: $uid\\nMode: $mode\\nApp permission: $permission\\nTap to refresh"
            if (showFeedback) {
                Toast.makeText(this, "Shizuku status refreshed: $mode / Permission $permission", Toast.LENGTH_SHORT).show()
            }
        } catch (e: Exception) {
            view.text = "Service: Error\\n${e.javaClass.simpleName}: ${e.message ?: "Unknown error"}\\nTap to retry"
            if (showFeedback) {
                Toast.makeText(this, "Shizuku check failed: ${e.javaClass.simpleName}", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun startHudService() {
        stopService(Intent(this, OverlayService::class.java))
        if (android.os.Build.VERSION.SDK_INT >= 26) startForegroundService(Intent(this, OverlayService::class.java))
        else startService(Intent(this, OverlayService::class.java))
    }

    private fun makeCheck(title: String, key: String, default: Boolean) = CheckBox(this).apply {
        text = title
        textSize = 14f
        setTextColor(Color.WHITE)
        buttonTintList = ColorStateList.valueOf(green)
        isChecked = prefs.getBoolean(key, default)
        setOnCheckedChangeListener { _, checked -> prefs.edit().putBoolean(key, checked).apply() }
    }

    private fun makeEditText(value: String, hintText: String) = EditText(this).apply {
        setText(value)
        hint = hintText
        setTextColor(Color.WHITE)
        setHintTextColor(Color.GRAY)
        setSingleLine(true)
        textSize = 13f
        inputType = InputType.TYPE_CLASS_TEXT
        setPadding(12, 8, 12, 8)
        setBackgroundColor(Color.rgb(35, 40, 36))
    }

    private fun showColorPicker(initialColor: String, onSelected: (String) -> Unit) {
        val initial = runCatching { Color.parseColor(initialColor.trim()) }.getOrDefault(Color.WHITE)
        val red = SeekBar(this).apply { max = 255; progress = Color.red(initial) }
        val greenBar = SeekBar(this).apply { max = 255; progress = Color.green(initial) }
        val blue = SeekBar(this).apply { max = 255; progress = Color.blue(initial) }
        val preview = TextView(this).apply {
            text = String.format("#%06X", 0xFFFFFF and initial)
            textSize = 18f
            setTextColor(Color.WHITE)
            gravity = android.view.Gravity.CENTER
            setPadding(12, 18, 12, 18)
            setBackgroundColor(initial)
        }
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 12, 24, 4)
            addView(preview, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ))
            addView(label("Red", 12f, Color.WHITE))
            addView(red)
            addView(label("Green", 12f, Color.WHITE))
            addView(greenBar)
            addView(label("Blue", 12f, Color.WHITE))
            addView(blue)
        }
        fun updatePreview() {
            val color = Color.rgb(red.progress, greenBar.progress, blue.progress)
            preview.text = String.format("#%06X", 0xFFFFFF and color)
            preview.setBackgroundColor(color)
        }
        val listener = object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) = updatePreview()
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        }
        red.setOnSeekBarChangeListener(listener)
        greenBar.setOnSeekBarChangeListener(listener)
        blue.setOnSeekBarChangeListener(listener)
        android.app.AlertDialog.Builder(this)
            .setTitle("Choose custom color")
            .setView(panel)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Apply") { _, _ ->
                onSelected(String.format("#%06X", 0xFFFFFF and Color.rgb(red.progress, greenBar.progress, blue.progress)))
            }
            .show()
    }

    private fun parseCustomColor(format: String, input: String): Int? {
        return try {
        when (format) {
            "HEX" -> Color.parseColor(input)
            "RGB" -> {
                val v = Regex("""^\s*rgb\s*\(\s*(\d{1,3})\s*,\s*(\d{1,3})\s*,\s*(\d{1,3})\s*\)\s*$""", RegexOption.IGNORE_CASE)
                    .matchEntire(input)?.groupValues?.drop(1)?.map { it.toInt() } ?: return null
                if (v.any { it !in 0..255 }) return null
                Color.rgb(v[0], v[1], v[2])
            }
            "HSL" -> {
                val m = Regex("""^\s*hsl\s*\(\s*(-?\d+(?:\.\d+)?)\s*,\s*(\d+(?:\.\d+)?)%\s*,\s*(\d+(?:\.\d+)?)%\s*\)\s*$""", RegexOption.IGNORE_CASE)
                    .matchEntire(input) ?: return null
                val h = ((m.groupValues[1].toFloat() % 360f) + 360f) % 360f
                val sat = m.groupValues[2].toFloat() / 100f
                val light = m.groupValues[3].toFloat() / 100f
                if (sat !in 0f..1f || light !in 0f..1f) return null
                val c = (1f - kotlin.math.abs(2f * light - 1f)) * sat
                val x = c * (1f - kotlin.math.abs((h / 60f) % 2f - 1f))
                val mm = light - c / 2f
                val (r, g, b) = when {
                    h < 60f -> Triple(c, x, 0f); h < 120f -> Triple(x, c, 0f)
                    h < 180f -> Triple(0f, c, x); h < 240f -> Triple(0f, x, c)
                    h < 300f -> Triple(x, 0f, c); else -> Triple(c, 0f, x)
                }
                Color.rgb(((r+mm)*255).toInt().coerceIn(0,255), ((g+mm)*255).toInt().coerceIn(0,255), ((b+mm)*255).toInt().coerceIn(0,255))
            }
            else -> null
        }
        } catch (_: Exception) { null }
    }

    private fun label(textValue: String, size: Float, color: Int) = TextView(this).apply {
        text = textValue; textSize = size; setTextColor(color); setPadding(0, 6, 0, 6)
    }
    private fun section(textValue: String) = label(textValue, 12f, green).apply { setPadding(0, 20, 0, 7) }
    private fun matchWrap() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    private fun makeButton(title: String, action: () -> Unit) = Button(this).apply {
        text = title; isAllCaps = false; setTextColor(Color.BLACK); setBackgroundColor(green)
        setOnClickListener { action() }
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = 12 }
    }
}
