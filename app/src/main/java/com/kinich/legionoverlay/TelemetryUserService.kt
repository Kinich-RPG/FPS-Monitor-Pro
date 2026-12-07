package com.kinich.legionoverlay

import android.os.RemoteException
import java.io.File
import java.util.ArrayDeque
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.ceil

/**
 * Shizuku UserService runs with the granted shell identity (UID 2000 for
 * Wireless Debugging). This class must itself be an IBinder; it is not an
 * Android bound Service.
 *
 * All telemetry reads are read-only and best-effort. Values remain N/A when
 * Android/device permissions do not expose a data source.
 */
class TelemetryUserService : ITelemetryService.Stub() {
    private var previousCpu: Pair<Long, Long>? = null
    private var previousGpu: Pair<Long, Long>? = null
    private val fpsSamples = ArrayDeque<Double>()

    @Synchronized
    @Throws(RemoteException::class)
    override fun readTelemetry(): String {
        val fps = readForegroundAppFps()
        if (fps != null && fps.isFinite() && fps in 1.0..1000.0) {
            fpsSamples.addLast(fps)
            while (fpsSamples.size > 600) fpsSamples.removeFirst()
        }
        val samples = fpsSamples.toList().sorted()
        val avg = samples.takeIf { it.isNotEmpty() }?.average()
        val lowCount = if (samples.isEmpty()) 0 else maxOf(1, ceil(samples.size * 0.01).toInt())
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

    /** Shizuku calls this reserved method when removing/replacing this UserService. */
    override fun destroy() {
        System.exit(0)
    }

    private fun fmt(value: Double) = String.format(Locale.US, "%.0f", value)

    private fun readCpuUsage(): String {
        return try {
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
            if (totalDelta <= 0L) "N/A" else String.format(
                Locale.US, "%.0f%%",
                (100.0 * (totalDelta - idleDelta) / totalDelta).coerceIn(0.0, 100.0)
            )
        }
        } catch (_: Exception) { "N/A" }
    }

    /**
     * Qualcomm KGSL gpubusy is commonly a pair of cumulative busy/total
     * microsecond counters. Some firmware exposes a devfreq "load" instead;
     * report N/A if neither readable format is present.
     */
    private fun readGpuUsage(): String {
        return try {
        val kgslFiles = listOf(
            File("/sys/class/kgsl/kgsl-3d0/gpubusy"),
            File("/sys/devices/platform/kgsl-3d0.0/kgsl/kgsl-3d0/gpubusy")
        )
        val devfreqFiles = File("/sys/class/devfreq").listFiles()
            ?.filter { it.name.contains("kgsl", true) || it.name.contains("gpu", true) }
            ?.map { File(it, "load") }.orEmpty()

        val source = (kgslFiles + devfreqFiles).firstNotNullOfOrNull { file ->
            runCatching { if (file.canRead()) file.readText().trim() else null }.getOrNull()
        } ?: return "N/A"

        // A devfreq load file often reports a direct percentage (e.g. "42").
        if (!source.contains(Regex("\\s"))) {
            val direct = source.removeSuffix("%").toIntOrNull()
            if (direct != null && direct in 0..100) return "$direct%"
        }

        val nums = source.split(Regex("\\s+")).mapNotNull { it.toLongOrNull() }
        if (nums.size < 2) return "N/A"
        val current = nums[0] to nums[1]
        val old = previousGpu
        previousGpu = current
        if (old == null) "N/A" else {
            val busyDelta = current.first - old.first
            val totalDelta = current.second - old.second
            if (busyDelta < 0L || totalDelta <= 0L) "N/A" else String.format(
                Locale.US, "%.0f%%",
                (busyDelta * 100.0 / totalDelta).coerceIn(0.0, 100.0)
            )
        }
        } catch (_: Exception) { "N/A" }
    }

    private fun readThermal(kind: String): String {
        return try {
        val zones = File("/sys/class/thermal").listFiles { f ->
            f.isDirectory && f.name.startsWith("thermal_zone")
        } ?: return "N/A"
        val tokens = if (kind == "cpu")
            listOf("cpu", "cluster", "soc", "ap", "tsens")
        else listOf("gpu", "kgsl", "gfx")
        val readings = zones.mapNotNull { zone ->
            val type = runCatching {
                File(zone, "type").readText().trim().lowercase(Locale.US)
            }.getOrNull() ?: ""
            if (tokens.none { type.contains(it) }) null else runCatching {
                val n = File(zone, "temp").readText().trim().toLong()
                when {
                    n > 1000L -> n / 1000.0
                    n in 1L..150L -> n.toDouble()
                    else -> null
                }
            }.getOrNull()
        }.filter { it in 1.0..150.0 }
        readings.maxOrNull()?.let { String.format(Locale.US, "%.1f°C", it) } ?: "N/A"
        } catch (_: Exception) { "N/A" }
    }

    /**
     * SurfaceFlinger latency is a best-effort compositor estimate, not a
     * guaranteed game-engine FPS API. Restrict sampling to layers belonging
     * to the resumed app instead of accidentally measuring system UI layers.
     */
    private fun readForegroundAppFps(): Double? {
        return try {
        val activityDump = runShell("dumpsys activity activities", 2500) ?: return null
        val packageName = Regex(
            """(?:mResumedActivity|topResumedActivity).*?\s([A-Za-z0-9_.]+)/(?:[A-Za-z0-9_.$]+)"""
        ).find(activityDump)?.groupValues?.getOrNull(1) ?: return null

        val layersOutput = runShell("dumpsys SurfaceFlinger --list", 2500) ?: return null
        val layers = layersOutput.lineSequence().map { it.trim() }
            .filter { it.isNotEmpty() && it.contains(packageName, ignoreCase = true) }
            .filterNot { it.contains("NavigationBar", true) || it.contains("StatusBar", true) }
            .take(24).toList()
        if (layers.isEmpty()) return null

        var best: List<Long> = emptyList()
        for (layer in layers) {
            val output = runShell(
                "dumpsys SurfaceFlinger --latency ${shellQuote(layer)}", 1500
            ) ?: continue
            val timestamps = output.lineSequence().mapNotNull { line ->
                val cols = line.trim().split(Regex("\\s+"))
                // SurfaceFlinger format: desiredPresentTime, actualPresentTime, frameReadyTime.
                cols.getOrNull(1)?.toLongOrNull()?.takeIf { it > 0L }
            }.distinct().sorted().toList().takeLast(120)
            if (timestamps.size > best.size) best = timestamps
        }
        if (best.size < 3) return null
        val intervals = best.zipWithNext { a, b -> b - a }
            .filter { it in 1_000_000L..1_000_000_000L }
        if (intervals.size < 2) return null
        val median = intervals.sorted()[intervals.size / 2].toDouble()
        if (median <= 0.0) null else 1_000_000_000.0 / median
        } catch (_: Exception) { null }
    }

    private fun shellQuote(value: String) =
        "'" + value.replace("'", "'\\''") + "'"

    private fun runShell(command: String, timeoutMs: Long): String? {
        return try {
            val process = ProcessBuilder("sh", "-c", command)
                .redirectErrorStream(true).start()
            val output = StringBuilder()
            val reader = Thread {
                runCatching {
                    process.inputStream.bufferedReader().use { output.append(it.readText()) }
                }
            }.apply { isDaemon = true; start() }

            if (!process.waitFor(timeoutMs, TimeUnit.MILLISECONDS)) {
                process.destroyForcibly()
                reader.join(100)
                return null
            }
            reader.join(300)
            if (process.exitValue() == 0) output.toString() else null
        } catch (_: Exception) { null }
    }
}
