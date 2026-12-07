package com.kinich.legionoverlay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.IntentFilter
import android.content.ComponentName
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.os.BatteryManager
import android.os.IBinder
import rikka.shizuku.Shizuku
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class OverlayService : Service() {
    private var windowManager: WindowManager? = null
    private var hud: LinearLayout? = null
    private val valueViews = mutableMapOf<String, TextView>()
    private val handler = Handler(Looper.getMainLooper())
    private var previousCpu: Pair<Long, Long>? = null
    @Volatile private var telemetryRemote: ITelemetryService? = null
    @Volatile private var remoteValues: Map<String, String> = emptyMap()
    private var telemetryBound = false
    // Run Shizuku Binder calls off the main thread and prevent overlapping polls.
    private val telemetryExecutor = Executors.newSingleThreadExecutor()
    private val telemetryRequestInFlight = AtomicBoolean(false)
    private val telemetryArgs by lazy {
        Shizuku.UserServiceArgs(ComponentName(packageName, TelemetryUserService::class.java.name))
            .daemon(false).tag("fps-monitor-telemetry").version(2).processNameSuffix("telemetry").debuggable(false)
    }
    private val telemetryConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            telemetryRemote = ITelemetryService.Stub.asInterface(service)
            requestRemoteTelemetry()
        }
        override fun onServiceDisconnected(name: ComponentName?) {
            telemetryRemote = null
            remoteValues = emptyMap()
            telemetryBound = false
        }
    }

    private val metricDefaults = listOf(
        "fps" to "FPS", "avg" to "AVG FPS", "low1" to "LOW 1%",
        "cpu" to "CPU USAGE", "gpu" to "GPU USAGE", "ram" to "RAM USAGE",
        "cpu_temp" to "CPU TEMP", "gpu_temp" to "GPU TEMP", "battery_temp" to "BAT TEMP"
    )

    private val refreshTask = object : Runnable {
        override fun run() {
            if (hud == null) return
            refreshMetricValues()
            requestRemoteTelemetry()
            val interval = getSharedPreferences("hud_settings", MODE_PRIVATE)
                .getInt("refresh_interval", 1000).coerceIn(500, 5000)
            handler.postDelayed(this, interval.toLong())
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        startForeground(7, buildNotification())
        if (Settings.canDrawOverlays(this) &&
            getSharedPreferences("hud_settings", MODE_PRIVATE).getBoolean("overlay_enabled", false)) {
            showHud()
            bindTelemetryIfAllowed()
            handler.post(refreshTask)
        } else stopSelf()
    }

    private fun bindTelemetryIfAllowed() {
        try {
            if (Shizuku.pingBinder() &&
                Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED &&
                !telemetryBound
            ) {
                Shizuku.bindUserService(telemetryArgs, telemetryConnection)
                telemetryBound = true
            }
        } catch (_: Exception) {
            telemetryBound = false
            remoteValues = emptyMap()
        }
    }

    private fun requestRemoteTelemetry() {
        bindTelemetryIfAllowed()
        val remote = telemetryRemote ?: return
        if (!telemetryRequestInFlight.compareAndSet(false, true)) return

        telemetryExecutor.execute {
            try {
                val raw = runCatching { remote.readTelemetry() }.getOrDefault("")
                val parsed = raw.split(";").mapNotNull { item ->
                    val index = item.indexOf('=')
                    if (index <= 0) null
                    else item.substring(0, index).trim() to item.substring(index + 1).trim()
                }.toMap()

                if (parsed.isNotEmpty()) {
                    remoteValues = parsed
                    handler.post {
                        if (hud != null) refreshMetricValues()
                    }
                }
            } finally {
                telemetryRequestInFlight.set(false)
            }
        }
    }

    private fun ramUsage(): String = try {
        val manager = getSystemService(ACTIVITY_SERVICE) as android.app.ActivityManager
        val info = android.app.ActivityManager.MemoryInfo()
        manager.getMemoryInfo(info)
        val usedBytes = (info.totalMem - info.availMem).coerceAtLeast(0L)
        String.format(Locale.US, "%.0f MB", usedBytes / (1024.0 * 1024.0))
    } catch (_: Exception) { "N/A" }

    private fun batteryTemperature(): String = try {
        val intent = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val value = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1) ?: -1
        if (value > 0) String.format(Locale.US, "%.1f°C", value / 10.0) else "N/A"
    } catch (_: Exception) { "N/A" }

    // System-wide CPU utilization from Linux aggregate counters. No privileged access is required on many Android builds.
    private fun cpuUsage(): String { return try {
        val fields = File("/proc/stat").bufferedReader().use { it.readLine() }
            .trim().split(Regex("\\s+"))
        if (fields.firstOrNull() != "cpu" || fields.size < 5) return "N/A"
        val values = fields.drop(1).map { it.toLong() }
        val idle = values[3] + (values.getOrNull(4) ?: 0L)
        val total = values.sum()
        val old = previousCpu
        previousCpu = total to idle
        if (old == null) "N/A" else {
            val totalDelta = total - old.first
            val idleDelta = idle - old.second
            if (totalDelta <= 0) "N/A" else String.format(Locale.US, "%.0f%%", (100.0 * (totalDelta - idleDelta) / totalDelta).coerceIn(0.0, 100.0))
        }
    } catch (_: Exception) { "N/A" } }

    // Android thermal-zone sysfs is device/permission dependent. Only report a value when a zone can be read.
    private fun thermalTemperature(kind: String): String { return try {
        val root = File("/sys/class/thermal")
        val zones = root.listFiles { file -> file.isDirectory && file.name.startsWith("thermal_zone") } ?: return "N/A"
        val matches = zones.mapNotNull { zone ->
            val type = runCatching { File(zone, "type").readText().trim().lowercase(Locale.US) }.getOrNull() ?: ""
            val isMatch = when (kind) {
                "cpu" -> type.contains("cpu") || type.contains("cluster") || type.contains("soc") || type.contains("ap")
                "gpu" -> type.contains("gpu") || type.contains("kgsl")
                else -> false
            }
            if (!isMatch) null else {
                val raw = runCatching { File(zone, "temp").readText().trim().toLong() }.getOrNull()
                raw?.let { if (it > 1000) it / 1000.0 else it.toDouble() }
            }
        }
        val valid = matches.filter { it in 1.0..150.0 }
        if (valid.isEmpty()) "N/A" else String.format(Locale.US, "%.1f°C", valid.maxOrNull()!!)
    } catch (_: Exception) { "N/A" } }

    private fun refreshMetricValues() {
        val values = mapOf(
            "fps" to (remoteValues["fps"] ?: "N/A"),
            "avg" to (remoteValues["avg"] ?: "N/A"),
            "low1" to (remoteValues["low1"] ?: "N/A"),
            "cpu" to (remoteValues["cpu"] ?: cpuUsage()), "gpu" to (remoteValues["gpu"] ?: "N/A"), "ram" to ramUsage(),
            "cpu_temp" to (remoteValues["cpu_temp"] ?: thermalTemperature("cpu")), "gpu_temp" to (remoteValues["gpu_temp"] ?: thermalTemperature("gpu")),
            "battery_temp" to batteryTemperature()
        )
        values.forEach { (key, value) -> valueViews[key]?.let { view ->
            val label = getSharedPreferences("hud_settings", MODE_PRIVATE)
                .getString("metric_label_$key", metricDefaults.first { it.first == key }.second)
                ?.trim()?.ifEmpty { metricDefaults.first { it.first == key }.second }
                ?: metricDefaults.first { it.first == key }.second
            val raw = "$label    $value"
            val labelColor = try { Color.parseColor(getSharedPreferences("hud_settings", MODE_PRIVATE).getString("metric_label_color_$key", "#8CFF46")) } catch (_: Exception) { Color.rgb(140,255,70) }
            val valueColor = try { Color.parseColor(getSharedPreferences("hud_settings", MODE_PRIVATE).getString("metric_value_color_$key", "#FFFFFF")) } catch (_: Exception) { Color.WHITE }
            view.text = android.text.SpannableString(raw).apply {
                setSpan(android.text.style.ForegroundColorSpan(labelColor), 0, label.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                setSpan(android.text.style.ForegroundColorSpan(valueColor), label.length, length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        } }
    }

    private fun showHud() {
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        val prefs = getSharedPreferences("hud_settings", MODE_PRIVATE)
        val accent = try { Color.parseColor(prefs.getString("hud_color", "#8CFF46")) }
                     catch (_: Exception) { Color.rgb(140, 255, 70) }
        val scale = prefs.getInt("hud_scale", 100).coerceIn(70, 150) / 100f
        val font = when (prefs.getString("hud_font", "Monospace")) {
            "Monospace" -> Typeface.MONOSPACE
            "Sans Serif" -> Typeface.SANS_SERIF
            "Serif" -> Typeface.SERIF
            else -> Typeface.DEFAULT
        }
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((13 * scale).toInt(), (10 * scale).toInt(), (13 * scale).toInt(), (10 * scale).toInt())
            setBackgroundColor(Color.argb(235, 17, 21, 18))
        }
        if (prefs.getBoolean("show_overlay_name", true)) {
            val name = prefs.getString("hud_name", "FPS Monitor Pro") ?: "FPS Monitor Pro"
            panel.addView(makeText(name, 11f * scale, accent, font, 5))
        }
        if (prefs.getBoolean("show_device_name", true)) {
            val name = prefs.getString("device_name", "Android Device") ?: "Android Device"
            panel.addView(makeText(name, 10f * scale, Color.LTGRAY, font, 7))
        }
        valueViews.clear()
        metricDefaults.forEach { (key, defaultLabel) ->
            if (prefs.getBoolean(key, true)) {
                val label = prefs.getString("metric_label_$key", defaultLabel)?.trim()?.ifEmpty { defaultLabel } ?: defaultLabel
                val labelColor = try { Color.parseColor(prefs.getString("metric_label_color_$key", "#8CFF46")) } catch (_: Exception) { Color.rgb(140,255,70) }
                val valueColor = try { Color.parseColor(prefs.getString("metric_value_color_$key", "#FFFFFF")) } catch (_: Exception) { Color.WHITE }
                val line = TextView(this).apply {
                    text = "$label    N/A"
                    textSize = 13f * scale
                    typeface = font
                    setPadding(0, 2, 0, 2)
                    setTextColor(valueColor)
                    val spannable = android.text.SpannableString(text)
                    spannable.setSpan(android.text.style.ForegroundColorSpan(labelColor), 0, label.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    text = spannable
                }
                valueViews[key] = line
                panel.addView(line)
            }
        }
        val type = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.END; x = 18; y = 80 }
        panel.setOnTouchListener(DragTouchListener(params))
        hud = panel
        windowManager?.addView(panel, params)
        refreshMetricValues()
    }

    private fun makeText(value: CharSequence, size: Float, color: Int, font: Typeface, bottom: Int) = TextView(this).apply {
        text = value; textSize = size.coerceAtLeast(7f); setTextColor(color); typeface = font; setPadding(0, 2, 0, bottom)
    }

    private inner class DragTouchListener(private val params: WindowManager.LayoutParams) : View.OnTouchListener {
        private var startX = 0; private var startY = 0; private var touchX = 0f; private var touchY = 0f
        override fun onTouch(view: View, event: MotionEvent): Boolean {
            when (event.action) {
                MotionEvent.ACTION_DOWN -> { startX = params.x; startY = params.y; touchX = event.rawX; touchY = event.rawY; return true }
                MotionEvent.ACTION_MOVE -> { params.x = startX - (event.rawX - touchX).toInt(); params.y = startY + (event.rawY - touchY).toInt(); windowManager?.updateViewLayout(view, params); return true }
            }
            return false
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel("fps_monitor_hud", "FPS Monitor Pro HUD", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }
    private fun buildNotification(): Notification {
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, "fps_monitor_hud") else Notification.Builder(this)
        return builder.setContentTitle("FPS Monitor Pro").setContentText("Performance overlay is active")
            .setSmallIcon(android.R.drawable.ic_menu_info_details).build()
    }
    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        telemetryExecutor.shutdownNow()
        if (telemetryBound) { runCatching { Shizuku.unbindUserService(telemetryArgs, telemetryConnection, true) }; telemetryBound = false }
        hud?.let { try { windowManager?.removeView(it) } catch (_: Exception) {} }
        hud = null; valueViews.clear(); super.onDestroy()
    }
    override fun onBind(intent: Intent?): IBinder? = null
}
