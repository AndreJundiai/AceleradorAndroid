package com.acelerador.android.weigh

import java.io.File

/** Apaga só arquivos escolhidos e que não mudaram desde que a lista foi mostrada. */
object SafeDelete {
    data class Stamp(val size: Long, val modified: Long)
    data class Result(val deleted: Int, val bytes: Long, val changed: Int, val failed: Int)

    fun stamp(f: File) = Stamp(f.length(), f.lastModified())

    fun delete(chosen: Map<File, Stamp>, copies: List<DuplicateFinder.Copies>): Result {
        val keep = DuplicateFinder.mustKeep(chosen.keys, copies)
        var deleted = 0; var bytes = 0L; var changed = 0; var failed = 0
        for ((f, s) in chosen) {
            if (f in keep) { failed++; continue }
            if (!f.isFile || stamp(f) != s) { changed++; continue }
            if (f.delete()) { deleted++; bytes += s.size } else failed++
        }
        return Result(deleted, bytes, changed, failed)
    }
}
