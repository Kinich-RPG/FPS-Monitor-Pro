package com.kinich.legionoverlay

import android.os.RemoteException
import android.app.Service
import android.content.Intent
import android.os.IBinder
import java.io.File
import java.util.ArrayDeque
import java.util.Locale
import java.util.concurrent.TimeUnit

/** Read-only, best-effort telemetry running with Shizuku's granted shell identity. */
class TelemetryUserService : Service() {
    private var previousCpu: Pair<Long, Long>? = null
    private var previousGpu: Pair<Long, Long>? = null
    private val fpsSamples = ArrayDeque<Double>()

    private val telemetryBinder = object : ITelemetryService.Stub() {
        @Synchronized
        @Throws(RemoteException::class)
        override fun readTelemetry(): String {
        val fps = readSurfaceFlingerFps()
        if (fps != null && fps.isFinite() && fps in 1.0..1000.0) {
            fpsSamples.addLast(fps)
            while (fpsSamples.size > 600) fpsSamples.removeFirst()
        }
        val samples = fpsSamples.toList().sorted()
        val avg = if (samples.isNotEmpty()) samples.average() else null
        // 1% low is the average of the slowest 1% frame-rate samples (minimum one sample).
        val lowCount = if (samples.isEmpty()) 0 else maxOf(1, kotlin.math.ceil(samples.size * 0.01).toInt())
        val low = if (lowCount > 0) samples.take(lowCount).average() else null
        return listOf(
            "fps=${fps?.let { fmt(it) + " FPS" } ?: "N/A"}",
            "avg=${avg?.let { fmt(it) + " FPS" } ?: "N/A"}",
            "low1=${low?.let { fmt(it) + " FPS" } ?: "N/A"}",
            "cpu=${readCpuUsage()}",
            "gpu=${readGpuUsage()}",
            "cpu_temp=${readThermal("cpu")}",
            "gpu_temp=${readThermal("gpu")}"
        ).joinToString(";")
    }

    }

    override fun onBind(intent: Intent?): IBinder = telemetryBinder

    private fun fmt(value: Double) = String.format(Locale.US, "%.0f", value)

    private fun readCpuUsage(): String {
        return try {
        val fields = File("/proc/stat").bufferedReader().use { it.readLine() }.trim().split(Regex("\\s+"))
        if (fields.firstOrNull() != "cpu" || fields.size < 5) return "N/A"
        val values = fields.drop(1).map { it.toLong() }
        val idle = values[3] + (values.getOrNull(4) ?: 0L)
        val total = values.sum()
        val old = previousCpu
        previousCpu = total to idle
        if (old == null) "N/A" else {
            val td = total - old.first
            val id = idle - old.second
            if (td <= 0) "N/A" else String.format(Locale.US, "%.0f%%", (100.0 * (td - id) / td).coerceIn(0.0, 100.0))
        }
        } catch (_: Exception) { "N/A" }
    }

    private fun readGpuUsage(): String {
        return try {
        val fixedFiles = listOf(
            File("/sys/class/kgsl/kgsl-3d0/gpubusy"),
            File("/sys/devices/platform/kgsl-3d0.0/kgsl/kgsl-3d0/gpubusy")
        )
        val devfreqFiles = File("/sys/class/devfreq").listFiles()
            ?.filter { it.name.contains("kgsl", ignoreCase = true) || it.name.contains("gpu", ignoreCase = true) }
            ?.map { File(it, "load") }
            .orEmpty()
        val raw = (fixedFiles + devfreqFiles).asSequence()
            .mapNotNull { file -> runCatching { file.takeIf { it.canRead() }?.readText()?.trim() }.getOrNull() }
            .firstOrNull() ?: return "N/A"
        val nums = raw.split(Regex("\\s+")).mapNotNull { it.toLongOrNull() }
        if (nums.size < 2) return "N/A"
        val current = nums[0] to nums[1]
        val old = previousGpu
        previousGpu = current
        if (old == null) "N/A" else {
            val busyDelta = current.first - old.first
            val totalDelta = current.second - old.second
            if (busyDelta < 0 || totalDelta <= 0) "N/A" else
                String.format(Locale.US, "%.0f%%", (busyDelta * 100.0 / totalDelta).coerceIn(0.0, 100.0))
        }
        } catch (_: Exception) { "N/A" }
    }

    private fun readThermal(kind: String): String {
        return try {
        val zones = File("/sys/class/thermal").listFiles { f -> f.isDirectory && f.name.startsWith("thermal_zone") } ?: return "N/A"
        val tokens = if (kind == "cpu") listOf("cpu", "cluster", "soc", "ap", "tsens") else listOf("gpu", "kgsl", "gfx")
        val readings = zones.mapNotNull { zone ->
            val type = runCatching { File(zone, "type").readText().trim().lowercase(Locale.US) }.getOrNull() ?: ""
            if (tokens.none { type.contains(it) }) null else runCatching {
                val n = File(zone, "temp").readText().trim().toLong()
                when {
                    n > 1000 -> n / 1000.0
                    n in 1..150 -> n.toDouble()
                    else -> null
                }
            }.getOrNull()
        }.filter { it in 1.0..150.0 }
        readings.maxOrNull()?.let { String.format(Locale.US, "%.1f°C", it) } ?: "N/A"
        } catch (_: Exception) { "N/A" }
    }

    /**
     * Uses SurfaceFlinger's read-only latency history where the Android build exposes it.
     * Android reports compositor layer timestamps, not a guaranteed per-game FPS API;
     * therefore this remains best-effort and returns N/A if a usable layer cannot be found.
     */
    private fun readSurfaceFlingerFps(): Double? {
        return try {
        val layersOutput = runShell("dumpsys SurfaceFlinger --list", 1800) ?: return null
        val layers = layersOutput.lineSequence().map { it.trim() }
            .filter { it.isNotEmpty() && !it.contains("SurfaceFlinger", true) }
            .filterNot { it.startsWith("Display") || it.startsWith("Color") }
            .take(80).toList()
        var best: List<Long> = emptyList()
        for (layer in layers) {
            val output = runShell("dumpsys SurfaceFlinger --latency ${shellQuote(layer)}", 1200) ?: continue
            val timestamps = output.lineSequence().mapNotNull { line ->
                val cols = line.trim().split(Regex("\\s+"))
                cols.getOrNull(1)?.toLongOrNull()?.takeIf { it > 0L }
            }.toList().distinct().sorted().takeLast(90)
            if (timestamps.size > best.size) best = timestamps
        }
        if (best.size < 3) return null
        val intervals = best.zipWithNext { a, b -> b - a }.filter { it in 1_000_000L..1_000_000_000L }
        if (intervals.size < 2) return null
        val median = intervals.sorted()[intervals.size / 2].toDouble()
        if (median <= 0.0) null else 1_000_000_000.0 / median
        } catch (_: Exception) { null }
    }

    private fun shellQuote(value: String): String = "'" + value.replace("'", "'\\''") + "'"

    private fun runShell(command: String, timeoutMs: Long): String? {
        return try {
        val process = ProcessBuilder("sh", "-c", command).redirectErrorStream(true).start()
        if (!process.waitFor(timeoutMs, TimeUnit.MILLISECONDS)) {
            process.destroyForcibly()
            return null
        }
        if (process.exitValue() != 0) null else process.inputStream.bufferedReader().use { it.readText() }
        } catch (_: Exception) { null }
    }
}
