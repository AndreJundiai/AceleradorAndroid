package com.acelerador.android

import android.Manifest
import android.app.Activity
import android.app.StatusBarManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import com.acelerador.android.Ui.dp

class MainActivity : Activity() {

    private lateinit var ramText: TextView
    private lateinit var ramBar: ProgressBar
    private lateinit var diskText: TextView
    private lateinit var diskBar: ProgressBar
    private lateinit var tempText: TextView
    private lateinit var turboBtn: Button
    private lateinit var turboResult: TextView
    private lateinit var cleanStatus: TextView
    private lateinit var cleanResult: TextView
    private lateinit var tips: LinearLayout
    private lateinit var restoreBtn: Button
    private lateinit var animStatus: TextView
    private lateinit var animButtons: LinearLayout
    private lateinit var appsStatus: TextView
    private lateinit var shStatus: TextView
    private lateinit var shSetup: LinearLayout
    private lateinit var shFull: Button
    private lateinit var shLog: TextView
    private var fullRunning = false

    private val adbCommands by lazy {
        """
        adb shell pm grant $packageName android.permission.WRITE_SECURE_SETTINGS
        adb shell pm compile -a -m speed-profile -f
        adb shell cmd package bg-dexopt-job
        adb shell pm trim-caches 999G
        adb shell settings put global window_animation_scale 0.5
        adb shell settings put global transition_animation_scale 0.5
        adb shell settings put global animator_duration_scale 0.5
        """.trimIndent()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(buildUi())
    }

    private val shizukuListener = rikka.shizuku.Shizuku.OnRequestPermissionResultListener { _, _ -> runOnUiThread { refresh() } }
    private val shizukuBinder = rikka.shizuku.Shizuku.OnBinderReceivedListener { runOnUiThread { refresh() } }

    override fun onStart() {
        super.onStart()
        try {
            rikka.shizuku.Shizuku.addRequestPermissionResultListener(shizukuListener)
            rikka.shizuku.Shizuku.addBinderReceivedListenerSticky(shizukuBinder)
        } catch (_: Throwable) { }
    }

    override fun onStop() {
        super.onStop()
        try {
            rikka.shizuku.Shizuku.removeRequestPermissionResultListener(shizukuListener)
            rikka.shizuku.Shizuku.removeBinderReceivedListener(shizukuBinder)
        } catch (_: Throwable) { }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    // ------------------------------------------------------------------ interface

    private fun buildUi(): android.view.View {
        val col = Ui.column(this)

        col.addView(Ui.text(this, "⚡ Acelerador", 30f, Ui.ACCENT, bold = true))
        col.addView(Ui.text(this, "Otimização real, sem anúncios e sem nada rodando escondido.", 14f, Ui.SUB).apply {
            setPadding(0, dp(2), 0, dp(18))
        })

        // --- Status
        col.addView(Ui.card(this, "Estado do aparelho").apply {
            ramText = Ui.text(context, "", 14f, Ui.TEXT).also { addView(it) }
            ramBar = Ui.bar(context).also { addView(it) }
            diskText = Ui.text(context, "", 14f, Ui.TEXT).apply { setPadding(0, dp(8), 0, 0) }.also { addView(it) }
            diskBar = Ui.bar(context).also { addView(it) }
            tempText = Ui.text(context, "", 14f, Ui.TEXT).apply { setPadding(0, dp(8), 0, 0) }.also { addView(it) }
        })

        // --- O que ajuda agora
        col.addView(Ui.card(this, "O que mais ajuda agora").apply {
            tips = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            addView(tips)
        })

        // --- Turbo
        col.addView(Ui.card(this, "Turbo de memória",
            "Fecha os apps que ficaram parados em segundo plano e libera RAM para o que você está usando agora.").apply {
            turboBtn = Ui.button(context, "⚡  TURBO AGORA", primary = true) { runTurbo() }.apply {
                textSize = 18f
                setPadding(dp(14), dp(18), dp(14), dp(18))
            }
            addView(turboBtn)
            turboResult = Ui.text(context, "", 14f, Ui.ACCENT).apply { gravity = Gravity.CENTER; setPadding(0, dp(10), 0, 0) }
            addView(turboResult)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                addView(Ui.button(context, "Adicionar botão Turbo nas Configurações rápidas") { addTile() })
            }
        })

        // --- Shizuku (modo máximo sem cabo)
        col.addView(Ui.card(this, "🚀 Otimização completa (sem cabo)",
            "Recompila todos os apps para abrirem mais rápido, limpa o cache de tudo, faz a manutenção do " +
                "armazenamento e acelera as animações. Usa o app gratuito Shizuku, ativado pela Depuração sem fio.").apply {
            shStatus = Ui.text(context, "", 13f, Ui.SUB).also { addView(it) }
            shSetup = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            addView(shSetup)
            shFull = Ui.button(context, "🚀  OTIMIZAÇÃO COMPLETA", primary = true) { runFull() }.apply {
                textSize = 17f
                setPadding(dp(14), dp(16), dp(14), dp(16))
            }
            addView(shFull)
            shLog = Ui.text(context, "", 12.5f, Ui.TEXT).apply {
                typeface = android.graphics.Typeface.MONOSPACE
                setPadding(0, dp(10), 0, 0)
            }
            addView(shLog)
        })

        // --- Limpeza
        col.addView(Ui.card(this, "Limpeza de armazenamento",
            "Armazenamento cheio deixa o Android lento. Mantenha pelo menos 15% livre.").apply {
            cleanStatus = Ui.text(context, "", 13f, Ui.SUB)
            addView(Ui.button(context, "🧹  Limpar cache de TODOS os apps", primary = true) { clearAllCaches() })
            addView(Ui.button(context, "🔍  Procurar lixo e arquivos grandes") { scanJunk() })
            addView(Ui.button(context, "Abrir armazenamento do sistema") {
                open(Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS))
            })
            addView(cleanStatus.apply { setPadding(0, dp(10), 0, 0) })
            cleanResult = Ui.text(context, "", 14f, Ui.ACCENT).also { addView(it) }
        })

        // --- Animações
        col.addView(Ui.card(this, "Velocidade das animações",
            "Reduzir as animações faz tudo abrir e fechar mais rápido — é a melhoria mais perceptível no dia a dia.").apply {
            animStatus = Ui.text(context, "", 13f, Ui.SUB)
            addView(animStatus)
            animButtons = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            animButtons.addView(Ui.row(context,
                Ui.button(context, "0.5x  (rápido)", primary = true) { setAnim(0.5f) },
                Ui.button(context, "Desligar") { setAnim(0f) },
                Ui.button(context, "Normal") { setAnim(1f) },
            ))
            animButtons.addView(Ui.button(context, "Desligar buscas Wi-Fi/Bluetooth em segundo plano") {
                toast(if (Optimizer.disableBackgroundScans(this@MainActivity)) "Buscas desligadas. A localização pode ficar menos precisa em lugares fechados." else "Sem permissão")
                refresh()
            })
            addView(animButtons)
            restoreBtn = Ui.button(context, "↩  Desfazer ajustes do sistema") {
                if (Optimizer.hasSecureSettings(this@MainActivity) && Saved.restore(this@MainActivity))
                    toast("Animações e buscas voltaram ao que eram")
                else toast("Sem permissão para mudar os ajustes")
                refresh()
            }
            addView(restoreBtn)
            addView(Ui.button(context, "Abrir Opções do desenvolvedor") {
                open(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))
            })
        })

        // --- Apps esquecidos
        col.addView(Ui.card(this, "Apps esquecidos",
            "Apps que você não abre há mais de 30 dias continuam ocupando espaço, RAM e rodando em segundo plano.").apply {
            appsStatus = Ui.text(context, "", 13f, Ui.SUB)
            addView(appsStatus)
            addView(Ui.button(context, "📦  Ver apps sem uso") {
                if (Optimizer.hasUsageAccess(this@MainActivity)) startActivity(Intent(context, AppsActivity::class.java))
                else {
                    toast("Ative o Acelerador na lista de \"Acesso ao uso\"")
                    open(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
                }
            })
        })

        // --- Bateria / sistema
        col.addView(Ui.card(this, "Bateria e sistema",
            "Apps com bateria \"irrestrita\" ficam acordando o celular. Deixe só os essenciais (mensagens, alarme).").apply {
            addView(Ui.button(context, "Otimização de bateria dos apps") {
                open(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            })
            addView(Ui.button(context, "Economia de bateria") { open(Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS)) })
            addView(Ui.button(context, "Atualizações do sistema") { open(Intent("android.settings.SYSTEM_UPDATE_SETTINGS")) })
        })

        // --- ADB
        col.addView(Ui.card(this, "Modo máximo (pelo computador)",
            "Uma única vez, com o celular no cabo USB e a Depuração USB ligada. Recompila todos os apps para rodarem mais " +
                "rápido, limpa o cache de tudo e libera os ajustes de animação acima.").apply {
            addView(Ui.text(context, adbCommands, 11.5f, Ui.TEXT).apply {
                typeface = android.graphics.Typeface.MONOSPACE
                background = Ui.rounded(Ui.BG, dp(10).toFloat())
                setPadding(dp(12), dp(12), dp(12), dp(12))
                setTextIsSelectable(true)
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) }
            })
            addView(Ui.button(context, "Copiar comandos") {
                getSystemService(ClipboardManager::class.java)
                    .setPrimaryClip(ClipData.newPlainText("adb", adbCommands))
                toast("Comandos copiados")
            })
        })

        return Ui.screen(this, col)
    }

    // ------------------------------------------------------------------ ações

    private fun refresh() {
        val m = Optimizer.memory(this)
        ramText.text = "RAM: ${Optimizer.fmt(m.availBytes)} livres de ${Optimizer.fmt(m.totalBytes)}  (${m.usedPercent}% em uso)"
        Ui.setBar(ramBar, m.usedPercent)

        val d = Optimizer.storage()
        diskText.text = "Armazenamento: ${Optimizer.fmt(d.freeBytes)} livres de ${Optimizer.fmt(d.totalBytes)}  (${d.usedPercent}% em uso)"
        Ui.setBar(diskBar, d.usedPercent)

        val t = Optimizer.batteryTemp(this)
        tempText.text = when {
            t == null -> ""
            t >= 42 -> "Bateria: %.1f °C — quente! O Android reduz a velocidade para esfriar.".format(t)
            t >= 38 -> "Bateria: %.1f °C — morna".format(t)
            else -> "Bateria: %.1f °C — ok".format(t)
        }
        tempText.setTextColor(if (t != null && t >= 42) Ui.BAD else if (t != null && t >= 38) Ui.WARN else Ui.TEXT)

        cleanStatus.text = if (Optimizer.hasAllFilesAccess(this)) "Permissão de arquivos: ✔ concedida"
        else "Precisa da permissão \"Acesso a todos os arquivos\" (pedida ao tocar)."

        val secure = Optimizer.hasSecureSettings(this)
        animStatus.text = if (secure) "Escala atual: ${Optimizer.animationScale(this)}x  •  Permissão: ✔"
        else "Escala atual: ${Optimizer.animationScale(this)}x. Para mudar com um toque, faça a Otimização completa " +
            "(Shizuku) acima ou o Modo máximo pelo computador. Ou ajuste à mão em Opções do desenvolvedor → Escala de animação."
        animButtons.alpha = if (secure) 1f else 0.4f

        restoreBtn.visibility = if (secure && Saved.hasSnapshot(this)) android.view.View.VISIBLE else android.view.View.GONE
        refreshTips(m, d, t)
        refreshShizuku()

        appsStatus.text = if (Optimizer.hasUsageAccess(this)) "Permissão de uso: ✔" else "Precisa da permissão \"Acesso ao uso\"."
    }

    /** Só mostra dicas que valem para o estado atual do aparelho. */
    private fun refreshTips(m: Optimizer.Mem, d: Optimizer.Disk, temp: Float?) {
        tips.removeAllViews()
        fun tip(text: String, action: String? = null, run: () -> Unit = {}) {
            tips.addView(Ui.text(this, "• $text", 14f, Ui.TEXT).apply { setPadding(0, dp(8), 0, 0) })
            if (action != null) tips.addView(Ui.button(this, action) { run() })
        }
        if (d.usedPercent >= 85) tip("Armazenamento ${d.usedPercent}% cheio. É o que mais deixa o Android lento.", "Liberar espaço") { scanJunk() }
        if (temp != null && temp >= 42) tip("Celular quente. Tire da carga ou feche o jogo e espere esfriar.")
        val days = android.os.SystemClock.elapsedRealtime() / Optimizer.DAY
        if (days >= 7) tip("Ligado há $days dias sem reiniciar. Reinicie o celular.")
        if (m.lowMemory) tip("Pouca memória livre.", "Usar o Turbo") { runTurbo() }
        if (Optimizer.animationScale(this) >= 1f) {
            if (Optimizer.hasSecureSettings(this)) tip("Animações na velocidade normal.", "Usar 0.5x") { setAnim(0.5f) }
            else tip("Animações na velocidade normal. Mude para 0.5x nas Opções do desenvolvedor.", "Abrir opções") {
                open(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))
            }
        }
        if (tips.childCount == 0) tip("✔ Nada urgente. O celular está em bom estado.")
    }

    private fun runTurbo() {
        if (!turboBtn.isEnabled) return
        turboBtn.isEnabled = false
        turboBtn.text = "Otimizando…"
        turboResult.text = ""
        Thread {
            val r = Optimizer.boost(this)
            runOnUiThread {
                turboBtn.isEnabled = true
                turboBtn.text = "⚡  TURBO AGORA"
                turboResult.text = (if (r.freedBytes < 10L shl 20) "✔ A memória já estava boa, quase nada a liberar\n"
                    else "✔ ${Optimizer.fmt(r.freedBytes)} de RAM liberados\n") +
                    "Agora: ${Optimizer.fmt(r.after.availBytes)} livres"
                refresh()
            }
        }.start()
    }

    private fun refreshShizuku() {
        val st = Shell.state(this)
        shSetup.removeAllViews()
        shFull.visibility = if (st == Shell.State.READY) android.view.View.VISIBLE else android.view.View.GONE
        when (st) {
            Shell.State.READY -> shStatus.text = if (fullRunning) "Otimizando… mantenha esta tela aberta." else "Shizuku: ✔ ativo"
            Shell.State.NOT_INSTALLED -> {
                shStatus.text = "Passo 1 de 3: instale o Shizuku (gratuito)."
                shSetup.addView(Ui.button(this, "Instalar Shizuku", primary = true) {
                    try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=${Shell.SHIZUKU_PKG}"))) }
                    catch (_: Exception) { open(Intent(Intent.ACTION_VIEW, Uri.parse("https://shizuku.rikka.app/download/"))) }
                })
            }
            Shell.State.NOT_RUNNING -> {
                shStatus.text = "Passo 2 de 3: inicie o Shizuku.\n" +
                    "1) Conecte-se a um Wi-Fi.\n" +
                    "2) Abra o Shizuku → \"Iniciar via Depuração sem fio\" → \"Parear\".\n" +
                    "3) Ative a Depuração sem fio em Opções do desenvolvedor → toque em \"Parear dispositivo com código\" " +
                    "e digite o código na notificação do Shizuku.\n" +
                    "4) Volte ao Shizuku e toque em \"Iniciar\".\n" +
                    "Depois de reiniciar o celular, só é preciso tocar em \"Iniciar\" de novo."
                shSetup.addView(Ui.row(this,
                    Ui.button(this, "Abrir Shizuku", primary = true) {
                        packageManager.getLaunchIntentForPackage(Shell.SHIZUKU_PKG)?.let { open(it) }
                    },
                    Ui.button(this, "Opções do desenv.") { open(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)) },
                ))
            }
            Shell.State.NO_PERMISSION -> {
                shStatus.text = "Passo 3 de 3: permita o Acelerador no Shizuku."
                shSetup.addView(Ui.button(this, "Permitir", primary = true) { Shell.requestPermission() })
            }
        }
    }

    private fun runFull() {
        if (fullRunning) return
        val bat = getSystemService(android.os.BatteryManager::class.java)
        if (bat.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY) in 0..29 && !bat.isCharging) {
            toast("Bateria abaixo de 30%. Ponha na carga: a recompilação gasta bastante.")
            return
        }
        fullRunning = true
        shFull.isEnabled = false
        shFull.text = "Otimizando…"
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        shLog.text = ""
        val freeBefore = Optimizer.storage().freeBytes
        val ramBefore = Optimizer.memory(this).availBytes
        Thread {
            val start = System.currentTimeMillis()
            fun log(s: String) = runOnUiThread { shLog.append(s + "\n") }
            fun step(title: String, cmd: String, ignoreFail: Boolean = false) {
                log("• $title…")
                val r = Shell.run(cmd)
                log(if (r.ok) "  ✔ ok" else if (ignoreFail) "  – não suportado neste aparelho" else "  ✖ ${r.out.take(160)}")
            }
            Saved.snapshot(this)
            step("Liberando ajustes do sistema para o Acelerador",
                "pm grant $packageName android.permission.WRITE_SECURE_SETTINGS")
            step("Animações 0.5x",
                "settings put global window_animation_scale 0.5 && settings put global transition_animation_scale 0.5 && " +
                    "settings put global animator_duration_scale 0.5")
            step("Desligando buscas Wi-Fi/Bluetooth em segundo plano",
                "settings put global wifi_scan_always_enabled 0 && settings put global ble_scan_always_enabled 0")
            step("Encerrando processos em segundo plano", "am kill-all")
            step("Limpando o cache de todos os apps", "pm trim-caches 999G")
            step("Manutenção do armazenamento (TRIM)", "sm idle-maint run", ignoreFail = true)
            log("• Recompilando todos os apps para velocidade…\n  (pode levar de 5 a 20 minutos — não feche esta tela)")
            val c = Shell.run("pm compile -a -m speed-profile -f")
            val fails = c.out.lines().count { it.contains("Failure", true) }
            log(if (c.ok) "  ✔ ok" + (if (fails > 0) " ($fails apps ignorados)" else "") else "  ✖ ${c.out.take(160)}")
            step("Otimização final do ART", "cmd package bg-dexopt-job", ignoreFail = true)

            val mins = (System.currentTimeMillis() - start) / 60000
            val freed = (Optimizer.storage().freeBytes - freeBefore).coerceAtLeast(0)
            val ram = (Optimizer.memory(this).availBytes - ramBefore).coerceAtLeast(0)
            log("\n✅ Concluído em ${mins} min • ${Optimizer.fmt(freed)} de armazenamento e " +
                "${Optimizer.fmt(ram)} de RAM liberados.\nReinicie o celular para aproveitar tudo.")
            runOnUiThread {
                fullRunning = false
                shFull.isEnabled = true
                shFull.text = "🚀  OTIMIZAÇÃO COMPLETA"
                window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                refresh()
            }
        }.start()
    }

    private fun ensureFiles(): Boolean {
        if (Optimizer.hasAllFilesAccess(this)) return true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            toast("Ative \"Permitir acesso para gerenciar todos os arquivos\"")
            open(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")))
        } else {
            requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE, Manifest.permission.READ_EXTERNAL_STORAGE), 1)
        }
        return false
    }

    private fun clearAllCaches() {
        val intent = Optimizer.clearAllCachesIntent()
        if (intent == null) {
            toast("Nesta versão do Android: Armazenamento → Dados em cache")
            open(Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS))
            return
        }
        if (!ensureFiles()) return
        cacheFreeBefore = Optimizer.storage().freeBytes
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(intent, REQ_CLEAR_CACHE)
        } catch (e: Exception) {
            toast("Não suportado neste aparelho: abrindo armazenamento")
            open(Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS))
        }
    }

    private var cacheFreeBefore = 0L

    @Deprecated("Activity API")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_CLEAR_CACHE) {
            val gained = Optimizer.storage().freeBytes - cacheFreeBefore
            cleanResult.text = if (resultCode == RESULT_OK)
                "✔ Cache de todos os apps limpo • ${Optimizer.fmt(gained.coerceAtLeast(0))} liberados"
            else "Limpeza cancelada."
            refresh()
        }
    }

    private fun scanJunk() {
        if (ensureFiles()) startActivity(Intent(this, CleanActivity::class.java))
    }

    private fun setAnim(scale: Float) {
        if (!Optimizer.hasSecureSettings(this)) {
            toast("Primeiro rode o comando ADB de permissão (veja Modo máximo)")
            return
        }
        if (Optimizer.setAnimationScale(this, scale)) toast("Animações: ${scale}x")
        refresh()
    }

    private fun addTile() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        getSystemService(StatusBarManager::class.java).requestAddTileService(
            ComponentName(this, TurboTileService::class.java),
            "Turbo",
            Icon.createWithResource(this, R.drawable.ic_bolt),
            mainExecutor,
        ) { }
    }

    private fun open(i: Intent) {
        try { startActivity(i) } catch (_: Exception) {
            try { startActivity(Intent(Settings.ACTION_SETTINGS)) } catch (_: Exception) { }
        }
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    companion object {
        private const val REQ_CLEAR_CACHE = 42
    }
}
