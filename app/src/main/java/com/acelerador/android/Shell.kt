package com.acelerador.android

import android.content.Context
import android.content.pm.PackageManager
import rikka.shizuku.Shizuku

/**
 * Executa comandos com privilégio de ADB (usuário "shell") através do Shizuku,
 * que é ativado pela Depuração sem fio — sem cabo e sem computador.
 */
object Shell {
    const val SHIZUKU_PKG = "moe.shizuku.privileged.api"
    const val REQ = 7

    enum class State { NOT_INSTALLED, NOT_RUNNING, NO_PERMISSION, READY }

    fun state(ctx: Context): State {
        val installed = try { ctx.packageManager.getPackageInfo(SHIZUKU_PKG, 0); true } catch (_: Exception) { false }
        val running = try { Shizuku.pingBinder() } catch (_: Throwable) { false }
        if (!running) return if (installed) State.NOT_RUNNING else State.NOT_INSTALLED
        return try {
            if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) State.READY else State.NO_PERMISSION
        } catch (_: Throwable) { State.NO_PERMISSION }
    }

    fun ready(ctx: Context) = state(ctx) == State.READY

    fun requestPermission() {
        try { Shizuku.requestPermission(REQ) } catch (_: Throwable) { }
    }

    data class Result(val code: Int, val out: String) { val ok get() = code == 0 }

    /** Bloqueante: chame fora da thread principal. */
    fun run(cmd: String): Result = try {
        val m = Shizuku::class.java.getDeclaredMethod(
            "newProcess", Array<String>::class.java, Array<String>::class.java, String::class.java,
        )
        m.isAccessible = true
        val p = m.invoke(null, arrayOf("sh", "-c", cmd), null, null) as Process
        val out = p.inputStream.bufferedReader().readText() + p.errorStream.bufferedReader().readText()
        Result(p.waitFor(), out.trim())
    } catch (e: Throwable) {
        Result(-1, (e.cause ?: e).toString())
    }
}
