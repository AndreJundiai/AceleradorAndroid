package com.acelerador.android.diag

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import android.os.StatFs
import com.acelerador.android.model.CheckResult
import com.acelerador.android.model.Fmt
import com.acelerador.android.model.Group
import com.acelerador.android.model.Rules
import com.acelerador.android.model.Status
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.SplittableRandom
import kotlin.coroutines.coroutineContext

/** Faz as medições fora da thread principal. Cancelar a coroutine interrompe e libera tudo. */
class DiagRunner(private val ctx: Context) {

    private val activityManager = ctx.getSystemService(ActivityManager::class.java)

    fun memory() = ActivityManager.MemoryInfo().also { activityManager.getMemoryInfo(it) }

    suspend fun run(group: Group, progress: (String) -> Unit): List<CheckResult> = withContext(Dispatchers.IO) {
        try {
            when (group) {
                Group.RAM -> memory().let { listOf(Rules.ram(it.totalMem, it.availMem, it.threshold, it.lowMemory)) }
                Group.RAM_TEST -> listOf(ramTest(progress))
                Group.SPACE -> StatFs(Environment.getDataDirectory().path).let { listOf(Rules.space(it.availableBytes, it.totalBytes)) }
                Group.DISK -> disk(progress)
                Group.BATTERY -> battery(progress)
                Group.THERMAL -> listOf(thermal())
                Group.CPU -> listOf(cpuInfo(), cpuSpeed(progress))
                Group.EXITS -> listOf(exits())
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            group.items.map { (id, _) -> Rules.untested(id, "Não foi possível medir", "O sistema recusou: ${e.javaClass.simpleName}.") }
        }
    }

    // ------------------------------------------------------------------ RAM

    private suspend fun ramTest(progress: (String) -> Unit): CheckResult {
        if (!Native.available) return Rules.unavailable("ram_test", "A parte nativa do app não abriu neste processador.")
        if (!selfTest()) return Rules.untested("ram_test", "Autoteste falhou", "O verificador não acusou um erro proposital, então o resultado não seria confiável.")
        val m = memory()
        // Um quarto da folga acima do limite crítico, no máximo 512 MB (256 MB em 32 bits).
        val cap = if (Build.SUPPORTED_64_BIT_ABIS.isNotEmpty()) 512L shl 20 else 256L shl 20
        val wanted = ((((m.availMem - m.threshold) / 4).coerceIn(0, cap)) / BLOCK).toInt()
        if (m.lowMemory || wanted < 4) return Rules.untested("ram_test", "Pouca memória livre",
            "Testar agora poderia fechar seus apps.", "Reinicie o celular e repita.")

        val errors = ArrayList<Long>()
        var tested = Long.MAX_VALUE
        repeat(Rules.RUNS) { round ->
            val blocks = ArrayList<Long>()
            try {
                while (blocks.size < wanted) {
                    coroutineContext.ensureActive()
                    if (blocks.size % 8 == 0 && memory().lowMemory) break
                    val p = Native.alloc(BLOCK)
                    if (p == 0L) break
                    blocks += p
                    Native.fill(p, BLOCK, 0, 0) // o Android só entrega a memória quando ela é usada
                }
                if (blocks.size < 4) return Rules.ramTest(errors, 0)
                tested = minOf(tested, blocks.size.toLong() * BLOCK)
                var bad = 0L
                for (mode in 0..4) {
                    // Grava todos os blocos antes de reler: o total passa do cache do processador.
                    val seed = System.nanoTime()
                    progress("RAM: repetição ${round + 1} de ${Rules.RUNS}, padrão ${mode + 1} de 5, ${Fmt.bytes(blocks.size.toLong() * BLOCK)}")
                    blocks.forEachIndexed { i, p -> coroutineContext.ensureActive(); Native.fill(p, BLOCK, mode, seed + i) }
                    blocks.forEachIndexed { i, p -> coroutineContext.ensureActive(); bad += Native.verify(p, BLOCK, mode, seed + i) }
                }
                errors += bad
            } finally {
                blocks.forEach { Native.free(it, BLOCK) }
            }
        }
        return Rules.ramTest(errors, tested)
    }

    /** Inverte um bit de propósito e confere se o verificador percebe exatamente esse erro. */
    private fun selfTest(): Boolean {
        val p = Native.alloc(4096)
        if (p == 0L) return false
        return try {
            (0..4).all { mode ->
                Native.fill(p, 4096, mode, 7)
                val clean = Native.verify(p, 4096, mode, 7) == 0L
                Native.flipBit(p, 100)
                clean && Native.verify(p, 4096, mode, 7) == 1L
            }
        } finally { Native.free(p, 4096) }
    }

    // ------------------------------------------------------------------ armazenamento

    private suspend fun disk(progress: (String) -> Unit): List<CheckResult> {
        val file = File(ctx.filesDir, "teste-disco.tmp")
        file.delete()
        val free = StatFs(ctx.filesDir.path).availableBytes
        if (free < 500L shl 20) return Group.DISK.items.map { (id, _) ->
            Rules.untested(id, "Pouco espaço livre", "O teste precisa de pelo menos 500 MB livres.", "Libere espaço e repita.")
        }
        val write = ArrayList<Double>(); val read = ArrayList<Double>(); val same = ArrayList<Boolean>()
        var cacheDropped = true
        try {
            repeat(Rules.RUNS) { round ->
                val buf = ByteArray(1 shl 20)
                val random = SplittableRandom()
                val sha = MessageDigest.getInstance("SHA-256")
                var ns = 0L
                progress("Armazenamento: gravando (${round + 1} de ${Rules.RUNS})")
                FileOutputStream(file).use { out ->
                    repeat(DISK_MB) {
                        coroutineContext.ensureActive()
                        fillRandom(buf, random)
                        sha.update(buf)
                        val t = System.nanoTime()
                        out.write(buf)
                        ns += System.nanoTime() - t
                    }
                    val t = System.nanoTime()
                    out.fd.sync() // sem isto mediria só a RAM
                    ns += System.nanoTime() - t
                }
                write += DISK_MB / (ns / 1e9)
                val expected = sha.digest()

                progress("Armazenamento: relendo e conferindo (${round + 1} de ${Rules.RUNS})")
                val sha2 = MessageDigest.getInstance("SHA-256")
                ns = 0
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                    cacheDropped = Native.available && Native.dropFileCache(pfd.fd) && cacheDropped
                    val input = FileInputStream(pfd.fileDescriptor)
                    while (true) {
                        coroutineContext.ensureActive()
                        val t = System.nanoTime()
                        val n = input.read(buf)
                        ns += System.nanoTime() - t
                        if (n < 0) break
                        sha2.update(buf, 0, n)
                    }
                }
                read += DISK_MB / (ns / 1e9)
                same += expected.contentEquals(sha2.digest())
                file.delete()
            }
        } finally {
            file.delete()
        }
        return listOf(
            Rules.diskSpeed("disk_write", write),
            if (cacheDropped) Rules.diskSpeed("disk_read", read)
            else Rules.unavailable("disk_read", "O sistema não deixou esvaziar o cache, e o número mediria a RAM."),
            Rules.integrity(same, DISK_MB.toLong() shl 20),
        )
    }

    private fun fillRandom(buf: ByteArray, r: SplittableRandom) {
        val b = java.nio.ByteBuffer.wrap(buf).asLongBuffer()
        while (b.hasRemaining()) b.put(r.nextLong())
    }

    // ------------------------------------------------------------------ bateria e calor

    private suspend fun battery(progress: (String) -> Unit): List<CheckResult> {
        val temps = ArrayList<Double>(); val volts = ArrayList<Double>(); val health = ArrayList<Rules.Health>()
        var cycles: Int? = null
        repeat(Rules.RUNS) { i ->
            progress("Bateria: leitura ${i + 1} de ${Rules.RUNS}")
            if (i > 0) delay(1500)
            val b = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return@repeat
            if (!b.getBooleanExtra(BatteryManager.EXTRA_PRESENT, true)) return@repeat
            if (b.hasExtra(BatteryManager.EXTRA_TEMPERATURE)) temps += b.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10.0
            Rules.normalizeVolts(b.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0))?.let { volts += it }
            health += when (b.getIntExtra(BatteryManager.EXTRA_HEALTH, 0)) {
                BatteryManager.BATTERY_HEALTH_GOOD -> Rules.Health.GOOD
                BatteryManager.BATTERY_HEALTH_OVERHEAT -> Rules.Health.OVERHEAT
                BatteryManager.BATTERY_HEALTH_COLD -> Rules.Health.COLD
                BatteryManager.BATTERY_HEALTH_DEAD -> Rules.Health.DEAD
                BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> Rules.Health.OVER_VOLTAGE
                BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE -> Rules.Health.FAILURE
                else -> Rules.Health.UNKNOWN
            }
            if (Build.VERSION.SDK_INT >= 34) cycles = b.getIntExtra(BatteryManager.EXTRA_CYCLE_COUNT, -1)
        }
        return listOf(Rules.batteryTemp(temps), Rules.batteryVolt(volts), Rules.batteryHealth(health), Rules.batteryCycles(cycles))
    }

    private fun thermal(): CheckResult = Rules.thermal(
        if (Build.VERSION.SDK_INT >= 29) ctx.getSystemService(PowerManager::class.java).currentThermalStatus else null)

    // ------------------------------------------------------------------ processador

    private fun cpuInfo(): CheckResult {
        val cores = Runtime.getRuntime().availableProcessors()
        fun read(core: Int, name: String): Long? = try {
            File("/sys/devices/system/cpu/cpu$core/cpufreq/$name").readText().trim().toLongOrNull()
                ?.takeIf { it >= 100_000 } // alguns sistemas informam zero
        } catch (_: Exception) { null }
        val max = (0 until cores).mapNotNull { read(it, "cpuinfo_max_freq") }
        val now = (0 until cores).mapNotNull { read(it, "scaling_cur_freq") }
        val freq = if (max.isEmpty()) "frequência: $NOT" else
            "máxima " + max.groupingBy { it }.eachCount().toSortedMap().entries.joinToString(" + ") { "${it.value}x ${ghz(it.key)}" } +
                if (now.isEmpty()) "" else ", agora até ${ghz(now.max())}"
        return CheckResult("cpu_info", Status.OK, "$cores núcleos, $freq",
            "Núcleos lentos economizam bateria e os rápidos entram quando é preciso.")
    }

    private fun ghz(khz: Long) = String.format(java.util.Locale("pt", "BR"), "%.2f GHz", khz / 1e6)

    private suspend fun cpuSpeed(progress: (String) -> Unit): CheckResult {
        if (!Native.available) return Rules.unavailable("cpu_speed", "A parte nativa do app não abriu neste processador.")
        Native.cpuWork(WORK / 4) // aquece: tira o processador do modo de economia
        val sums = HashSet<Long>()
        val single = ArrayList<Double>()
        repeat(Rules.RUNS) {
            coroutineContext.ensureActive()
            progress("Processador: medição ${it + 1} de ${Rules.RUNS}")
            val (ns, sum) = Native.cpuWork(WORK)
            single += WORK / (ns / 1e9) / 1e6
            sums += sum
        }
        progress("Processador: todos os núcleos")
        val cores = Runtime.getRuntime().availableProcessors()
        val t = System.nanoTime()
        coroutineScope { List(cores) { async(Dispatchers.Default) { Native.cpuWork(WORK)[1] } }.awaitAll() }.let { sums += it }
        val multi = WORK.toDouble() * cores / ((System.nanoTime() - t) / 1e9) / 1e6
        return Rules.cpuSpeed(single, multi, sums.size == 1)
    }

    // ------------------------------------------------------------------ fechamentos

    private fun exits(): CheckResult {
        if (Build.VERSION.SDK_INT < 30) return Rules.unavailable("exits", "Exige Android 11 ou mais novo.")
        val since = System.currentTimeMillis() - 7L * 24 * 60 * 60 * 1000
        val list = activityManager.getHistoricalProcessExitReasons(ctx.packageName, 0, 50).filter { it.timestamp >= since }
        return Rules.exits(
            crashes = list.count { it.reason == ApplicationExitInfo.REASON_CRASH || it.reason == ApplicationExitInfo.REASON_CRASH_NATIVE },
            anrs = list.count { it.reason == ApplicationExitInfo.REASON_ANR },
            lowMemory = list.count { it.reason == ApplicationExitInfo.REASON_LOW_MEMORY },
            total = list.size,
        )
    }

    private companion object {
        const val BLOCK = 8 shl 20
        const val DISK_MB = 64
        const val WORK = 40_000_000
        const val NOT = "não disponível neste aparelho"
    }
}
