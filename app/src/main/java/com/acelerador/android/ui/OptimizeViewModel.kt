package com.acelerador.android.ui

import android.app.Application
import android.os.BatteryManager
import android.os.Environment
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.acelerador.android.diag.DiagRunner
import com.acelerador.android.model.Fmt
import com.acelerador.android.optimize.Animations
import com.acelerador.android.optimize.Shell
import com.acelerador.android.weigh.AppRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import rikka.shizuku.Shizuku

/** Toda ação mede antes e depois e mostra a diferença, mesmo que seja zero. */
class OptimizeViewModel(private val app: Application) : AndroidViewModel(app) {
    private class Snapshot(val label: String, val free: Long, val ram: Long)

    private val runner = DiagRunner(app)
    private val animations = Animations(app)
    private var pending: Snapshot? = null

    var result by mutableStateOf(""); private set
    var busy by mutableStateOf(""); private set
    var ownCache by mutableStateOf(0L); private set
    var shell by mutableStateOf(Shell.State.NOT_INSTALLED); private set
    var animScale by mutableStateOf(1f); private set
    var canAnimate by mutableStateOf(false); private set
    var canUndo by mutableStateOf(false); private set

    private val permissionListener = Shizuku.OnRequestPermissionResultListener { _, _ -> refresh() }
    private val binderListener = Shizuku.OnBinderReceivedListener { refresh() }

    init {
        try {
            Shizuku.addRequestPermissionResultListener(permissionListener)
            Shizuku.addBinderReceivedListener(binderListener)
        } catch (_: Throwable) { }
    }

    override fun onCleared() {
        try {
            Shizuku.removeRequestPermissionResultListener(permissionListener)
            Shizuku.removeBinderReceivedListener(binderListener)
        } catch (_: Throwable) { }
    }

    private fun snapshot(label: String) = Snapshot(label, Environment.getDataDirectory().usableSpace, runner.memory().availMem)

    private fun compare(b: Snapshot): String {
        val a = snapshot(b.label)
        return "${b.label}\nEspaço livre: antes ${Fmt.bytes(b.free)}, depois ${Fmt.bytes(a.free)}. Diferença: ${Fmt.bytes(a.free - b.free)}.\n" +
            "RAM disponível: antes ${Fmt.bytes(b.ram)}, depois ${Fmt.bytes(a.ram)}. Diferença: ${Fmt.bytes(a.ram - b.ram)}.\n" +
            "Outros apps também mudam esses números enquanto isso."
    }

    /** Chame logo antes de abrir uma tela do sistema. A comparação sai quando a pessoa volta. */
    fun leaving(label: String) { pending = snapshot(label) }

    fun refresh() {
        viewModelScope.launch {
            val (cache, state) = withContext(Dispatchers.IO) { caches().sumOf { size(it) } to Shell.state(app) }
            ownCache = cache; shell = state
            animScale = animations.current(); canAnimate = animations.canChange; canUndo = animations.canUndo
        }
    }

    fun returned() {
        refresh()
        val p = pending ?: return
        pending = null
        viewModelScope.launch { delay(1000); result = withContext(Dispatchers.IO) { compare(p) } }
    }

    private fun caches() = listOfNotNull(app.cacheDir, app.externalCacheDir)
    private fun size(f: File): Long = f.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    fun clearOwnCache() {
        viewModelScope.launch {
            val (before, after) = withContext(Dispatchers.IO) {
                val b = caches().sumOf { size(it) }
                caches().forEach { dir -> dir.listFiles()?.forEach { it.deleteRecursively() } }
                b to caches().sumOf { size(it) }
            }
            ownCache = after
            result = "Cache do Acelerador\nAntes ${Fmt.bytes(before)}, depois ${Fmt.bytes(after)}. Diferença: ${Fmt.bytes(before - after)}."
        }
    }

    fun setAnimation(scale: Float) = animate { animations.set(scale) }
    fun undoAnimation() = animate { animations.undo() }
    private fun animate(change: () -> Boolean) {
        val before = animations.current()
        val ok = change()
        result = if (ok) "Animações do sistema\nAntes ${before}x, depois ${animations.current()}x." else "O sistema recusou a mudança das animações."
        refresh()
    }

    // ---- avançado, com Shizuku
    fun askShizuku() = Shell.requestPermission()

    fun allowAnimation() = shellJob("Liberando o ajuste de animações") {
        val r = Shell.run("pm grant ${app.packageName} android.permission.WRITE_SECURE_SETTINGS")
        if (r.ok) "Ajuste de animações liberado." else "O sistema recusou: ${r.out.take(200)}"
    }

    fun trimCaches() = shellJob("Limpando o cache dos apps") {
        val repo = AppRepository(app)
        fun total() = repo.load().sumOf { it.cacheBytes ?: 0 }
        val before = snapshot("Cache dos apps"); val cacheBefore = total()
        val r = Shell.run("pm trim-caches 999G")
        if (!r.ok) return@shellJob "O sistema recusou: ${r.out.take(200)}"
        delay(1500)
        val cacheAfter = total()
        compare(before) + "\nCache somado: antes ${Fmt.bytes(cacheBefore)}, depois ${Fmt.bytes(cacheAfter)}. Diferença: ${Fmt.bytes(cacheBefore - cacheAfter)}."
    }

    fun compile() {
        val bat = app.getSystemService(BatteryManager::class.java)
        if (bat.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) in 0..29 && !bat.isCharging) {
            result = "Bateria abaixo de 30%. Ponha o celular na carga e tente de novo."
            return
        }
        shellJob("Recompilando os apps. Pode levar vários minutos") {
            val start = System.currentTimeMillis()
            val r = Shell.run("pm compile -a -m speed-profile")
            val time = Fmt.duration(System.currentTimeMillis() - start)
            if (r.ok) "Recompilação terminada em $time. O app não consegue medir quanto a abertura dos outros apps melhorou. " +
                "Se o Android já tinha feito isso sozinho, a diferença é zero."
            else "O sistema recusou depois de $time: ${r.out.take(200)}"
        }
    }

    private fun shellJob(label: String, work: suspend () -> String) {
        if (busy.isNotEmpty()) return
        busy = label
        viewModelScope.launch {
            result = try { withContext(Dispatchers.IO) { work() } } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (e: Exception) { "Não foi possível concluir (${e.javaClass.simpleName})." }
            busy = ""
            refresh()
        }
    }
}
