package com.acelerador.android.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.acelerador.android.model.Catalog
import com.acelerador.android.model.Cause
import com.acelerador.android.model.CheckResult
import com.acelerador.android.model.Group
import com.acelerador.android.model.Guided
import com.acelerador.android.model.Report
import com.acelerador.android.model.Status

@Composable fun DiagScreen(vm: DiagViewModel, list: LazyListState, modifier: Modifier) {
    val view = LocalView.current
    DisposableEffect(vm.running) { view.keepScreenOn = vm.running; onDispose { view.keepScreenOn = false } }
    val report = vm.report
    val previous = report?.let { vm.previousOf(it) }

    LazyColumn(modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(16.dp)) {
        item {
            Text("Acelerador", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            Text("Só valores medidos no seu aparelho.", Modifier.padding(bottom = 14.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        item {
            Section("Testes automáticos") {
                Note("Leva cerca de um minuto. Grava e apaga um arquivo de 64 MB três vezes. Para resultados melhores, feche jogos e tire da carga.")
                if (vm.running) {
                    LinearProgressIndicator({ vm.done }, Modifier.fillMaxWidth().padding(top = 12.dp))
                    Body(vm.progress)
                    Secondary("Cancelar") { vm.cancel() }
                } else {
                    if (vm.progress.isNotEmpty()) Body(vm.progress)
                    Primary("Fazer diagnóstico") { vm.runAll() }
                }
            }
        }
        if (report != null) item { Summary(report) }
        items(Group.entries, key = { it.name }) { g ->
            Section(g.title) {
                g.items.forEachIndexed { i, (id, title) ->
                    if (i > 0) HorizontalDivider(Modifier.padding(top = 12.dp), color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
                    ResultRow(title, report?.results?.get(id), previous?.results?.get(id))
                }
                Secondary(if (report?.results?.containsKey(g.items[0].first) == true) "Repetir: ${g.title}" else "Testar: ${g.title}", enabled = !vm.running) { vm.runOne(g) }
            }
        }
        item {
            Text("Testes guiados", Modifier.padding(vertical = 10.dp), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text("Você faz e confirma se funcionou. Só depois de 3 falhas seguidas o app aponta um problema.", Modifier.padding(bottom = 12.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items(Guided.entries, key = { it.name }) { t ->
            val r = report?.results?.get(t.id)
            Section(null) {
                ResultRow(t.title, r, null)
                if (r == null || r.status != Status.UNTESTED) Secondary("Testar: ${t.title}", enabled = !vm.running) { vm.guided = t }
            }
        }
    }
}

@Composable fun Summary(r: Report) {
    Section("Resultado de ${r.date}") {
        Row(Modifier.fillMaxWidth().padding(top = 10.dp), Arrangement.SpaceBetween) {
            Status.entries.forEach { s ->
                val n = if (s == Status.UNTESTED) Catalog.order.size - r.sorted.count { it.status != Status.UNTESTED } else r.count(s)
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("$n", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = s.color())
                    Text(s.label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        val alerts = r.sorted.filter { it.status == Status.PROBLEM || it.status == Status.WARN }
        for (cause in listOf(Cause.HARDWARE, Cause.UNKNOWN, Cause.SOFTWARE)) {
            val list = alerts.filter { it.cause == cause }
            if (list.isEmpty()) continue
            Text(cause.label, Modifier.padding(top = 14.dp), fontWeight = FontWeight.Bold)
            list.forEach { Body("• ${Catalog.titles[it.id]}: ${it.value}", it.status.color()) }
        }
        if (alerts.isEmpty()) Note("Nenhum alerta nos itens testados.")
    }
}

@Composable fun ResultRow(title: String, r: CheckResult?, before: CheckResult?) {
    Row(Modifier.fillMaxWidth().padding(top = 12.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f).padding(end = 8.dp), fontWeight = FontWeight.Medium)
        StatusTag(r?.status ?: Status.UNTESTED)
    }
    if (r == null) return
    Body(r.value)
    Note(r.explanation)
    if (r.cause != Cause.NONE && r.status != Status.OK) Body(r.cause.label, r.status.color())
    if (r.action.isNotEmpty()) Body("O que fazer: ${r.action}")
    Report.compare(r, before)?.let { Note(it) }
}
