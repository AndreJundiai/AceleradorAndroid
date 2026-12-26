package com.acelerador.android.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import com.acelerador.android.model.Fmt
import com.acelerador.android.model.NOT_AVAILABLE
import com.acelerador.android.optimize.SystemScreens
import com.acelerador.android.weigh.AppWeight
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@Composable fun WeightScreen(vm: WeightViewModel, opt: OptimizeViewModel, modifier: Modifier) {
    var filesTab by rememberSaveable { mutableStateOf(false) }
    var openApp by remember { mutableStateOf<AppWeight?>(null) }
    var confirm by remember { mutableStateOf(false) }

    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp)) {
        item {
            Text("O que está pesando", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Row(Modifier.padding(vertical = 8.dp), Arrangement.spacedBy(8.dp)) {
                FilterChip(!filesTab, { filesTab = false }, { Text("Apps") })
                FilterChip(filesTab, { filesTab = true }, { Text("Arquivos") })
            }
        }
        if (filesTab) files(vm) { confirm = true } else apps(vm) { openApp = it }
    }
    openApp?.let { AppDialog(it, opt) { openApp = null } }
    if (confirm) ConfirmDelete(vm.chosen.map { (f, s) -> "${rel(f, vm.root)} (${Fmt.bytes(s.size)})" }, vm.chosen.values.sumOf { it.size },
        onConfirm = { confirm = false; vm.deleteChosen() }, onDismiss = { confirm = false })
}

// ---------------------------------------------------------------------- apps

private fun LazyListScope.apps(vm: WeightViewModel, open: (AppWeight) -> Unit) {
    if (!vm.usageAccess) {
        item {
            val ctx = LocalContext.current
            Section("Permissão: Acesso ao uso") {
                Note("Serve para saber quais apps você usa e quanto espaço e cache cada um ocupa. O Android só libera isso em uma tela própria. Nada sai do celular.")
                Primary("Abrir a tela da permissão") { SystemScreens.usageAccess(ctx) }
            }
        }
        return
    }
    item {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(bottom = 8.dp), Arrangement.spacedBy(8.dp)) {
            AppSort.entries.forEach { s -> FilterChip(vm.sort == s, { vm.sort = s }, { Text(s.label) }) }
        }
        if (vm.apps == null) Note("Lendo os apps")
        if (vm.appsError.isNotEmpty()) Body(vm.appsError)
    }
    if (vm.apps == null) return
    val list = vm.sorted()
    item {
        Note(when {
            list.isEmpty() -> "Nenhum app nesta lista."
            vm.sort == AppSort.USED -> "Tempo na tela nos últimos 7 dias. Toque em um app para agir."
            vm.sort == AppSort.FORGOTTEN -> "Instalados há mais de 30 dias e sem uso registrado nesse período. Mostra só apps com ícone."
            else -> "Mostra só apps com ícone na tela inicial. Toque em um app para agir."
        })
        Spacer(Modifier.size(8.dp))
    }
    items(list, key = { it.pkg }) { a -> AppRow(a, vm.sort) { open(a) } }
}

@Composable private fun AppRow(a: AppWeight, sort: AppSort, onClick: () -> Unit) {
    val ctx = LocalContext.current
    val icon by produceState<ImageBitmap?>(null, a.pkg) {
        value = withContext(Dispatchers.IO) { try { ctx.packageManager.getApplicationIcon(a.pkg).toBitmap(96, 96).asImageBitmap() } catch (_: Exception) { null } }
    }
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        icon?.let { Image(it, null, Modifier.size(40.dp)) } ?: Spacer(Modifier.size(40.dp))
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(a.label, fontWeight = FontWeight.Medium)
            Text(when (sort) {
                AppSort.USED -> "${Fmt.duration(a.foregroundMs)} de uso"
                AppSort.SIZE -> size(a.totalBytes)
                AppSort.CACHE -> "Cache: ${size(a.cacheBytes)}"
                AppSort.FORGOTTEN -> "${lastUse(a)}, ${size(a.totalBytes)}"
            }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun size(b: Long?) = b?.let { Fmt.bytes(it) } ?: NOT_AVAILABLE
private fun lastUse(a: AppWeight) = if (a.lastUsed <= 0) "sem uso registrado" else "último uso há ${(System.currentTimeMillis() - a.lastUsed) / AppWeight.DAY} dias"

@Composable private fun AppDialog(a: AppWeight, opt: OptimizeViewModel, close: () -> Unit) {
    val ctx = LocalContext.current
    AlertDialog(onDismissRequest = close, title = { Text(a.label) }, confirmButton = { TextButton(close) { Text("Fechar") } }, text = {
        Column {
            Text("Uso em 7 dias: ${Fmt.duration(a.foregroundMs)}\nEspaço: ${size(a.totalBytes)}\nCache: ${size(a.cacheBytes)}\n${lastUse(a).replaceFirstChar { it.uppercase() }}")
            Note("Um app não pode mexer em outro. Na tela do Android você limpa o cache, força a parada ou restringe a bateria. A diferença medida aparece na aba Otimizar quando você voltar.")
            Primary("Abrir tela do app") { close(); opt.leaving("Depois de abrir ${a.label}"); SystemScreens.appDetails(ctx, a.pkg) }
            if (!a.system) Secondary("Desinstalar") { close(); opt.leaving("Depois de desinstalar ${a.label}"); SystemScreens.uninstall(ctx, a.pkg) }
            else Note("App do sistema: na tela dele, use Desativar, se o fabricante permitir.")
        }
    })
}

// ---------------------------------------------------------------------- arquivos

private fun rel(f: File, root: File) = f.path.removePrefix(root.path + "/")

private fun LazyListScope.files(vm: WeightViewModel, delete: () -> Unit) {
    if (!vm.filesAccess) {
        item {
            val ctx = LocalContext.current
            val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { vm.refreshFilesAccess() }
            Section("Permissão: Acesso a todos os arquivos") {
                Note("Serve para achar arquivos grandes, duplicados e instaladores antigos. O app só apaga o que você marcar e confirmar.")
                Primary("Permitir") {
                    if (Build.VERSION.SDK_INT >= 30) SystemScreens.allFiles(ctx)
                    else ask.launch(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE))
                }
            }
        }
        return
    }
    item {
        Section("Busca de arquivos") {
            Note("Procura arquivos grandes, duplicados e descartáveis. Não entra na pasta Android, onde ficam os dados dos apps. Nada vem marcado.")
            if (vm.scanText.isNotEmpty()) Body(vm.scanText)
            if (vm.deleteResult.isNotEmpty()) Body(vm.deleteResult, MaterialTheme.colorScheme.primary)
            if (vm.scanning) Secondary("Cancelar") { vm.cancelScan() } else if (vm.scan != null) Secondary("Procurar de novo") { vm.startScan() } else Primary("Procurar arquivos") { vm.startScan() }
            if (vm.chosen.isNotEmpty()) Primary("Revisar e apagar (${vm.chosen.size})", onClick = delete)
        }
    }
    val scan = vm.scan ?: return
    if (!vm.scanning && scan.groups.isEmpty() && scan.bigFiles.isEmpty() && vm.copies.isEmpty()) item { Note("Nada encontrado.") }
    items(vm.copies, key = { "d" + it.files[0].path }) { g ->
        Section("Duplicados: ${g.files.size} cópias de ${Fmt.bytes(g.size)}") {
            Note("Conteúdo idêntico (SHA-256). Uma cópia sempre fica.")
            g.files.forEach { FileCheck(vm, it) }
        }
    }
    items(scan.groups, key = { "g" + it.category.name }) { g ->
        var all by remember { mutableStateOf(false) }
        Section("${g.category.title}: ${Fmt.bytes(g.bytes)}") {
            Note("${g.files.size} arquivos. ${g.category.hint}")
            val mark = g.files.filter { vm.canChoose(it) }
            val allChosen = g.files.isNotEmpty() && mark.all { it in vm.chosen } && mark.isNotEmpty()
            CheckRow("Marcar todos", allChosen, mark.isNotEmpty()) { on -> if (on) mark.forEach { if (vm.canChoose(it)) vm.toggle(it, true) } else vm.toggleAll(g.files, false) }
            (if (all) g.files.take(300) else g.files.take(5)).forEach { FileCheck(vm, it) }
            if (!all && g.files.size > 5) Secondary("Ver os outros ${minOf(g.files.size, 300) - 5}") { all = true }
            if (all && g.files.size > 300) Note("A lista completa aparece na confirmação.")
        }
    }
    if (scan.bigFiles.isNotEmpty()) item {
        Section("Arquivos com 100 MB ou mais") {
            Note("São seus vídeos, downloads e outros. Confira antes de marcar.")
            scan.bigFiles.forEach { FileCheck(vm, it) }
        }
    }
}

@Composable private fun FileCheck(vm: WeightViewModel, f: File) =
    CheckRow("${rel(f, vm.root)}\n${Fmt.bytes(f.length())}", f in vm.chosen, vm.canChoose(f)) { vm.toggle(f, it) }

@Composable private fun CheckRow(text: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(enabled) { onChange(!checked) }, verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked, null, Modifier.padding(end = 12.dp), enabled)
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable fun ConfirmDelete(lines: List<String>, bytes: Long, onConfirm: () -> Unit, onDismiss: () -> Unit) =
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text("Apagar ${lines.size} arquivos?") },
        text = {
            Column {
                Text("Total: ${Fmt.bytes(bytes)}. Não vai para a lixeira e não pode ser desfeito.")
                LazyColumn(Modifier.padding(top = 10.dp).heightIn(max = 320.dp)) { items(lines) { Text(it, Modifier.padding(vertical = 4.dp), style = MaterialTheme.typography.bodySmall) } }
            }
        },
        confirmButton = { TextButton(onConfirm) { Text("Apagar", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onDismiss) { Text("Cancelar") } })
