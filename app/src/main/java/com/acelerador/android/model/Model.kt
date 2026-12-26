package com.acelerador.android.model

import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

const val NOT_AVAILABLE = "Não disponível neste aparelho"

enum class Status(val label: String) {
    OK("OK"), WARN("Atenção"), PROBLEM("Problema"), UNTESTED("Não testado")
}

enum class Cause(val label: String) {
    NONE(""),
    HARDWARE("Defeito provável de hardware"),
    SOFTWARE("Problema de software ou de uso"),
    UNKNOWN("Pode ser hardware ou software"),
}

/** Um item do diagnóstico. [metric] é o número medido, usado para comparar com o histórico. */
data class CheckResult(
    val id: String,
    val status: Status,
    val value: String,
    val explanation: String,
    val action: String = "",
    val cause: Cause = Cause.NONE,
    val metric: Double? = null,
    val unit: String = "",
    val attempts: List<Boolean> = emptyList(),
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("status", status.name).put("value", value)
        .put("explanation", explanation).put("action", action).put("cause", cause.name)
        .put("unit", unit).put("attempts", JSONArray(attempts))
        .also { if (metric != null) it.put("metric", metric) }

    companion object {
        fun fromJson(o: JSONObject) = CheckResult(
            id = o.getString("id"),
            status = Status.valueOf(o.getString("status")),
            value = o.getString("value"),
            explanation = o.getString("explanation"),
            action = o.optString("action"),
            cause = Cause.valueOf(o.optString("cause", "NONE")),
            metric = if (o.has("metric")) o.getDouble("metric") else null,
            unit = o.optString("unit"),
            attempts = o.optJSONArray("attempts")?.let { a -> List(a.length()) { a.getBoolean(it) } }.orEmpty(),
        )
    }
}

/** Itens automáticos, na ordem em que rodam. Um grupo pode produzir vários resultados. */
enum class Group(val title: String, val items: List<Pair<String, String>>) {
    RAM("Memória RAM", listOf("ram" to "Uso da RAM")),
    RAM_TEST("Teste da RAM", listOf("ram_test" to "Gravar e reler a RAM")),
    SPACE("Espaço", listOf("disk_space" to "Espaço livre")),
    DISK("Armazenamento", listOf(
        "disk_write" to "Velocidade de gravação",
        "disk_read" to "Velocidade de leitura",
        "disk_integrity" to "Integridade dos dados",
    )),
    BATTERY("Bateria", listOf(
        "bat_temp" to "Temperatura",
        "bat_volt" to "Voltagem",
        "bat_health" to "Estado de saúde",
        "bat_cycles" to "Ciclos de carga",
    )),
    THERMAL("Aquecimento", listOf("thermal" to "Estado térmico do sistema")),
    CPU("Processador", listOf("cpu_info" to "Núcleos e frequência", "cpu_speed" to "Teste de desempenho")),
    EXITS("Fechamentos do Acelerador", listOf("exits" to "Falhas deste app")),
}

/** Testes que dependem da pessoa. */
enum class Guided(val id: String, val title: String, val failCause: Cause, val failAction: String) {
    ACCEL("g_accel", "Acelerômetro", Cause.HARDWARE, "Tire a capa, reinicie e repita. Se continuar, leve à assistência."),
    GYRO("g_gyro", "Giroscópio", Cause.HARDWARE, "Reinicie e repita. Se continuar, leve à assistência."),
    MAGNET("g_magnet", "Bússola", Cause.HARDWARE, "Afaste de ímãs e capas magnéticas e repita."),
    LIGHT("g_light", "Sensor de luz", Cause.HARDWARE, "Confira se película ou capa cobre o topo da tela."),
    PROX("g_prox", "Sensor de proximidade", Cause.HARDWARE, "Confira se película ou capa cobre o topo da tela."),
    SCREEN("g_screen", "Tela", Cause.HARDWARE, "Pontos e manchas fixos não têm conserto por software. Peça orçamento da tela."),
    TOUCH("g_touch", "Toque", Cause.HARDWARE, "Limpe a tela, tire a película e repita. Se falhar na mesma área, procure a assistência."),
    SOUND("g_sound", "Alto-falante", Cause.HARDWARE, "Aumente o volume, desligue o Bluetooth e limpe a saída de som."),
    MIC("g_mic", "Microfone", Cause.HARDWARE, "Limpe o furo do microfone e repita sem fone conectado."),
    CAMERA("g_camera", "Câmera", Cause.UNKNOWN, "Limpe a lente e atualize o app de câmera. Se falhar em outros apps também, procure a assistência."),
    VIBRATION("g_vibration", "Vibração", Cause.HARDWARE, "Desligue a economia de bateria e confira se a vibração está ligada no sistema."),
    WIFI("g_wifi", "Wi-Fi", Cause.UNKNOWN, "Reinicie o roteador e use \"Redefinir configurações de rede\" antes de pensar em conserto."),
    BLUETOOTH("g_bluetooth", "Bluetooth", Cause.UNKNOWN, "Reinicie o celular e teste com outro acessório antes de pensar em conserto."),
}

object Catalog {
    val titles: Map<String, String> =
        Group.entries.flatMap { g -> g.items.map { it.first to "${g.title}: ${it.second}" } }.toMap() +
            Guided.entries.associate { it.id to it.title }
    val order: List<String> = titles.keys.toList()
}

data class Report(
    val id: Long,
    val device: String,
    val android: String,
    val results: Map<String, CheckResult>,
) {
    fun with(new: List<CheckResult>) = copy(results = results + new.associateBy { it.id })

    val sorted: List<CheckResult> get() = Catalog.order.mapNotNull { results[it] }
    fun count(s: Status) = sorted.count { it.status == s }
    val date: String get() = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale("pt", "BR")).format(Date(id))

    fun toJson(): JSONObject = JSONObject().put("id", id).put("device", device).put("android", android)
        .put("results", JSONArray(sorted.map { it.toJson() }))

    fun toText(previous: Report? = null): String = buildString {
        appendLine("Relatório do Acelerador")
        appendLine("$device, Android $android")
        appendLine("Data: $date")
        appendLine(Status.entries.joinToString("   ") { "${it.label}: ${count(it)}" })
        for (cause in listOf(Cause.HARDWARE, Cause.UNKNOWN, Cause.SOFTWARE)) {
            val items = sorted.filter { it.cause == cause && it.status != Status.OK && it.status != Status.UNTESTED }
            if (items.isNotEmpty()) {
                appendLine().appendLine(cause.label.uppercase(Locale("pt", "BR")))
                items.forEach { appendLine("- ${Catalog.titles[it.id]}: ${it.value}") }
            }
        }
        appendLine().appendLine("TODOS OS ITENS")
        for (id in Catalog.order) {
            val r = results[id]
            appendLine("[${(r?.status ?: Status.UNTESTED).label}] ${Catalog.titles[id]}" + if (r != null) ": ${r.value}" else "")
            if (r == null) continue
            appendLine("    ${r.explanation}")
            if (r.action.isNotEmpty()) appendLine("    O que fazer: ${r.action}")
            compare(r, previous?.results?.get(id))?.let { appendLine("    $it") }
        }
    }

    companion object {
        fun fromJson(o: JSONObject): Report {
            val a = o.getJSONArray("results")
            return Report(o.getLong("id"), o.getString("device"), o.getString("android"),
                List(a.length()) { CheckResult.fromJson(a.getJSONObject(it)) }.associateBy { it.id })
        }

        /** Diferença real entre duas medições do mesmo item, ou null se não houver número nas duas. */
        fun compare(now: CheckResult, before: CheckResult?): String? {
            val a = before?.metric ?: return null
            val b = now.metric ?: return null
            if (now.unit != before.unit) return null
            val sign = if (b - a > 0) "+" else ""
            return "Antes ${Fmt.number(a)} ${now.unit}, agora ${Fmt.number(b)} ${now.unit} ($sign${Fmt.number(b - a)})"
        }
    }
}

object Fmt {
    private val br = Locale("pt", "BR")

    fun bytes(n: Long): String {
        val a = kotlin.math.abs(n.toDouble())
        val sign = if (n < 0) "-" else ""
        return sign + when {
            a >= 1L shl 30 -> String.format(br, "%.2f GB", a / (1L shl 30))
            a >= 1L shl 20 -> String.format(br, "%.1f MB", a / (1L shl 20))
            a >= 1L shl 10 -> String.format(br, "%.0f KB", a / (1L shl 10))
            else -> "${a.toLong()} B"
        }
    }

    fun number(d: Double): String = String.format(br, "%.1f", d)

    fun duration(ms: Long): String {
        val min = ms / 60_000
        return when {
            min >= 60 -> "${min / 60} h ${min % 60} min"
            min >= 1 -> "$min min"
            else -> "menos de 1 min"
        }
    }
}
