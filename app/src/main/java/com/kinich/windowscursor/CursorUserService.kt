package com.kinich.windowscursor

class CursorUserService : IUserService.Stub() {
    override fun getPointerSpeed(): Int =
        runSettings("get", "system", "pointer_speed").trim().toIntOrNull() ?: 0

    override fun setPointerSpeed(value: Int) {
        require(value in -7..7)
        runSettings("put", "system", "pointer_speed", value.toString())
    }

    override fun destroy() {
        Thread {
            try { Thread.sleep(100) } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
            kotlin.system.exitProcess(0)
        }.start()
    }

    private fun runSettings(vararg args: String): String {
        val p = Runtime.getRuntime().exec(arrayOf("settings", *args))
        val out = p.inputStream.bufferedReader().use { it.readText() }
        val err = p.errorStream.bufferedReader().use { it.readText() }
        val code = p.waitFor()
        check(code == 0) { err.ifBlank { "Settings command failed: $code" } }
        return out
    }
}
