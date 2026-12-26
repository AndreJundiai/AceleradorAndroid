package com.acelerador.android

import com.acelerador.android.data.HistoryStore
import com.acelerador.android.model.Catalog
import com.acelerador.android.model.Cause
import com.acelerador.android.model.CheckResult
import com.acelerador.android.model.Guided
import com.acelerador.android.model.NOT_AVAILABLE
import com.acelerador.android.model.Report
import com.acelerador.android.model.Rules
import com.acelerador.android.model.Rules.Health
import com.acelerador.android.model.Status
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class RulesTest {
    @get:Rule val tmp = TemporaryFolder()
    private val gb = 1L shl 30

    @Test fun `RAM so acusa hardware com erro nas 3 repeticoes`() {
        assertEquals(Status.OK, Rules.ramTest(listOf(0, 0, 0), gb).status)
        Rules.ramTest(listOf(0, 5, 5), gb).let { assertEquals(Status.WARN, it.status); assertNotEquals(Cause.HARDWARE, it.cause) }
        Rules.ramTest(listOf(1, 5, 5), gb).let { assertEquals(Status.PROBLEM, it.status); assertEquals(Cause.HARDWARE, it.cause) }
        assertEquals(Status.UNTESTED, Rules.ramTest(listOf(9), gb).status)
    }

    @Test fun `integridade segue a mesma regra`() {
        assertEquals(Status.OK, Rules.integrity(listOf(true, true, true), gb).status)
        assertEquals(Status.WARN, Rules.integrity(listOf(true, false, true), gb).status)
        assertEquals(Cause.HARDWARE, Rules.integrity(listOf(false, false, false), gb).cause)
    }

    @Test fun `guiado precisa de 3 falhas seguidas`() {
        assertEquals(Status.WARN, Rules.guided(Guided.MIC, listOf(false)).status)
        assertEquals(Status.WARN, Rules.guided(Guided.MIC, listOf(false, false)).status)
        Rules.guided(Guided.MIC, listOf(false, false, false)).let { assertEquals(Status.PROBLEM, it.status); assertEquals(Cause.HARDWARE, it.cause) }
        assertEquals(Status.WARN, Rules.guided(Guided.MIC, listOf(false, false, true)).status)
        assertEquals(Status.OK, Rules.guided(Guided.MIC, listOf(false, true, true, true)).status)
        assertEquals(Cause.UNKNOWN, Rules.guided(Guided.WIFI, listOf(false, false, false)).cause)
    }

    @Test fun `sem dado mostra nao disponivel`() {
        listOf(Rules.batteryCycles(null), Rules.batteryCycles(0), Rules.batteryTemp(emptyList()), Rules.batteryVolt(emptyList()),
            Rules.batteryHealth(listOf(Health.UNKNOWN)), Rules.thermal(null)).forEach {
            assertEquals(Status.UNTESTED, it.status); assertEquals(NOT_AVAILABLE, it.value)
        }
    }

    @Test fun `limites de RAM espaco e bateria`() {
        assertEquals(Status.PROBLEM, Rules.ram(4 * gb, gb, gb / 4, true).status)
        assertEquals(Status.WARN, Rules.ram(4 * gb, gb / 4, gb / 4, false).status)
        assertEquals(Status.OK, Rules.ram(4 * gb, gb, gb / 4, false).status)
        assertEquals(listOf(Status.PROBLEM, Status.WARN, Status.OK), listOf(2L, 10L, 50L).map { Rules.space(it * gb, 100 * gb).status })
        assertEquals(listOf(Status.OK, Status.WARN, Status.PROBLEM), listOf(30.0, 43.0, 51.0).map { Rules.batteryTemp(listOf(it)).status })
        assertEquals(Status.WARN, Rules.batteryHealth(listOf(Health.GOOD, Health.DEAD, Health.GOOD)).status)
        assertEquals(Cause.HARDWARE, Rules.batteryHealth(List(3) { Health.DEAD }).cause)
    }

    @Test fun `voltagem em qualquer unidade`() {
        assertEquals(4.0, Rules.normalizeVolts(4)!!, 0.001)
        assertEquals(4.1, Rules.normalizeVolts(4100)!!, 0.001)
        assertEquals(4.1, Rules.normalizeVolts(4_100_000)!!, 0.001)
        assertNull(Rules.normalizeVolts(0))
    }

    @Test fun `velocidade usa o valor do meio e CPU acusa variacao`() {
        assertEquals(200.0, Rules.diskSpeed("disk_write", listOf(500.0, 200.0, 10.0)).metric!!, 0.0)
        assertEquals(Status.WARN, Rules.diskSpeed("disk_write", listOf(10.0, 12.0, 11.0)).status)
        assertEquals(Status.OK, Rules.cpuSpeed(listOf(100.0, 98.0, 99.0), 400.0, true).status)
        assertEquals(Status.WARN, Rules.cpuSpeed(listOf(100.0, 98.0, 50.0), 400.0, true).status)
        assertEquals(Status.WARN, Rules.cpuSpeed(listOf(100.0, 98.0, 99.0), 400.0, false).status)
    }

    @Test fun `historico grava le compara e ignora arquivo corrompido`() {
        val dir = File(tmp.root, "h"); val store = HistoryStore(dir, limit = 2)
        fun report(id: Long, temp: Double) = Report(id, "Marca Modelo", "15", emptyMap())
            .with(listOf(Rules.batteryTemp(listOf(temp)), Rules.guided(Guided.MIC, listOf(false, true))))
        val a = report(1, 30.0); val b = report(2, 33.5); val c = report(3, 33.5)
        listOf(a, b, c).forEach(store::save)
        assertEquals(listOf(c, b), store.list())
        File(dir, "9.json").writeText("{quebrado")
        assertEquals(listOf(3L, 2L), store.list().map { it.id })
        assertEquals("Antes 30,0 °C, agora 33,5 °C (+3,5)", Report.compare(b.results["bat_temp"]!!, a.results["bat_temp"]))
        assertEquals("Antes 33,5 °C, agora 33,5 °C (0,0)", Report.compare(c.results["bat_temp"]!!, b.results["bat_temp"]))
        store.delete(3); assertEquals(listOf(2L), store.list().map { it.id })
    }

    @Test fun `relatorio lista todos os itens e separa a causa`() {
        val r = Report(1, "Marca", "15", emptyMap()).with(listOf(Rules.ramTest(listOf(1, 1, 1), gb), Rules.space(gb, 100 * gb)))
        val text = r.toText()
        Catalog.order.forEach { assertTrue(it, text.contains(Catalog.titles[it]!!)) }
        assertTrue(text.indexOf("DEFEITO PROVÁVEL DE HARDWARE") in 0 until text.indexOf("PROBLEMA DE SOFTWARE"))
    }
}
