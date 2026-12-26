package com.acelerador.android.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewmodel.compose.viewModel

enum class Tab(val label: String, val icon: String) {
    DIAG("Diagnóstico", "🩺"), WEIGHT("Pesando", "⚖️"), OPTIMIZE("Otimizar", "🔧"), HISTORY("Histórico", "📋")
}

@Composable fun AceleradorApp() {
    val diag: DiagViewModel = viewModel()
    val weight: WeightViewModel = viewModel()
    val optimize: OptimizeViewModel = viewModel()
    val diagList = rememberLazyListState() // fica aqui para a lista não voltar ao topo depois de um teste guiado
    var tab by rememberSaveable { mutableStateOf(Tab.DIAG) }

    // Ao voltar das telas do sistema: relê permissões e compara antes e depois.
    LifecycleResumeEffect(Unit) {
        optimize.returned()
        weight.refreshApps()
        weight.refreshFilesAccess()
        onPauseOrDispose { }
    }

    MaterialTheme(colorScheme = AppColors) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            val test = diag.guided
            if (test != null) {
                GuidedScreen(test, diag.report?.results?.get(test.id), onAnswer = { diag.answer(test, it) }, onClose = { diag.guided = null })
                return@Surface
            }
            BackHandler(tab != Tab.DIAG) { tab = Tab.DIAG }
            Scaffold(containerColor = MaterialTheme.colorScheme.background, bottomBar = {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                    Tab.entries.forEach { t ->
                        NavigationBarItem(tab == t, onClick = { tab = t }, icon = { Text(t.icon) }, label = { Text(t.label, maxLines = 1) })
                    }
                }
            }) { pad ->
                val m = Modifier.padding(pad)
                when (tab) {
                    Tab.DIAG -> DiagScreen(diag, diagList, m)
                    Tab.WEIGHT -> WeightScreen(weight, optimize, m)
                    Tab.OPTIMIZE -> OptimizeScreen(optimize, weight, m)
                    Tab.HISTORY -> HistoryScreen(diag, m)
                }
            }
        }
    }
}
