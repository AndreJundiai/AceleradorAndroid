package com.acelerador.android.model

/**
 * Transforma medições em conclusões. Não usa Android, para poder ser testado no computador.
 * Só acusa defeito de hardware quando a falha se repete em 3 de 3 tentativas.
 */
object Rules {
    const val RUNS = 3

    fun unavailable(id: String, why: String) = CheckResult(id, Status.UNTESTED, NOT_AVAILABLE, why)
    fun untested(id: String, value: String, why: String, action: String = "") =
        CheckResult(id, Status.UNTESTED, value, why, action)

    fun ram(total: Long, avail: Long, threshold: Long, low: Boolean): CheckResult {
        val value = "${Fmt.bytes(avail)} disponíveis de ${Fmt.bytes(total)}. Limite crítico: ${Fmt.bytes(threshold)}"
        val mb = avail / 1048576.0
        return when {
            low -> CheckResult("ram", Status.PROBLEM, value,
                "O Android avisou que a memória está no limite (lowMemory). Ele está fechando apps para continuar.",
                "Feche o app mais pesado que você está usando e veja a aba Pesando.", Cause.SOFTWARE, mb, "MB")
            avail < threshold * 3 / 2 -> CheckResult("ram", Status.WARN, value,
                "A memória disponível está perto do limite em que o Android começa a fechar apps.",
                "Desinstale apps pesados que você não usa.", Cause.SOFTWARE, mb, "MB")
            else -> CheckResult("ram", Status.OK, value,
                "Há folga. RAM ocupada é normal: o Android guarda apps nela para abrirem mais rápido.", metric = mb, unit = "MB")
        }
    }

    /** [errors] tem a quantidade de palavras erradas em cada repetição. */
    fun ramTest(errors: List<Long>, testedBytes: Long): CheckResult {
        val fails = errors.count { it > 0 }
        val scope = "Cobre só ${Fmt.bytes(testedBytes)} que o Android liberou ao app, não a RAM inteira."
        val value = "${errors.sum()} erros em ${errors.size} repetições de ${Fmt.bytes(testedBytes)}"
        return when {
            errors.size < RUNS -> untested("ram_test", "Teste incompleto (${errors.size} de $RUNS)", scope, "Repita o teste.")
            fails == 0 -> CheckResult("ram_test", Status.OK, value, "Tudo que foi gravado voltou igual. $scope")
            fails == RUNS -> CheckResult("ram_test", Status.PROBLEM, value,
                "A memória devolveu dados errados nas $RUNS repetições. $scope",
                "Faça backup agora e leve à assistência.", Cause.HARDWARE)
            else -> CheckResult("ram_test", Status.WARN, value,
                "Houve erro em $fails de $RUNS repetições. Ainda não dá para afirmar defeito. $scope",
                "Faça backup, reinicie e repita o teste.", Cause.UNKNOWN)
        }
    }

    fun space(free: Long, total: Long): CheckResult {
        val pct = if (total > 0) free * 100.0 / total else 0.0
        val value = "${Fmt.bytes(free)} livres de ${Fmt.bytes(total)} (${Fmt.number(pct)}%)"
        val gb = free / 1073741824.0
        val act = "Veja a aba Pesando para achar o que ocupa mais espaço."
        return when {
            pct < 5 -> CheckResult("disk_space", Status.PROBLEM, value,
                "Quase cheio. Nessa situação o Android fica lento e apps podem falhar.", act, Cause.SOFTWARE, gb, "GB")
            pct < 15 -> CheckResult("disk_space", Status.WARN, value,
                "Pouco espaço. A gravação costuma ficar mais lenta.", act, Cause.SOFTWARE, gb, "GB")
            else -> CheckResult("disk_space", Status.OK, value, "Há espaço suficiente.", metric = gb, unit = "GB")
        }
    }

    fun diskSpeed(id: String, runs: List<Double>): CheckResult {
        if (runs.size < RUNS) return untested(id, "Teste incompleto (${runs.size} de $RUNS)", "Não houve medições suficientes.")
        val median = runs.sorted()[runs.size / 2]
        val write = id == "disk_write"
        val slow = if (write) 30.0 else 80.0
        val value = "${Fmt.number(median)} MB/s (medições: ${runs.joinToString(" | ") { Fmt.number(it) }})"
        val how = "Arquivo único em sequência, valor do meio de $RUNS medições."
        return if (median < slow) CheckResult(id, Status.WARN, value,
            "Lento: abaixo de ${slow.toInt()} MB/s, referência deste app para aparelhos simples. $how",
            "Libere espaço, espere esfriar e repita. Pode ser o normal do modelo.", Cause.UNKNOWN, median, "MB/s")
        else CheckResult(id, Status.OK, value, how, metric = median, unit = "MB/s")
    }

    fun integrity(matches: List<Boolean>, bytes: Long): CheckResult {
        val fails = matches.count { !it }
        val value = "${matches.size - fails} de ${matches.size} arquivos de ${Fmt.bytes(bytes)} voltaram iguais (SHA-256)"
        return when {
            matches.size < RUNS -> untested("disk_integrity", "Teste incompleto (${matches.size} de $RUNS)", "Repita o teste.")
            fails == 0 -> CheckResult("disk_integrity", Status.OK, value,
                "Os dados gravados foram relidos sem diferença. O teste cobre só o espaço usado pelo arquivo temporário.")
            fails == RUNS -> CheckResult("disk_integrity", Status.PROBLEM, value,
                "Os dados voltaram diferentes nas $RUNS repetições.", "Faça backup agora e leve à assistência.", Cause.HARDWARE)
            else -> CheckResult("disk_integrity", Status.WARN, value,
                "Houve diferença em $fails de $RUNS repetições. Ainda não dá para afirmar defeito.",
                "Faça backup e repita o teste.", Cause.UNKNOWN)
        }
    }

    fun batteryTemp(readings: List<Double>): CheckResult {
        if (readings.isEmpty()) return unavailable("bat_temp", "O aparelho não informou a temperatura.")
        val t = readings.average()
        val value = "${Fmt.number(t)} °C"
        return when {
            t >= 50 -> CheckResult("bat_temp", Status.PROBLEM, value, "Muito quente. Calor assim desgasta a bateria.",
                "Tire da carga, feche jogos e deixe esfriar na sombra. Se esquentar parado, procure a assistência.", Cause.UNKNOWN, t, "°C")
            t >= 42 -> CheckResult("bat_temp", Status.WARN, value, "Quente. O sistema pode reduzir a velocidade.",
                "Tire da carga e da capa e espere esfriar.", Cause.SOFTWARE, t, "°C")
            t < 5 -> CheckResult("bat_temp", Status.WARN, value, "Fria. A bateria rende menos.",
                "Espere aquecer antes de carregar.", Cause.SOFTWARE, t, "°C")
            else -> CheckResult("bat_temp", Status.OK, value, "Temperatura normal.", metric = t, unit = "°C")
        }
    }

    /** Alguns fabricantes informam em volts, milivolts ou microvolts. */
    fun normalizeVolts(raw: Int): Double? = when {
        raw <= 0 -> null
        raw < 100 -> raw.toDouble()
        raw < 100_000 -> raw / 1000.0
        else -> raw / 1_000_000.0
    }

    fun batteryVolt(readings: List<Double>): CheckResult {
        if (readings.isEmpty()) return unavailable("bat_volt", "O aparelho não informou a voltagem.")
        val v = readings.average()
        val value = String.format(java.util.Locale("pt", "BR"), "%.2f V", v)
        return if (v < 3.3) CheckResult("bat_volt", Status.WARN, value,
            "Baixa para uma bateria comum. É normal com carga perto de 0%.",
            "Carregue acima de 50% e repita.", Cause.UNKNOWN, v, "V")
        else CheckResult("bat_volt", Status.OK, value, "A voltagem muda com o nível de carga. Sozinha, não mede desgaste.", metric = v, unit = "V")
    }

    enum class Health(val label: String) { GOOD("Boa"), OVERHEAT("Superaquecida"), COLD("Fria"), DEAD("Esgotada"), OVER_VOLTAGE("Voltagem acima do normal"), FAILURE("Falha não especificada"), UNKNOWN("") }

    fun batteryHealth(readings: List<Health>): CheckResult {
        val known = readings.filter { it != Health.UNKNOWN }
        if (known.isEmpty()) return unavailable("bat_health", "O aparelho não informou o estado da bateria.")
        val bad = known.filter { it == Health.DEAD || it == Health.FAILURE || it == Health.OVER_VOLTAGE }
        val last = known.last()
        return when {
            bad.size >= RUNS && bad.size == readings.size -> CheckResult("bat_health", Status.PROBLEM, last.label,
                "O sistema informou problema na bateria nas $RUNS leituras.",
                "Troque o carregador, reinicie e repita. Se continuar, troque a bateria na assistência.", Cause.HARDWARE)
            bad.isNotEmpty() -> CheckResult("bat_health", Status.WARN, bad.last().label,
                "O aviso apareceu em ${bad.size} de ${readings.size} leituras.", "Reinicie e repita.", Cause.UNKNOWN)
            last != Health.GOOD -> CheckResult("bat_health", Status.WARN, last.label,
                "O estado depende da temperatura agora.", "Espere voltar à temperatura ambiente e repita.", Cause.SOFTWARE)
            else -> CheckResult("bat_health", Status.OK, last.label,
                "Informado pelo sistema. Muitos aparelhos dizem \"Boa\" mesmo com bateria gasta, então não mede o desgaste.")
        }
    }

    fun batteryCycles(cycles: Int?): CheckResult = when {
        cycles == null || cycles <= 0 -> unavailable("bat_cycles", "Exige Android 14 e que o fabricante informe os ciclos.")
        cycles >= 800 -> CheckResult("bat_cycles", Status.WARN, "$cycles ciclos",
            "Muitos ciclos. É provável que a bateria dure menos que quando nova.",
            "Se ela descarrega rápido, considere trocar.", Cause.UNKNOWN, cycles.toDouble(), "ciclos")
        else -> CheckResult("bat_cycles", Status.OK, "$cycles ciclos", "Um ciclo é a soma de 100% de carga usada.",
            metric = cycles.toDouble(), unit = "ciclos")
    }

    private val thermalNames = listOf("Sem limitação", "Leve", "Moderado", "Severo", "Crítico", "Emergência", "Desligamento")

    fun thermal(status: Int?): CheckResult {
        if (status == null || status !in thermalNames.indices) return unavailable("thermal", "Exige Android 10 ou mais novo.")
        val value = thermalNames[status]
        val act = "Pare jogos e a carga, tire a capa e espere esfriar."
        return when {
            status >= 3 -> CheckResult("thermal", Status.PROBLEM, value,
                "O sistema está reduzindo bastante a velocidade por causa do calor.", act, Cause.SOFTWARE)
            status == 2 -> CheckResult("thermal", Status.WARN, value, "O calor já está reduzindo a velocidade.", act, Cause.SOFTWARE)
            else -> CheckResult("thermal", Status.OK, value, "O calor não está atrapalhando agora.")
        }
    }

    /** [single] e [multi] em milhões de iterações por segundo. */
    fun cpuSpeed(single: List<Double>, multi: Double, checksumsEqual: Boolean): CheckResult {
        if (single.size < RUNS) return untested("cpu_speed", "Teste incompleto (${single.size} de $RUNS)", "Repita o teste.")
        val median = single.sorted()[single.size / 2]
        val drop = (single.max() - single.min()) * 100 / single.max()
        val value = "1 núcleo: ${Fmt.number(median)} | todos juntos: ${Fmt.number(multi)} milhões de contas/s"
        val note = "Conta própria deste app: serve para comparar este celular com ele mesmo, não com outros testes."
        return when {
            !checksumsEqual -> CheckResult("cpu_speed", Status.WARN, value,
                "A mesma conta deu resultados diferentes. Isso não deveria acontecer.",
                "Reinicie e repita. Se voltar a ocorrer, procure a assistência.", Cause.UNKNOWN, median, "M/s")
            drop > 30 -> CheckResult("cpu_speed", Status.WARN, value,
                "A velocidade variou ${Fmt.number(drop)}% entre as $RUNS medições. Pode ser calor ou outro app trabalhando. $note",
                "Espere esfriar, feche outros apps e repita.", Cause.SOFTWARE, median, "M/s")
            else -> CheckResult("cpu_speed", Status.OK, value,
                "Velocidade estável: variou ${Fmt.number(drop)}%. $note", metric = median, unit = "M/s")
        }
    }

    fun exits(crashes: Int, anrs: Int, lowMemory: Int, total: Int): CheckResult {
        val value = "$crashes erros, $anrs travamentos e $lowMemory por falta de memória, em $total registros"
        val scope = "O Android só mostra a um app os fechamentos dele mesmo, não os dos outros."
        return if (crashes + anrs > 0) CheckResult("exits", Status.WARN, value,
            "O Acelerador falhou nos últimos 7 dias. $scope", "Atualize o Acelerador e envie o relatório a quem o desenvolve.", Cause.SOFTWARE)
        else CheckResult("exits", Status.OK, value, "Sem falhas nos últimos 7 dias. $scope")
    }

    /** Olha as 3 últimas tentativas confirmadas pela pessoa. */
    fun guided(test: Guided, attempts: List<Boolean>): CheckResult {
        val last = attempts.takeLast(RUNS)
        val fails = last.count { !it }
        return when {
            last.isEmpty() -> untested(test.id, "Ainda não testado", "Faça o teste guiado.")
            fails == 0 -> CheckResult(test.id, Status.OK, "Você confirmou que funcionou", "Resultado baseado na sua confirmação.", attempts = attempts)
            fails == RUNS -> CheckResult(test.id, Status.PROBLEM, "Falhou $RUNS vezes seguidas",
                "Você confirmou a falha em $RUNS tentativas.", test.failAction, test.failCause, attempts = attempts)
            else -> CheckResult(test.id, Status.WARN, "Falhou $fails de ${last.size} tentativas",
                "Um teste só não prova defeito. São necessárias $RUNS tentativas.", "Repita o teste. ${test.failAction}", Cause.UNKNOWN, attempts = attempts)
        }
    }
}
