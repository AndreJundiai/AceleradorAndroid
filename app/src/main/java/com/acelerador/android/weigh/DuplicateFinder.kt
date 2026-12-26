package com.acelerador.android.weigh

import java.io.File
import java.security.MessageDigest

/** Acha arquivos idênticos: mesmo tamanho, mesmo começo e, por fim, mesmo SHA-256 do conteúdo inteiro. */
object DuplicateFinder {
    const val MIN_SIZE = 1L shl 20

    class Copies(val files: List<File>, val size: Long) {
        /** O que se ganha deixando uma cópia só. */
        val wasted: Long get() = size * (files.size - 1)
    }

    fun find(root: File, minSize: Long = MIN_SIZE, alive: () -> Unit = {}, progress: (Int, Int) -> Unit = { _, _ -> }): List<Copies> {
        val bySize = HashMap<Long, MutableList<File>>()
        JunkScanner.walk(root, alive) { f, inherited ->
            if (inherited == null && f.length() >= minSize) bySize.getOrPut(f.length()) { ArrayList() } += f
        }
        val candidates = bySize.filterValues { it.size > 1 }
        val total = candidates.values.sumOf { it.size }
        var done = 0
        return candidates.flatMap { (size, files) ->
            files.groupBy { alive(); hash(it, 64 * 1024, alive) }.filterKeys { it != null }.values
                .filter { it.size > 1 }
                .flatMap { same -> same.groupBy { hash(it, Long.MAX_VALUE, alive) }.filterKeys { it != null }.values }
                .filter { it.size > 1 }
                .map { Copies(it.sortedBy { f -> f.lastModified() }, size) }
                .also { done += files.size; progress(done, total) }
        }.sortedByDescending { it.wasted }
    }

    /** Arquivos que precisam ficar: os de grupos em que todas as cópias foram marcadas. Fica a mais antiga. */
    fun mustKeep(selected: Set<File>, groups: List<Copies>): Set<File> =
        groups.filter { g -> g.files.none { it !in selected && it.length() == g.size } }.mapNotNull { g -> g.files.firstOrNull { it.exists() } }.toSet()

    private fun hash(f: File, limit: Long, alive: () -> Unit): String? = try {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(64 * 1024)
        var read = 0L
        f.inputStream().use { s ->
            while (read < limit) {
                alive()
                val n = s.read(buf)
                if (n < 0) break
                md.update(buf, 0, n); read += n
            }
        }
        md.digest().joinToString("") { "%02x".format(it) }
    } catch (_: java.io.IOException) { null }
}
