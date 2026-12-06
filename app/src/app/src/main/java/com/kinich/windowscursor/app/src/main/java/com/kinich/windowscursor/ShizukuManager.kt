
package com.kinich.windowscursor

import android.content.pm.PackageManager
import rikka.shizuku.Shizuku

object ShizukuManager {

    private const val REQUEST_CODE = 1001

    fun isRunning(): Boolean {
        return Shizuku.pingBinder()
    }

    fun hasPermission(): Boolean {
        return isRunning() &&
            Shizuku.checkSelfPermission() ==
            PackageManager.PERMISSION_GRANTED
    }

    fun requestPermission() {
        if (isRunning() && !hasPermission()) {
            Shizuku.requestPermission(REQUEST_CODE)
        }
    }

    fun execute(command: String): String {
        check(hasPermission()) {
            "Shizuku permission not granted"
        }

        val process = Shizuku.newProcess(
            arrayOf("sh", "-c", command),
            null,
            null
        )

        val output = process.inputStream
            .bufferedReader().use { it.readText() }

        val exitCode = process.waitFor()

        check(exitCode == 0) {
            "Command failed: $exitCode"
        }

        return output.trim()
    }
}

