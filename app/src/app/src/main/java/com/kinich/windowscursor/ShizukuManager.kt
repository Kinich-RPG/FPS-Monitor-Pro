package com.kinich.windowscursor

import android.content.pm.PackageManager
import rikka.shizuku.Shizuku

object ShizukuManager {
    private const val REQUEST_CODE = 1001

    fun isRunning(): Boolean = Shizuku.pingBinder()

    fun hasPermission(): Boolean =
        isRunning() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED

    fun requestPermission() {
        if (isRunning() && !hasPermission()) Shizuku.requestPermission(REQUEST_CODE)
    }

    /** Runs a read-only / settings command as the Shizuku shell identity. */
    fun readCommand(command: String): String {
        check(hasPermission()) { "Shizuku permission has not been granted." }
        val process = Shizuku.newProcess(arrayOf("sh", "-c", command), null, null)
        val output = process.inputStream.bufferedReader().use { it.readText() }
        val error = process.errorStream.bufferedReader().use { it.readText() }
        val exit = process.waitFor()
        check(exit == 0) { error.ifBlank { "Command failed (exit $exit)." } }
        return output.trim()
    }
}
