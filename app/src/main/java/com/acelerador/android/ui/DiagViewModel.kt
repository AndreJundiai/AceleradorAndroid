package com.acelerador.android.ui

import android.app.Application
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.acelerador.android.data.HistoryStore
import com.acelerador.android.diag.DiagRunner
import com.acelerador.android.diag.Hardware
import com.acelerador.android.model.CheckResult
import com.acelerador.android.model.Group
import com.acelerador.android.model.Guided
import com.acelerador.android.model.Report
import com.acelerador.android.model.Rules
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class DiagViewModel(app: Application) : AndroidViewModel(app) {
    private val runner = DiagRunner(app)
    private val hardware = Hardware(app)
    private val store = HistoryStore(File(app.filesDir, "historico"))
    private var job: Job? = null

    var history by mutableStateOf<List<Report>>(emptyList()); private set
    var report by mutableStateOf<Report?>(null); private set
    var running by mutableStateOf(false); private set
    var progress by mutableStateOf(""); private set
    var done by mutableStateOf(0f); private set
    var guided by mutableStateOf<Guided?>(null)

    init {
        viewModelScope.launch {
            history = withContext(Dispatchers.IO) { store.list() }
            if (report == null) report = history.firstOrNull()
        }
    }

    fun previousOf(r: Report): Report? = history.filter { it.id < r.id }.maxByOrNull { it.id }

    fun runAll() = launchGroups(Group.entries, fresh = true)
    fun runOne(group: Group) = launchGroups(listOf(group), fresh = false)

    /** Teste avulso entra no relatório atual só se ele for da última hora; senão, abre outro. */
    private fun recent() = report?.let { System.currentTimeMillis() - it.id < 3_600_000 } == true

    private fun newReport() = Report(System.currentTimeMillis(), "${Build.MANUFACTURER} ${Build.MODEL}", Build.VERSION.RELEASE,
        Guided.entries.filter { !hardware.has(it) }
            .associate { it.id to Rules.unavailable(it.id, "O aparelho não informa esse componente ao Android.") })

    private fun launchGroups(groups: List<Group>, fresh: Boolean) {
        if (running) return
        running = true; done = 0f; progress = "Começando"
        if (fresh || !recent()) report = newReport()
        job = viewModelScope.launch {
            try {
                groups.forEachIndexed { i, g ->
                    progress = g.title
                    try {
                        add(runner.run(g) { progress = it })
                    } catch (e: CancellationException) {
                        add(g.items.map { (id, _) -> Rules.untested(id, "Cancelado", "Você cancelou o teste.") })
                        throw e
                    }
                    done = (i + 1f) / groups.size
                }
                progress = "Diagnóstico concluído"
            } catch (e: CancellationException) {
                progress = "Teste cancelado"
                throw e
            } finally {
                running = false
            }
        }
    }

    fun cancel() { job?.cancel() }

    fun answer(test: Guided, worked: Boolean) {
        if (!recent()) report = newReport()
        val before = report?.results?.get(test.id)?.attempts.orEmpty()
        add(listOf(Rules.guided(test, before + worked)))
    }

    private fun add(new: List<CheckResult>) {
        val r = (report ?: return).with(new)
        report = r
        history = (listOf(r) + history.filter { it.id != r.id }).sortedByDescending { it.id }
        // Não usa viewModelScope direto na gravação: ao cancelar, o que já foi medido ainda é salvo.
        kotlinx.coroutines.CoroutineScope(writer).launch { store.save(r) }
    }

    fun delete(r: Report) {
        history = history.filter { it.id != r.id }
        if (report?.id == r.id) report = history.firstOrNull()
        kotlinx.coroutines.CoroutineScope(writer).launch { store.delete(r.id) }
    }

    private companion object { val writer = Dispatchers.IO.limitedParallelism(1) }
}
