package com.acelerador.android.data

import com.acelerador.android.model.Report
import org.json.JSONObject
import java.io.File

/** Relatórios em JSON na pasta privada do app. Guarda os 50 mais recentes. */
class HistoryStore(private val dir: File, private val limit: Int = 50) {

    @Synchronized fun save(r: Report) {
        dir.mkdirs()
        val tmp = File(dir, "${r.id}.tmp")
        tmp.writeText(r.toJson().toString())
        if (!tmp.renameTo(File(dir, "${r.id}.json"))) tmp.delete()
        files().drop(limit).forEach { it.delete() }
    }

    /** Do mais novo para o mais antigo. Arquivo corrompido é ignorado. */
    @Synchronized fun list(): List<Report> = files().mapNotNull {
        try { Report.fromJson(JSONObject(it.readText())) } catch (_: Exception) { null }
    }

    @Synchronized fun delete(id: Long) { File(dir, "$id.json").delete() }

    private fun files() = dir.listFiles { f -> f.extension == "json" }.orEmpty()
        .sortedByDescending { it.nameWithoutExtension.toLongOrNull() ?: 0 }
}
