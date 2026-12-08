package com.kinich.legionoverlay

import android.os.RemoteException
import java.io.File
import java.util.ArrayDeque
import java.util.Locale
import java.util.concurrent.TimeUnit

/** Read-only, best-effort telemetry running with Shizuku's granted shell identity. */
class TelemetryUserService : ITelemetryService.Stub() {
    private var previousCpu: Pair<Long, Long>? = null
    private var previousGpu: Pair<Long, Long>? = null
    private val fpsSamples = ArrayDeque<Double>()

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
        val low = if (lowCount > 0) samples.subList(0, lowCount.coerceAtMost(samples.size)).average() else null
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

    /** Reserved Shizuku UserService cleanup transaction. */
    @Throws(RemoteException::class)
    override fun destroy() {
        // This process is owned by Shizuku; terminate it after the remote is removed.
        System.exit(0)
    }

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
        // Adreno/KGSL exposes either a direct percentage or cumulative busy/total counters.
        // Try several read-only nodes because paths vary between Lenovo/Qualcomm kernels.
        return try {
            val directPaths = listOf(
                "/sys/class/kgsl/kgsl-3d0/gpu_busy_percentage",
                "/sys/devices/platform/kgsl-3d0.0/kgsl/kgsl-3d0/gpu_busy_percentage",
                "/sys/class/devfreq/*kgsl*/load",
                "/sys/class/devfreq/*gpu*/load"
            )
            for (pattern in directPaths) {
                val files = if (pattern.contains('*')) {
                    val parent = File(pattern.substringBeforeLast('/'))
                    val namePattern = pattern.substringAfterLast('/')
                    parent.listFiles().orEmpty().filter {
                        (pattern.contains("kgsl") && it.name.contains("kgsl", true) ||
                         pattern.contains("gpu") && it.name.contains("gpu", true)) && File(it, namePattern).isFile
                    }.map { File(it, namePattern) }
                } else listOf(File(pattern))
                for (file in files) {
                    val raw = runCatching { if (file.canRead()) file.readText().trim() else null }.getOrNull() ?: continue
                    val percent = raw.removeSuffix("%").trim().toDoubleOrNull()
                    if (percent != null && percent in 0.0..100.0) {
                        return String.format(Locale.US, "%.0f%%", percent)
                    }
                }
            }

            // Some KGSL drivers report "busy total" microseconds from gpubusy.
            val counterPairs = listOf(
                File("/sys/class/kgsl/kgsl-3d0/gpubusy"),
                File("/sys/devices/platform/kgsl-3d0.0/kgsl/kgsl-3d0/gpubusy")
            )
            for (file in counterPairs) {
                val raw = runCatching { if (file.canRead()) file.readText().trim() else null }.getOrNull() ?: continue
                val nums = raw.split(Regex("\\s+")).mapNotNull { it.toLongOrNull() }
                if (nums.size >= 2) {
                    val current = nums[0] to nums[1]
                    val old = previousGpu
                    previousGpu = current
                    if (old != null) {
                        val busyDelta = current.first - old.first
                        val totalDelta = current.second - old.second
                        if (busyDelta >= 0L && totalDelta > 0L) {
                            return String.format(Locale.US, "%.0f%%", (busyDelta * 100.0 / totalDelta).coerceIn(0.0, 100.0))
                        }
                    }
                }
            }

            // Generic devfreq counters are also available on some kernels.
            val devices = File("/sys/class/devfreq").listFiles().orEmpty()
                .filter { it.name.contains("kgsl", true) || it.name.contains("gpu", true) }
            for (device in devices) {
                val busy = runCatching { File(device, "busy_time").readText().trim().toLong() }.getOrNull()
                val total = runCatching { File(device, "total_time").readText().trim().toLong() }.getOrNull()
                if (busy != null && total != null) {
                    val current = busy to total
                    val old = previousGpu
                    previousGpu = current
                    if (old != null) {
                        val busyDelta = current.first - old.first
                        val totalDelta = current.second - old.second
                        if (busyDelta >= 0L && totalDelta > 0L) {
                            return String.format(Locale.US, "%.0f%%", (busyDelta * 100.0 / totalDelta).coerceIn(0.0, 100.0))
                        }
                    }
                }
            }
            "N/A"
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
            // Identify the resumed/top app first. This avoids accidentally measuring
            // launcher, status-bar, or unrelated SurfaceFlinger layers.
            val activityDump = runShell("dumpsys activity activities", 2500) ?: return null
            val packageName = Regex(
                """(?:mResumedActivity|topResumedActivity).*?\s([A-Za-z0-9_.]+)/(?:[A-Za-z0-9_.$]+)"""
            ).find(activityDump)?.groupValues?.getOrNull(1) ?: return null

            val layersOutput = runShell("dumpsys SurfaceFlinger --list", 2500) ?: return null
            val layers = layersOutput.lineSequence()
                .map { it.trim() }
                .filter { it.isNotEmpty() && it.contains(packageName, ignoreCase = true) }
                .filterNot {
                    it.contains("NavigationBar", true) ||
                    it.contains("StatusBar", true) ||
                    it.contains("Screenshot", true)
                }
                .take(30)
                .toList()
            if (layers.isEmpty()) return null

            var best: List<Long> = emptyList()
            for (layer in layers) {
                val output = runShell(
                    "dumpsys SurfaceFlinger --latency ${shellQuote(layer)}", 1800
                ) ?: continue

                // The first line is the display refresh period; frame rows contain
                // desired-present, actual-present, and frame-ready timestamps (ns).
                val timestamps = output.lineSequence()
                    .mapNotNull { line ->
                        val columns = line.trim().split(Regex("\\s+"))
                        // SurfaceFlinger latency rows: desired-present, actual-present, frame-ready.
                        columns.getOrNull(1)?.toLongOrNull()?.takeIf { it > 0L }
                    }
                    .distinct()
                    .sorted()
                    .toList()
                    .let { frames -> frames.takeLast(180) }

                if (timestamps.size > best.size) best = timestamps
            }

            if (best.size < 3) return null
            val intervals = best.zipWithNext { a, b -> b - a }
                .filter { it in 1_000_000L..1_000_000_000L }
            if (intervals.size < 2) return null

            // Median frame interval reduces spikes from occasional delayed frames.
            val median = intervals.sorted()[intervals.size / 2].toDouble()
            if (median <= 0.0) null else 1_000_000_000.0 / median
        } catch (_: Exception) {
            null
        }
    }

    private fun shellQuote(value: String): String = "'" + value.replace("'", "'\\''") + "'"

    private fun runShell(command: String, timeoutMs: Long): String? {
        return try {
            val process = ProcessBuilder("sh", "-c", command)
                .redirectErrorStream(true)
                .start()
            val output = StringBuilder()
            val reader = Thread {
                runCatching {
                    process.inputStream.bufferedReader().use { output.append(it.readText()) }
                }
            }.apply {
                isDaemon = true
                start()
            }

            if (!process.waitFor(timeoutMs, TimeUnit.MILLISECONDS)) {
                process.destroyForcibly()
                reader.join(150)
                return null
            }
            reader.join(300)
            if (process.exitValue() == 0) output.toString() else null
        } catch (_: Exception) {
            null
        }
    }
}
