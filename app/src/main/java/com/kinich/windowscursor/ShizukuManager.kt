package com.kinich.windowscursor

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import rikka.shizuku.Shizuku

object ShizukuManager {
    private const val REQUEST_CODE = 1001
    @Volatile private var remoteService: IUserService? = null
    @Volatile private var isBinding = false

    fun isRunning() = Shizuku.pingBinder()
    fun hasPermission() = isRunning() &&
        Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED

    fun requestPermission() {
        if (isRunning() && !hasPermission()) Shizuku.requestPermission(REQUEST_CODE)
    }

    private fun args(context: Context) =
        Shizuku.UserServiceArgs(ComponentName(context, CursorUserService::class.java))
            .daemon(false).processNameSuffix("cursor_service")
            .tag("windows_cursor_studio").version(2)

    fun bindUserService(context: Context, callback: (Boolean) -> Unit) {
        if (!hasPermission()) { callback(false); return }
        if (remoteService != null) { callback(true); return }
        synchronized(this) {
            if (isBinding) return
            isBinding = true
        }
        try {
            Shizuku.bindUserService(args(context.applicationContext),
                object : ServiceConnection {
                    override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                        remoteService = IUserService.Stub.asInterface(binder)
                        isBinding = false
                        callback(remoteService != null)
                    }
                    override fun onServiceDisconnected(name: ComponentName?) {
                        remoteService = null
                        isBinding = false
                    }
                })
        } catch (_: Exception) {
            isBinding = false
            callback(false)
        }
    }

    fun readPointerSpeed() = checkNotNull(remoteService) {
        "Connect to Shizuku first."
    }.getPointerSpeed()

    fun writePointerSpeed(value: Int) {
        require(value in -7..7)
        checkNotNull(remoteService) { "Connect to Shizuku first." }
            .setPointerSpeed(value)
    }

    fun applyWindowsCursor(): String =
        checkNotNull(remoteService) { "Connect to Shizuku first." }.applyWindowsCursor()

    fun restoreSystemCursor(): String =
        checkNotNull(remoteService) { "Connect to Shizuku first." }.restoreSystemCursor()

    fun getCursorApiStatus(): String =
        checkNotNull(remoteService) { "Connect to Shizuku first." }.getCursorApiStatus()
}
