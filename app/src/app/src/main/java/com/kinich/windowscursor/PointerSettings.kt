package com.kinich.windowscursor

object PointerSettings {
    /** Android's standard pointer speed is normally -7..7. */
    fun readSpeed(): Int =
        ShizukuManager.readCommand("settings get system pointer_speed").toIntOrNull() ?: 0

    fun writeSpeed(value: Int) {
        require(value in -7..7)
        ShizukuManager.readCommand("settings put system pointer_speed $value")
    }

    fun restoreDefaultSpeed() = writeSpeed(0)
}
