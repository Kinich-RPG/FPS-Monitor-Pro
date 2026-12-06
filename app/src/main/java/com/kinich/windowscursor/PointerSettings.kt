package com.kinich.windowscursor

object PointerSettings {
    fun readSpeed() = ShizukuManager.readPointerSpeed()
    fun writeSpeed(value: Int) {
        require(value in -7..7)
        ShizukuManager.writePointerSpeed(value)
    }
    fun restoreDefaultSpeed() = writeSpeed(0)

    fun applyWindowsCursor() = ShizukuManager.applyWindowsCursor()
    fun restoreSystemCursor() = ShizukuManager.restoreSystemCursor()
    fun getCursorApiStatus() = ShizukuManager.getCursorApiStatus()
}
