package com.acelerador.android.ui

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.acelerador.android.model.Catalog
import com.acelerador.android.model.Report
import com.acelerador.android.model.Status
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable fun HistoryScreen(vm: DiagViewModel, modifier: Modifier) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf<Report?>(null) }
    var removing by remember { mutableStateOf<Report?>(null) }
    var message by remember { mutableStateOf("") }
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        val r = saving; saving = null
        if (uri != null && r != null) scope.launch {
            message = try {
                withContext(Dispatchers.IO) {
                    ctx.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(r.toText(vm.previousOf(r)).toByteArray()) }
                }
                "Relatório salvo."
            } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (e: Exception) { "Não foi possível salvar o relatório." }
        }
    }

    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp)) {
        item {
            Text("Histórico", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text("Guarda os 50 últimos diagnósticos, só neste celular.", Modifier.padding(bottom = 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (message.isNotEmpty()) Body(message)
            if (vm.history.isEmpty()) Note("Nenhum diagnóstico ainda.")
        }
        items(vm.history, key = { it.id }) { r ->
            val before = vm.previousOf(r)
            Section(r.date) {
                Body("OK: ${r.count(Status.OK)}   Atenção: ${r.count(Status.WARN)}   Problema: ${r.count(Status.PROBLEM)}")
                val diffs = r.sorted.mapNotNull { now -> Report.compare(now, before?.results?.get(now.id))?.let { "${Catalog.titles[now.id]}\n$it" } }
                if (diffs.isNotEmpty()) { Note("Comparado com ${before!!.date}:"); diffs.forEach { Body(it) } }
                Secondary("Salvar relatório") { saving = r; create.launch("acelerador-${r.date.replace(Regex("[/: ]"), "-")}.txt") }
                Secondary("Compartilhar") {
                    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, r.toText(before))
                    try { ctx.startActivity(Intent.createChooser(send, "Compartilhar relatório")) } catch (_: Exception) { message = "Nenhum app para compartilhar." }
                }
                Secondary("Apagar do histórico", enabled = !vm.running) { removing = r }
            }
        }
    }
    removing?.let { r ->
        AlertDialog(onDismissRequest = { removing = null }, title = { Text("Apagar o diagnóstico de ${r.date}?") },
            confirmButton = { TextButton({ vm.delete(r); removing = null }) { Text("Apagar") } },
            dismissButton = { TextButton({ removing = null }) { Text("Cancelar") } })
    }
}
