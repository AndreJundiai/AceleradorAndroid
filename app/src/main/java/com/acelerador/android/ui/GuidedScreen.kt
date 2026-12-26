package com.acelerador.android.ui

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.acelerador.android.diag.Hardware
import com.acelerador.android.model.CheckResult
import com.acelerador.android.model.Guided
import com.acelerador.android.model.Rules
import com.acelerador.android.optimize.SystemScreens
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs

@Composable fun GuidedScreen(test: Guided, result: CheckResult?, onAnswer: (Boolean) -> Unit, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val hw = remember { Hardware(ctx.applicationContext) }
    val attempts = result?.attempts.orEmpty()
    var round by remember { mutableIntStateOf(0) }           // recomeça o teste a cada resposta
    var ready by remember(round) { mutableStateOf(false) }   // só libera a resposta depois do teste
    var full by remember(round) { mutableStateOf(false) }
    // No teste de toque, arrastar da borda vale como "voltar" para o Android: ali só o botão Terminar sai.
    BackHandler { if (!full) onClose() else if (test != Guided.TOUCH) full = false }

    if (full) {
        Immersive()
        if (test == Guided.SCREEN) ColorTest { full = false; ready = true } else TouchTest { full = false; ready = true }
        return
    }
    Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Text("Teste: ${test.title}", Modifier.padding(bottom = 12.dp), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Section("Como fazer") {
            androidx.compose.runtime.key(round) {
                when (test) {
                    Guided.ACCEL -> SensorTest(hw, test, "Incline e balance o celular. Os números precisam mudar junto.", "m/s²") { ready = true }
                    Guided.GYRO -> SensorTest(hw, test, "Gire o celular. Parado, os números ficam perto de zero. Girando, mudam.", "rad/s") { ready = true }
                    Guided.MAGNET -> SensorTest(hw, test, "Gire o celular deitado. Os números precisam mudar.", "µT") { ready = true }
                    Guided.LIGHT -> SensorTest(hw, test, "Cubra o topo da tela e depois aponte para a luz. O número precisa mudar.", "lux") { ready = true }
                    Guided.PROX -> SensorTest(hw, test, "Aproxime e afaste a mão do topo da tela. O número precisa mudar.", "cm") { ready = true }
                    Guided.SCREEN -> { Note("A tela inteira ficará em 5 cores. Toque para passar. Procure pontos, linhas ou manchas."); Primary("Começar") { full = true } }
                    Guided.TOUCH -> { Note("Passe o dedo até pintar todos os quadrados. Nas bordas, arraste de cima para baixo. Se algum não pintar, toque em Terminar."); Primary("Começar") { full = true } }
                    Guided.SOUND -> SoundTest(hw) { ready = true }
                    Guided.MIC -> MicTest(hw) { ready = true }
                    Guided.CAMERA -> CameraTest { ready = true }
                    Guided.VIBRATION -> { Note("O celular deve vibrar duas vezes."); Primary("Vibrar") { hw.vibrate(); ready = true } }
                    Guided.WIFI -> RadioTest("Conecte a uma rede Wi-Fi e volte. Deve aparecer Conectado.", { hw.wifiStatus() }, { SystemScreens.wifi(ctx) }) { ready = true }
                    Guided.BLUETOOTH -> RadioTest("Ligue o Bluetooth, conecte um fone ou acessório e volte.", { hw.bluetoothStatus() }, { SystemScreens.bluetooth(ctx) }) { ready = true }
                }
            }
        }
        Section("Funcionou?") {
            if (!ready) Note("Faça o teste acima para liberar a resposta.")
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
                Secondary("Não funcionou", Modifier.weight(1f), ready) { onAnswer(false); round++ }
                Secondary("Funcionou", Modifier.weight(1f), ready) { onAnswer(true); round++ }
            }
            if (attempts.isNotEmpty()) {
                Note("Últimas respostas: " + attempts.takeLast(Rules.RUNS).joinToString(", ") { if (it) "funcionou" else "falhou" })
                if (result != null) ResultRow("Resultado", result, null)
            }
        }
        Secondary("Voltar") { onClose() }
    }
}

@Composable private fun SensorTest(hw: Hardware, test: Guided, how: String, unit: String, ready: () -> Unit) {
    val ctx = LocalContext.current
    val sensor = remember { hw.sensor(test) }
    var values by remember { mutableStateOf<FloatArray?>(null) }
    var first by remember { mutableStateOf<FloatArray?>(null) }
    var changed by remember { mutableStateOf(false) }
    Note(how)
    if (sensor == null) { Body("Não disponível neste aparelho"); return }
    DisposableEffect(sensor) {
        val sm = ctx.getSystemService(SensorManager::class.java)
        val listener = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                val v = e.values.copyOf(if (e.values.size >= 3 && test != Guided.LIGHT && test != Guided.PROX) 3 else 1)
                values = v
                val f = first ?: v.also { first = it }
                if (v.indices.any { abs(v[it] - f[it]) > if (test == Guided.GYRO) 0.3f else 1f }) changed = true
            }
            override fun onAccuracyChanged(s: Sensor?, a: Int) = Unit
        }
        val ok = sm.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
        if (!ok) values = null
        onDispose { sm.unregisterListener(listener) }
    }
    androidx.compose.runtime.LaunchedEffect(Unit) { kotlinx.coroutines.delay(3000); ready() }
    Text(values?.joinToString("   ") { String.format(Locale("pt", "BR"), "%.2f", it) }?.plus(" $unit") ?: "Nenhuma leitura recebida ainda",
        Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleLarge)
    Body(if (changed) "Mudança detectada pelo app." else "Nenhuma mudança detectada até agora.")
}

/** Esconde as barras: sem isso, arrastar na borda aciona os gestos do Android e sai do teste. */
@Composable private fun Immersive() {
    val view = LocalView.current
    val window = (LocalContext.current as? Activity)?.window ?: return
    DisposableEffect(Unit) {
        val bars = WindowCompat.getInsetsController(window, view)
        bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars.hide(WindowInsetsCompat.Type.systemBars())
        onDispose { bars.show(WindowInsetsCompat.Type.systemBars()) }
    }
}

@Composable private fun ColorTest(done: () -> Unit) {
    val colors = listOf(Color.Red, Color.Green, Color.Blue, Color.White, Color.Black)
    var i by remember { mutableIntStateOf(0) }
    Box(Modifier.fillMaxSize().background(colors[i]).clickable { if (i < colors.lastIndex) i++ else done() }) {
        if (i == 0) Text("Toque para trocar de cor", Modifier.align(Alignment.Center), color = Color.White)
    }
}

@Composable private fun TouchTest(done: () -> Unit) {
    val cols = 6; val rows = 11
    var painted by remember { mutableStateOf(emptySet<Int>()) }
    var finished by remember { mutableStateOf(false) }
    val green = MaterialTheme.colorScheme.primary
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Canvas(Modifier.fillMaxSize().systemGestureExclusion().pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) for (c in awaitPointerEvent().changes) {
                    if (c.pressed) {
                        // Inclui os pontos intermediários para um gesto rápido não deixar buracos.
                        val from = if (c.previousPressed) c.previousPosition else c.position
                        for (step in 0..10) {
                            val p = from + (c.position - from) * (step / 10f)
                            val x = (p.x / size.width * cols).toInt(); val y = (p.y / size.height * rows).toInt()
                            if (x in 0 until cols && y in 0 until rows) painted = painted + (y * cols + x)
                        }
                        if (painted.size == cols * rows && !finished) { finished = true; done() }
                    }
                    c.consume()
                }
            }
        }) {
            val w = size.width / cols; val h = size.height / rows
            for (y in 0 until rows) for (x in 0 until cols) drawRect(
                if (y * cols + x in painted) green else Color(0xFF2A313C), Offset(x * w + 2, y * h + 2), Size(w - 4, h - 4))
        }
        Button({ if (!finished) { finished = true; done() } }, Modifier.align(Alignment.Center)) { Text("Terminar (${painted.size} de ${cols * rows})") }
    }
}

@Composable private fun SoundTest(hw: Hardware, ready: () -> Unit) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    Note("Aumente o volume de mídia. Toca um tom à esquerda e outro à direita. Em celular com um alto-falante só, os dois saem do mesmo lugar.")
    Primary(if (busy) "Tocando" else "Tocar som", !busy) {
        busy = true
        scope.launch {
            error = try { hw.playTones(); "" } catch (e: CancellationException) { throw e } catch (e: Exception) { "O sistema recusou o áudio: ${e.message}" }
            busy = false; ready()
        }
    }
    if (error.isNotEmpty()) Body(error)
}

@Composable private fun MicTest(hw: Hardware, ready: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    fun start() {
        busy = true
        scope.launch {
            try {
                state = "Gravando por 3 segundos. Fale agora."
                val pcm = hw.record()
                val peak = pcm.maxOf { abs(it.toInt()) }
                val level = if (peak == 0) "Só silêncio total. Outro app ou a privacidade do Android pode ter bloqueado o microfone."
                    else "Volume máximo captado: ${peak * 100 / 32768}% da escala."
                state = "$level\nTocando a gravação."
                hw.playRecording(pcm)
                state = "$level\nVocê ouviu sua voz?"
                ready()
            } catch (e: CancellationException) { throw e
            } catch (e: Exception) { state = "Não foi possível gravar: ${e.message}. Feche outros apps que usam o microfone."; ready()
            } finally { busy = false }
        }
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) start() else state = "Sem a permissão, o microfone fica como Não testado."
    }
    Note("O app grava 3 segundos e toca de volta. Por isso pede a permissão do microfone. O áudio fica só na memória e não é salvo nem enviado.")
    Primary(if (busy) "Testando" else "Gravar 3 segundos", !busy) {
        if (ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) start() else ask.launch(Manifest.permission.RECORD_AUDIO)
    }
    if (state.isNotEmpty()) Body(state)
}

@Composable private fun CameraTest(ready: () -> Unit) {
    var photo by remember { mutableStateOf<Bitmap?>(null) }
    var state by remember { mutableStateOf("") }
    val take = rememberLauncherForActivityResult(ActivityResultContracts.TakePicturePreview()) {
        photo = it
        state = if (it == null) "Nenhuma foto recebida." else "Foto recebida em baixa resolução. Ela não é salva."
        ready()
    }
    Note("Abre o app de câmera do celular, sem precisar de permissão. Teste a câmera de trás e a da frente e veja foco, manchas e cor.")
    Primary("Abrir câmera") {
        try { take.launch(null) } catch (_: ActivityNotFoundException) { state = "Nenhum app de câmera encontrado." }
        catch (_: SecurityException) { state = "O sistema não deixou abrir a câmera." }
    }
    if (state.isNotEmpty()) Body(state)
    photo?.let { Image(it.asImageBitmap(), "Foto do teste", Modifier.padding(top = 10.dp).fillMaxWidth().heightIn(max = 260.dp)) }
}

@Composable private fun RadioTest(how: String, status: () -> String, open: () -> Unit, ready: () -> Unit) {
    var text by remember { mutableStateOf(status()) }
    LifecycleResumeEffect(Unit) { text = status(); onPauseOrDispose { } }
    Note(how)
    Body(text)
    Primary("Abrir configurações") { open(); ready() }
    Secondary("Atualizar") { text = status(); ready() }
}
