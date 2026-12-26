package com.acelerador.android.weigh

import java.io.File
import java.nio.file.Files
import java.util.Locale

/**
 * Procura arquivos descartáveis e grandes. Só lista: quem escolhe o que apagar é a pessoa.
 * Nunca entra em Android/, nunca segue links e nunca lista .nomedia
 * (sem ele, imagens escondidas apareceriam na galeria).
 */
object JunkScanner {

    enum class Category(val title: String, val hint: String) {
        APK("Instaladores .apk antigos", "Com mais de 30 dias. Só servem para instalar o app de novo."),
        THUMBS("Miniaturas", "O Android recria quando precisar."),
        TEMP("Temporários", "Arquivos .tmp e .temp com mais de 1 dia."),
        CACHE("Pastas de cache", "Conteúdo de pastas chamadas cache ou .cache."),
        LOGS("Registros .log", "Com mais de 7 dias."),
    }

    class Group(val category: Category, val files: List<File>) { val bytes = files.sumOf { it.length() } }
    class Scan(val groups: List<Group>, val bigFiles: List<File>)

    const val BIG = 100L * 1024 * 1024
    private const val DAY = 24L * 60 * 60 * 1000

    /** [alive] é chamado a cada pasta e pode lançar exceção para cancelar. */
    fun scan(root: File, now: Long = System.currentTimeMillis(), bigLimit: Long = BIG, alive: () -> Unit = {}): Scan {
        val found = Category.entries.associateWith { ArrayList<File>() }
        val big = ArrayList<File>()

        walk(root, alive) { f, inherited ->
            val age = now - f.lastModified()
            val category = inherited ?: when (f.extension.lowercase(Locale.ROOT)) {
                "tmp", "temp" -> if (age > DAY) Category.TEMP else null
                "log" -> if (age > 7 * DAY) Category.LOGS else null
                "apk" -> if (age > 30 * DAY) Category.APK else null
                else -> null
            }
            if (category != null) found.getValue(category) += f
            else if (f.length() >= bigLimit) big += f
        }
        return Scan(
            found.filterValues { it.isNotEmpty() }.map { (c, files) -> Group(c, files.sortedByDescending { it.length() }) },
            big.sortedByDescending { it.length() }.take(50),
        )
    }

    internal fun walk(root: File, alive: () -> Unit, visit: (File, Category?) -> Unit) {
        fun go(dir: File, depth: Int, inherited: Category?) {
            alive()
            if (depth > 20) return
            for (f in dir.listFiles() ?: return) {
                if (Files.isSymbolicLink(f.toPath())) continue
                val name = f.name.lowercase(Locale.ROOT)
                if (f.isDirectory) {
                    if (depth == 0 && name == "android") continue
                    go(f, depth + 1, inherited ?: when (name) {
                        ".thumbnails" -> Category.THUMBS
                        "cache", ".cache" -> Category.CACHE
                        else -> null
                    })
                } else if (name != ".nomedia" && !name.startsWith(".trashed-")) visit(f, inherited)
            }
        }
        go(root, 0, null)
    }
}
