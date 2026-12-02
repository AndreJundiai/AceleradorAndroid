package com.acelerador.android

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.acelerador.android.Ui.dp

/** Lista os apps que você não usa há 30+ dias, do maior para o menor, para desinstalar ou desativar. */
class AppsActivity : Activity() {

    private lateinit var list: LinearLayout
    private lateinit var header: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(28), dp(16), dp(32))
        }
        col.addView(Ui.text(this, "📦 Apps esquecidos", 26f, Ui.ACCENT, bold = true))
        header = Ui.text(this, "Analisando…", 14f, Ui.SUB).apply { setPadding(0, dp(4), 0, dp(14)) }
        col.addView(header)
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(list)
        setContentView(ScrollView(this).apply { setBackgroundColor(Ui.BG); addView(col) })
    }

    override fun onResume() {
        super.onResume()
        load()
    }

    private fun load() {
        Thread {
            val apps = Optimizer.forgottenApps(this)
            runOnUiThread { render(apps) }
        }.start()
    }

    private fun render(apps: List<Optimizer.AppEntry>) {
        list.removeAllViews()
        if (apps.isEmpty()) {
            header.text = "✔ Nenhum app esquecido. Tudo que está instalado está sendo usado."
            return
        }
        val total = apps.sumOf { it.sizeBytes }
        header.text = "${apps.size} apps sem uso há 30+ dias ocupando ${Optimizer.fmt(total)}.\n" +
            "Desinstale o que não precisa. Se for um app do fabricante, use \"Detalhes\" → Desativar."
        val now = System.currentTimeMillis()
        for (a in apps) {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = Ui.rounded(Ui.CARD, dp(16).toFloat())
                setPadding(dp(14), dp(12), dp(14), dp(12))
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) }
            }
            val icon = ImageView(this).apply {
                try { setImageDrawable(packageManager.getApplicationIcon(a.pkg)) } catch (_: Exception) { }
            }
            val days = if (a.lastUsed == 0L) "Sem uso nos últimos meses" else "Último uso há ${(now - a.lastUsed) / Optimizer.DAY} dias"
            val info = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                addView(Ui.text(context, a.label, 16f, Ui.TEXT, bold = true))
                addView(Ui.text(context, "$days • ${Optimizer.fmt(a.sizeBytes)}", 13f, Ui.SUB))
            }
            card.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(icon, LinearLayout.LayoutParams(dp(42), dp(42)).apply { rightMargin = dp(12) })
                addView(info, LinearLayout.LayoutParams(0, -2, 1f))
            })
            card.addView(Ui.row(this,
                Ui.button(this, "Desinstalar", primary = true) {
                    startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:${a.pkg}")))
                },
                Ui.button(this, "Detalhes") {
                    startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${a.pkg}")))
                },
            ))
            list.addView(card)
        }
    }
}
