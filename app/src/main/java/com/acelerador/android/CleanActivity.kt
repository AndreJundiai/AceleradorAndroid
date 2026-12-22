package com.acelerador.android

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.os.Environment
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.TextView
import com.acelerador.android.Ui.dp
import java.io.File

/** Mostra o que foi encontrado e apaga somente os itens marcados. */
class CleanActivity : Activity() {

    private lateinit var header: TextView
    private lateinit var list: LinearLayout
    private lateinit var deleteBtn: Button
    private val selected = LinkedHashSet<File>()
    private val root: File get() = Environment.getExternalStorageDirectory()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val col = Ui.column(this)
        col.addView(Ui.text(this, "🧹 Limpeza de arquivos", 26f, Ui.ACCENT, bold = true))
        header = Ui.text(this, "", 14f, Ui.SUB).apply { setPadding(0, dp(4), 0, dp(14)) }
        col.addView(header)
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(list)
        deleteBtn = Ui.button(this, "", primary = true) { confirm() }
        col.addView(deleteBtn)
        setContentView(Ui.screen(this, col))
        load("")
    }

    private fun load(prefix: String) {
        header.text = prefix + "Procurando…"
        list.removeAllViews()
        selected.clear()
        updateButton()
        Thread {
            val scan = JunkScanner.scan(root)
            runOnUiThread { if (!isDestroyed) render(scan, prefix) }
        }.start()
    }

    private fun render(scan: JunkScanner.Scan, prefix: String) {
        if (scan.groups.isEmpty() && scan.bigFiles.isEmpty()) {
            header.text = prefix + "Nada para limpar."
            return
        }
        header.text = prefix + "Marque o que quer apagar. O que for apagado não vai para a lixeira."
        for (g in scan.groups) {
            val c = g.category
            val size = if (c == JunkScanner.Category.EMPTY) "" else " • ${Optimizer.fmt(g.bytes)}"
            val card = Ui.card(this, "${c.title}$size", "${g.files.size} itens. ${c.hint}.")
            card.addView(check("Apagar", g.files, c.checkedByDefault))
            card.addView(Ui.button(this, "Ver itens") { showItems(c.title, g.files) })
            list.addView(card)
        }
        if (scan.bigFiles.isNotEmpty()) {
            val card = Ui.card(this, "Arquivos grandes",
                "Com 100 MB ou mais. São seus arquivos (vídeos, downloads): confira antes de marcar.")
            for (f in scan.bigFiles) card.addView(check("${Optimizer.fmt(f.length())}  ${rel(f)}", listOf(f), false))
            list.addView(card)
        }
        updateButton()
    }

    private fun check(label: String, files: List<File>, checked: Boolean) = CheckBox(this).apply {
        text = label
        textSize = 14f
        setTextColor(Ui.TEXT)
        minHeight = dp(48)
        setOnCheckedChangeListener { _, on ->
            if (on) selected.addAll(files) else selected.removeAll(files.toSet())
            updateButton()
        }
        isChecked = checked
    }

    private fun updateButton() {
        val bytes = selected.sumOf { if (it.isFile) it.length() else 0L }
        deleteBtn.isEnabled = selected.isNotEmpty()
        deleteBtn.alpha = if (selected.isEmpty()) 0.4f else 1f
        deleteBtn.text = if (selected.isEmpty()) "Nada marcado" else "Apagar ${selected.size} itens (${Optimizer.fmt(bytes)})"
    }

    private fun rel(f: File) = f.path.removePrefix(root.path + "/")

    private fun showItems(title: String, files: List<File>) {
        val more = if (files.size > 200) "\n… e mais ${files.size - 200}" else ""
        AlertDialog.Builder(this).setTitle(title)
            .setMessage(files.take(200).joinToString("\n") { rel(it) } + more)
            .setPositiveButton("Fechar", null).show()
    }

    private fun confirm() {
        val files = selected.toList()
        AlertDialog.Builder(this).setTitle("Apagar ${files.size} itens?")
            .setMessage("Isso não pode ser desfeito.")
            .setPositiveButton("Apagar") { _, _ ->
                deleteBtn.isEnabled = false
                deleteBtn.text = "Apagando…"
                Thread {
                    val r = JunkScanner.delete(files)
                    val failed = if (r.failed > 0) " (${r.failed} não puderam ser apagados)" else ""
                    runOnUiThread {
                        if (!isDestroyed) load("✔ ${r.count} itens apagados, ${Optimizer.fmt(r.bytes)} liberados$failed.\n")
                    }
                }.start()
            }
            .setNegativeButton("Cancelar", null).show()
    }
}
