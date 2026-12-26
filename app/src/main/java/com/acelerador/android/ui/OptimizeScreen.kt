package com.acelerador.android.ui

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.acelerador.android.model.Fmt
import com.acelerador.android.optimize.Shell
import com.acelerador.android.optimize.SystemScreens

@Composable fun OptimizeScreen(vm: OptimizeViewModel, weight: WeightViewModel, modifier: Modifier) {
    val ctx = LocalContext.current
    var confirmOwn by remember { mutableStateOf(false) }
    var confirmTrim by remember { mutableStateOf(false) }

    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Text("Otimizar", Modifier.padding(bottom = 10.dp), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        if (vm.busy.isNotEmpty() || vm.result.isNotEmpty()) Section("Antes e depois") {
            Body(if (vm.busy.isNotEmpty()) vm.busy else vm.result)
        }
        Section("Liberar espaço") {
            Note("É o que mais ajuda quando o armazenamento está quase cheio. Para arquivos e apps, use a aba Pesando.")
            if (Build.VERSION.SDK_INT >= 30) {
                Primary("Limpar cache de todos os apps") {
                    if (weight.filesAccess) { vm.leaving("Limpeza de cache pelo Android"); if (!SystemScreens.clearAllCaches(ctx)) SystemScreens.storage(ctx) }
                    else SystemScreens.allFiles(ctx)
                }
                Note(if (weight.filesAccess) "O Android pergunta antes de limpar. O cache volta a crescer com o uso." else "O Android exige o acesso a todos os arquivos para abrir essa tela. O botão leva à permissão.")
            }
            Secondary("Abrir armazenamento do sistema") { vm.leaving("Depois da tela de armazenamento"); SystemScreens.storage(ctx) }
            Secondary("Limpar cache do Acelerador (${Fmt.bytes(vm.ownCache)})") { confirmOwn = true }
        }
        Section("Bateria e segundo plano") {
            Note("Deixe sem restrição só o que precisa avisar na hora, como mensagens e alarme.")
            Secondary("Uso de bateria por app") { vm.leaving("Depois da tela de bateria"); SystemScreens.battery(ctx) }
            Note("O Acelerador não fecha apps em massa. Eles reabrem sozinhos e gastam mais bateria.")
        }
        Section("Animações: ${vm.animScale}x") {
            Note("Em 0.5x, as telas abrem e fecham na metade do tempo. O processador não fica mais rápido.")
            if (vm.canAnimate) {
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                    listOf(0.5f, 0f, 1f).forEach { s -> Secondary("${s}x", Modifier.weight(1f)) { vm.setAnimation(s) } }
                }
                if (vm.canUndo) Secondary("Voltar ao que era antes") { vm.undoAnimation() }
            } else {
                Note("O Android não deixa apps comuns mudarem isso. Nas Opções do desenvolvedor, ajuste as 3 escalas de animação.")
                Secondary("Abrir Opções do desenvolvedor") { SystemScreens.developer(ctx) }
            }
        }
        Section("Avançado, com Shizuku (opcional)") {
            Note("O Shizuku é um app gratuito que dá permissões de ADB pela Depuração sem fio, sem root e sem cabo.")
            when (vm.shell) {
                Shell.State.NOT_INSTALLED -> Secondary("Instalar Shizuku") { SystemScreens.shizuku(ctx) }
                Shell.State.NOT_RUNNING -> { Note("Abra o Shizuku, faça o pareamento pela Depuração sem fio e toque em Iniciar."); Secondary("Abrir Shizuku") { SystemScreens.shizuku(ctx) } }
                Shell.State.NO_PERMISSION -> Secondary("Permitir o Acelerador no Shizuku") { vm.askShizuku() }
                Shell.State.READY -> {
                    val free = vm.busy.isEmpty()
                    if (!vm.canAnimate) Secondary("Liberar ajuste de animações", enabled = free) { vm.allowAnimation() }
                    Secondary("Recompilar apps", enabled = free) { vm.compile() }
                    Note("Ajuda mais depois de uma atualização do sistema. O Android costuma fazer isso sozinho durante a carga.")
                    Secondary("Limpar cache de todos os apps", enabled = free && weight.apps != null) { confirmTrim = true }
                    if (weight.apps == null) Note("Para listar o que será limpo, permita o Acesso ao uso na aba Pesando.")
                }
            }
        }
    }
    if (confirmOwn) ConfirmDelete(listOf("Pasta de cache do Acelerador (${Fmt.bytes(vm.ownCache)})"), vm.ownCache,
        onConfirm = { confirmOwn = false; vm.clearOwnCache() }, onDismiss = { confirmOwn = false })
    if (confirmTrim) {
        val list = weight.apps.orEmpty().filter { (it.cacheBytes ?: 0) > 0 }.sortedByDescending { it.cacheBytes }
        AlertDialog(onDismissRequest = { confirmTrim = false },
            title = { Text("Limpar o cache de todos os apps?") },
            text = {
                Column {
                    Text("${Fmt.bytes(list.sumOf { it.cacheBytes ?: 0 })} nos apps abaixo. Serviços do sistema sem ícone também são limpos. Contas e arquivos ficam.")
                    LazyColumn(Modifier.padding(top = 10.dp).heightIn(max = 320.dp)) { items(list) { Text("${it.label}: ${Fmt.bytes(it.cacheBytes ?: 0)}", Modifier.padding(vertical = 4.dp)) } }
                }
            },
            confirmButton = { TextButton({ confirmTrim = false; vm.trimCaches() }) { Text("Limpar") } },
            dismissButton = { TextButton({ confirmTrim = false }) { Text("Cancelar") } })
    }
}
