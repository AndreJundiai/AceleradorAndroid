package com.acelerador.android.ui

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.acelerador.android.model.Fmt
import com.acelerador.android.weigh.AppRepository
import com.acelerador.android.weigh.AppWeight
import com.acelerador.android.weigh.DuplicateFinder
import com.acelerador.android.weigh.JunkScanner
import com.acelerador.android.weigh.SafeDelete
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class AppSort(val label: String) { USED("Mais usados"), SIZE("Espaço"), CACHE("Cache"), FORGOTTEN("Sem uso há 30 dias") }

class WeightViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = AppRepository(app)

    // ---- apps
    var usageAccess by mutableStateOf(repo.hasAccess()); private set
    var apps by mutableStateOf<List<AppWeight>?>(null); private set
    var appsError by mutableStateOf(""); private set
    var sort by mutableStateOf(AppSort.USED)
    private var appsJob: Job? = null

    fun refreshApps() {
        usageAccess = repo.hasAccess()
        if (!usageAccess) { apps = null; return }
        appsJob?.cancel()
        appsJob = viewModelScope.launch {
            try {
                apps = withContext(Dispatchers.IO) { val c = this; repo.load { c.ensureActive() } }
                appsError = ""
            } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (e: Exception) { apps = emptyList(); appsError = "O sistema recusou a leitura dos apps (${e.javaClass.simpleName})." }
        }
    }

    fun sorted(): List<AppWeight> {
        val list = apps.orEmpty()
        return when (sort) {
            AppSort.USED -> list.filter { it.foregroundMs > 0 }.sortedByDescending { it.foregroundMs }
            AppSort.SIZE -> list.sortedByDescending { it.totalBytes ?: -1 }
            AppSort.CACHE -> list.sortedByDescending { it.cacheBytes ?: -1 }
            AppSort.FORGOTTEN -> System.currentTimeMillis().let { now -> list.filter { it.forgotten(now) } }.sortedByDescending { it.totalBytes ?: -1 }
        }
    }

    // ---- arquivos
    var filesAccess by mutableStateOf(hasFiles()); private set
    var scanning by mutableStateOf(false); private set
    var scanText by mutableStateOf(""); private set
    var scan by mutableStateOf<JunkScanner.Scan?>(null); private set
    var copies by mutableStateOf<List<DuplicateFinder.Copies>>(emptyList()); private set
    var chosen by mutableStateOf<Map<File, SafeDelete.Stamp>>(emptyMap()); private set
    var deleteResult by mutableStateOf(""); private set
    private var scanJob: Job? = null
    val root: File = Environment.getExternalStorageDirectory()

    private fun hasFiles() = if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager()
        else getApplication<Application>().checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    fun refreshFilesAccess() { filesAccess = hasFiles() }

    fun startScan() {
        if (scanning) return
        scanning = true; chosen = emptyMap(); deleteResult = ""; scan = null; copies = emptyList()
        scanText = "Lendo pastas"
        scanJob = viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val scope = this
                    scan = JunkScanner.scan(root) { scope.ensureActive() }
                    scanText = "Procurando duplicados"
                    copies = DuplicateFinder.find(root, alive = { scope.ensureActive() }) { n, total -> scanText = "Comparando arquivos: $n de $total" }
                }
                scanText = "Busca concluída"
            } catch (e: kotlinx.coroutines.CancellationException) { scanText = "Busca cancelada"; throw e
            } catch (e: Exception) { scanText = "A busca parou (${e.javaClass.simpleName})."
            } finally { scanning = false }
        }
    }

    fun cancelScan() { scanJob?.cancel() }

    fun toggle(f: File, on: Boolean) { chosen = if (on) chosen + (f to SafeDelete.stamp(f)) else chosen - f }
    fun toggleAll(files: List<File>, on: Boolean) {
        chosen = if (on) chosen + files.associateWith { SafeDelete.stamp(it) } else chosen - files.toSet()
    }

    /** Em duplicados, sempre sobra uma cópia desmarcada. */
    fun canChoose(f: File): Boolean = f in chosen ||
        copies.filter { f in it.files }.all { g -> g.files.any { it != f && it !in chosen } }

    fun deleteChosen() {
        val files = chosen; val groups = copies
        viewModelScope.launch {
            deleteResult = withContext(Dispatchers.IO) {
                val before = root.usableSpace
                val r = SafeDelete.delete(files, groups)
                val after = root.usableSpace
                buildString {
                    append("${r.deleted} arquivos apagados, somando ${Fmt.bytes(r.bytes)}.\n")
                    append("Espaço livre: antes ${Fmt.bytes(before)}, depois ${Fmt.bytes(after)}. Diferença: ${Fmt.bytes(after - before)}.")
                    if (r.changed > 0) append("\n${r.changed} mudaram depois da busca e foram mantidos.")
                    if (r.failed > 0) append("\n${r.failed} não puderam ser apagados.")
                }
            }
            chosen = emptyMap()
            withContext(Dispatchers.IO) {
                scan?.let { s -> scan = JunkScanner.Scan(s.groups.map { g -> JunkScanner.Group(g.category, g.files.filter { it.exists() }) }
                    .filter { it.files.isNotEmpty() }, s.bigFiles.filter { it.exists() }) }
                copies = groups.map { g -> DuplicateFinder.Copies(g.files.filter { it.exists() }, g.size) }.filter { it.files.size > 1 }
            }
        }
    }
}
