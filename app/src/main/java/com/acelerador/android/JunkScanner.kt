package com.acelerador.android

import java.io.File
import java.nio.file.Files
import java.util.Locale

/**
 * Procura arquivos descartáveis no armazenamento compartilhado. Só apaga o que o usuário marcar.
 * Regras de segurança: nunca entra em Android/, nunca segue links, nunca toca em .nomedia
 * (sem ele, imagens escondidas apareceriam na galeria) e só remove pastas que estejam vazias.
 */
object JunkScanner {

    enum class Category(val title: String, val hint: String, val checkedByDefault: Boolean) {
        THUMBS("Miniaturas", "O Android recria quando precisar", true),
        TEMP("Temporários", "Arquivos .tmp e .temp com mais de 1 dia", true),
        EMPTY("Pastas vazias", "Não ocupam espaço, só organizam", false),
        CACHE("Pastas de cache", "Pastas chamadas cache ou .cache", false),
        LOGS("Registros (.log)", "Com mais de 7 dias", false),
        APK("Instaladores .apk", "Só servem para instalar o app de novo", false),
    }

    class Group(val category: Category, val files: List<File>, val bytes: Long)
    class Scan(val groups: List<Group>, val bigFiles: List<File>)

    const val BIG = 100L * 1024 * 1024
    private const val DAY = 24L * 60 * 60 * 1000

    fun scan(root: File, now: Long = System.currentTimeMillis(), bigLimit: Long = BIG): Scan {
        val found = Category.values().associateWith { ArrayList<File>() }
        val big = ArrayList<File>()

        fun walk(dir: File, depth: Int, inherited: Category?) {
            if (depth > 20) return
            for (f in dir.listFiles() ?: return) {
                if (Files.isSymbolicLink(f.toPath())) continue
                val name = f.name.lowercase(Locale.ROOT)
                if (f.isDirectory) {
                    if (depth == 0 && name == "android") continue
                    val category = inherited ?: when (name) {
                        ".thumbnails" -> Category.THUMBS
                        "cache", ".cache" -> Category.CACHE
                        else -> null
                    }
                    // Pastas do primeiro nível (Download, DCIM…) ficam, mesmo vazias.
                    if (depth > 0 && category == null && f.list()?.isEmpty() == true) found.getValue(Category.EMPTY) += f
                    else walk(f, depth + 1, category)
                    continue
                }
                if (name == ".nomedia") continue
                val age = now - f.lastModified()
                val category = inherited ?: when (name.substringAfterLast('.', "")) {
                    "tmp", "temp" -> if (age > DAY) Category.TEMP else null
                    "log" -> if (age > 7 * DAY) Category.LOGS else null
                    "apk" -> Category.APK
                    else -> null
                }
                if (category != null) found.getValue(category) += f
                else if (f.length() >= bigLimit) big += f
            }
        }
        walk(root, 0, null)

        val groups = found.filterValues { it.isNotEmpty() }.map { (c, files) ->
            Group(c, files, if (c == Category.EMPTY) 0L else files.sumOf { it.length() })
        }
        return Scan(groups, big.sortedByDescending { it.length() }.take(30))
    }

    class Deleted(val bytes: Long, val count: Int, val failed: Int)

    /** File.delete() recusa pastas com conteúdo, então nada criado depois da busca se perde. */
    fun delete(files: List<File>): Deleted {
        var bytes = 0L; var count = 0; var failed = 0
        for (f in files) {
            val size = if (f.isFile) f.length() else 0L
            if (f.delete()) { bytes += size; count++ } else if (f.exists()) failed++
        }
        return Deleted(bytes, count, failed)
    }
}
