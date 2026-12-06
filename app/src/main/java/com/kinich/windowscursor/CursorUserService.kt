package com.kinich.windowscursor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.PointerIcon

class CursorUserService : IUserService.Stub() {
    override fun getPointerSpeed(): Int =
        runSettings("get", "system", "pointer_speed").trim().toIntOrNull() ?: 0

    override fun setPointerSpeed(value: Int) {
        require(value in -7..7)
        runSettings("put", "system", "pointer_speed", value.toString())
    }

    override fun applyWindowsCursor(): String {
        val bitmap = createWindows11Pointer()
        val icon = PointerIcon.create(bitmap, 4f, 4f)
        val manager = inputManager()
        invokeHidden(
            manager,
            "setCustomPointerIcon",
            arrayOf(PointerIcon::class.java),
            arrayOf<Any>(icon)
        )
        return "Windows 11 white cursor sent to Android InputManager."
    }

    override fun restoreSystemCursor(): String {
        val manager = inputManager()
        invokeHidden(
            manager,
            "setPointerIconType",
            arrayOf(Int::class.javaPrimitiveType!!),
            arrayOf<Any>(PointerIcon.TYPE_ARROW)
        )
        return "Default Android arrow cursor restored."
    }

    override fun getCursorApiStatus(): String = try {
        val manager = inputManager()
        manager.javaClass.getDeclaredMethod("setCustomPointerIcon", PointerIcon::class.java)
        manager.javaClass.getDeclaredMethod("setPointerIconType", Int::class.javaPrimitiveType!!)
        "InputManager cursor methods are present. Device permission/ROM support will be tested when applying."
    } catch (e: Throwable) {
        "Native cursor API unavailable: ${rootMessage(e)}"
    }

    override fun destroy() {
        Thread {
            try {
                Thread.sleep(100)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
            kotlin.system.exitProcess(0)
        }.start()
    }

    private fun inputManager(): Any {
        // Resolve hidden framework APIs reflectively from the Shizuku user-service process.
        val activityThread = Class.forName("android.app.ActivityThread")
        val currentApplication = activityThread.getDeclaredMethod("currentApplication")
        currentApplication.isAccessible = true
        val app = currentApplication.invoke(null) as? Context
            ?: error("Android application context is unavailable in Shizuku service.")

        val inputManagerClass = Class.forName("android.hardware.input.InputManager")
        val getter = inputManagerClass.getDeclaredMethod("getInstance", Context::class.java)
        getter.isAccessible = true
        return getter.invoke(null, app)
            ?: error("Android InputManager could not be obtained.")
    }

    private fun invokeHidden(
        target: Any,
        methodName: String,
        parameterTypes: Array<Class<*>>,
        arguments: Array<Any>
    ) {
        val method = target.javaClass.getDeclaredMethod(methodName, *parameterTypes)
        method.isAccessible = true
        try {
            method.invoke(target, *arguments)
        } catch (e: java.lang.reflect.InvocationTargetException) {
            throw IllegalStateException(rootMessage(e))
        }
    }

    private fun createWindows11Pointer(): Bitmap {
        val bitmap = Bitmap.createBitmap(48, 64, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val path = Path().apply {
            moveTo(4f, 3f)
            lineTo(4f, 53f)
            lineTo(17f, 40f)
            lineTo(25f, 58f)
            lineTo(34f, 54f)
            lineTo(26f, 36f)
            lineTo(45f, 36f)
            close()
        }
        val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            style = Paint.Style.STROKE
            strokeWidth = 3f
            strokeJoin = Paint.Join.ROUND
        }
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }
        canvas.drawPath(path, outline)
        canvas.drawPath(path, fill)
        return bitmap
    }

    private fun rootMessage(error: Throwable): String {
        var current = error
        while (current.cause != null && current.cause !== current) current = current.cause!!
        return current.message ?: current.javaClass.simpleName
    }

    private fun runSettings(vararg args: String): String {
        val process = Runtime.getRuntime().exec(arrayOf("settings", *args))
        val output = process.inputStream.bufferedReader().use { it.readText() }
        val error = process.errorStream.bufferedReader().use { it.readText() }
        val exitCode = process.waitFor()
        check(exitCode == 0) { error.ifBlank { "Settings command failed: $exitCode" } }
        return output
    }
}
