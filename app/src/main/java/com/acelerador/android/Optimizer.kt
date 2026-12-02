package com.acelerador.android

import android.Manifest
import android.app.ActivityManager
import android.app.AppOpsManager
import android.app.usage.StorageStatsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.Process
import android.os.StatFs
import android.os.storage.StorageManager
import android.provider.Settings
import java.io.File
import java.util.Locale

/** Toda a lógica de otimização, sem dependências de interface. */
object Optimizer {

    // ---------------------------------------------------------------- status

    data class Mem(val availBytes: Long, val totalBytes: Long, val lowMemory: Boolean) {
        val usedPercent: Int get() = (100 - availBytes * 100 / totalBytes.coerceAtLeast(1)).toInt()
    }

    fun memory(ctx: Context): Mem {
        val am = ctx.getSystemService(ActivityManager::class.java)
        val mi = ActivityManager.MemoryInfo()
        am.getMemoryInfo(mi)
        return Mem(mi.availMem, mi.totalMem, mi.lowMemory)
    }

    data class Disk(val freeBytes: Long, val totalBytes: Long) {
        val usedPercent: Int get() = (100 - freeBytes * 100 / totalBytes.coerceAtLeast(1)).toInt()
    }

    fun storage(): Disk {
        val st = StatFs(Environment.getDataDirectory().path)
        return Disk(st.availableBytes, st.totalBytes)
    }

    /** Temperatura da bateria em °C (aquecimento = Android reduz a velocidade do processador). */
    fun batteryTemp(ctx: Context): Float? {
        val i = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return null
        val t = i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
        return if (t == Int.MIN_VALUE) null else t / 10f
    }

    // ---------------------------------------------------------------- turbo

    data class BoostResult(val appsClosed: Int, val freedBytes: Long, val before: Mem, val after: Mem)

    /**
     * Fecha os processos em segundo plano de todos os apps de usuário (e dos de sistema
     * que não são essenciais), liberando RAM para o app que você está usando.
     * Bloqueante: chame fora da thread principal.
     */
    fun boost(ctx: Context): BoostResult {
        val before = memory(ctx)
        val am = ctx.getSystemService(ActivityManager::class.java)
        val pm = ctx.packageManager
        val me = ctx.packageName
        val keep = protectedPackages(ctx)

        var count = 0
        for (app in pm.getInstalledApplications(0)) {
            val pkg = app.packageName
            if (pkg == me || pkg in keep) continue
            val isSystem = app.flags and ApplicationInfo.FLAG_SYSTEM != 0
            val isUpdatedSystem = app.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP != 0
            // Apps de sistema "puros" (sem atualização da loja) costumam ser essenciais.
            if (isSystem && !isUpdatedSystem) continue
            try {
                am.killBackgroundProcesses(pkg)
                count++
            } catch (_: Throwable) { }
        }
        // Com Shizuku: o próprio sistema encerra TODOS os processos em segundo plano seguros de encerrar.
        if (Shell.ready(ctx)) Shell.run("am kill-all")
        // Também libera o que este próprio app estiver segurando.
        clearOwnCache(ctx)
        System.gc()
        Runtime.getRuntime().gc()
        try { Thread.sleep(1200) } catch (_: InterruptedException) { }
        val after = memory(ctx)
        return BoostResult(count, (after.availBytes - before.availBytes).coerceAtLeast(0), before, after)
    }

    /** Teclado, launcher e papel de parede atuais nunca são fechados (fechar deixaria tudo mais lento). */
    private fun protectedPackages(ctx: Context): Set<String> {
        val set = HashSet<String>()
        try {
            Settings.Secure.getString(ctx.contentResolver, "default_input_method")
                ?.substringBefore('/')?.let { set += it }
        } catch (_: Throwable) { }
        try {
            val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            ctx.packageManager.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY)
                ?.activityInfo?.packageName?.let { set += it }
        } catch (_: Throwable) { }
        try {
            android.app.WallpaperManager.getInstance(ctx).wallpaperInfo?.packageName?.let { set += it }
        } catch (_: Throwable) { }
        return set
    }

    fun clearOwnCache(ctx: Context) {
        ctx.cacheDir?.deleteRecursively()
        ctx.externalCacheDir?.deleteRecursively()
    }

    // ---------------------------------------------------------------- armazenamento

    fun hasAllFilesAccess(ctx: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Environment.isExternalStorageManager()
        else ctx.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    /** Intent do sistema que limpa o cache de TODOS os apps de uma vez (Android 11+). */
    fun clearAllCachesIntent(): Intent? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Intent(StorageManager.ACTION_CLEAR_APP_CACHE) else null

    data class JunkScan(val files: List<File>, val dirs: List<File>, val totalBytes: Long, val apkCount: Int)

    private val junkDirNames = setOf(".thumbnails", ".cache", "cache", "caches", "lost.dir", ".tmp", "tmp", "temp", ".temp", "log", "logs")
    private val junkExt = setOf("tmp", "temp", "log", "bak", "dmp", "chk", "old")

    /**
     * Procura lixo no armazenamento compartilhado: miniaturas, pastas de cache/temp/log,
     * arquivos temporários, instaladores .apk já baixados e pastas vazias.
     * Fotos, vídeos, músicas e documentos nunca entram.
     */
    fun scanJunk(): JunkScan {
        val root = Environment.getExternalStorageDirectory()
        val files = ArrayList<File>()
        val dirs = ArrayList<File>()
        var total = 0L
        var apks = 0

        fun walk(dir: File, depth: Int) {
            if (depth > 12) return
            val children = dir.listFiles() ?: return
            for (f in children) {
                val name = f.name.lowercase(Locale.ROOT)
                if (f.isDirectory) {
                    // Android/data e Android/obb pertencem aos apps (jogos guardam dados lá).
                    if (depth == 0 && name == "android") continue
                    if (name in junkDirNames) {
                        val size = dirSize(f)
                        if (size > 0) { dirs += f; total += size }
                        else if (f.listFiles().isNullOrEmpty()) dirs += f
                        continue
                    }
                    walk(f, depth + 1)
                    if (f.listFiles()?.isEmpty() == true) dirs += f // pasta vazia
                } else {
                    val ext = name.substringAfterLast('.', "")
                    when {
                        ext in junkExt || f.length() == 0L -> { files += f; total += f.length() }
                        ext == "apk" -> { files += f; total += f.length(); apks++ }
                    }
                }
            }
        }
        walk(root, 0)
        return JunkScan(files, dirs, total, apks)
    }

    fun deleteJunk(scan: JunkScan): Long {
        var freed = 0L
        for (f in scan.files) { val s = f.length(); if (f.delete()) freed += s }
        for (d in scan.dirs) { val s = dirSize(d); if (d.deleteRecursively()) freed += s }
        return freed
    }

    private fun dirSize(dir: File): Long =
        dir.walkTopDown().maxDepth(20).filter { it.isFile }.sumOf { it.length() }

    // ---------------------------------------------------------------- animações / sistema

    fun hasSecureSettings(ctx: Context): Boolean =
        ctx.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    fun animationScale(ctx: Context): Float =
        Settings.Global.getFloat(ctx.contentResolver, Settings.Global.WINDOW_ANIMATION_SCALE, 1f)

    /** 0.5 = tudo abre na metade do tempo; 0 = instantâneo. */
    fun setAnimationScale(ctx: Context, scale: Float): Boolean = try {
        val cr = ctx.contentResolver
        Settings.Global.putFloat(cr, Settings.Global.WINDOW_ANIMATION_SCALE, scale)
        Settings.Global.putFloat(cr, Settings.Global.TRANSITION_ANIMATION_SCALE, scale)
        Settings.Global.putFloat(cr, Settings.Global.ANIMATOR_DURATION_SCALE, scale)
        true
    } catch (_: SecurityException) { false }

    /** Desliga as buscas de Wi-Fi/Bluetooth em segundo plano (economiza bateria e CPU). */
    fun disableBackgroundScans(ctx: Context): Boolean = try {
        val cr = ctx.contentResolver
        Settings.Global.putInt(cr, "wifi_scan_always_enabled", 0)
        Settings.Global.putInt(cr, "ble_scan_always_enabled", 0)
        true
    } catch (_: Throwable) { false }

    // ---------------------------------------------------------------- apps esquecidos

    fun hasUsageAccess(ctx: Context): Boolean {
        val ops = ctx.getSystemService(AppOpsManager::class.java)
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
            ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        else
            @Suppress("DEPRECATION")
            ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        return mode == AppOpsManager.MODE_ALLOWED
    }

    data class AppEntry(
        val pkg: String,
        val label: String,
        val lastUsed: Long,      // 0 = sem uso registrado
        val sizeBytes: Long,
    )

    /** Apps de usuário sem uso há [days] dias ou mais, do maior para o menor. */
    fun forgottenApps(ctx: Context, days: Int = 30): List<AppEntry> {
        val now = System.currentTimeMillis()
        val usm = ctx.getSystemService(UsageStatsManager::class.java)
        val ssm = ctx.getSystemService(StorageStatsManager::class.java)
        val lastUse = HashMap<String, Long>()
        usm.queryUsageStats(UsageStatsManager.INTERVAL_BEST, now - 180L * DAY, now)?.forEach {
            if (it.lastTimeUsed > (lastUse[it.packageName] ?: 0L)) lastUse[it.packageName] = it.lastTimeUsed
        }
        val pm = ctx.packageManager
        val cutoff = now - days * DAY
        val out = ArrayList<AppEntry>()
        for (app in pm.getInstalledApplications(0)) {
            if (app.flags and ApplicationInfo.FLAG_SYSTEM != 0) continue
            if (app.packageName == ctx.packageName) continue
            val last = lastUse[app.packageName] ?: 0L
            if (last > cutoff) continue
            // Se o app foi instalado/atualizado recentemente, não está "esquecido".
            val installed = try { pm.getPackageInfo(app.packageName, 0).firstInstallTime } catch (_: Throwable) { 0L }
            if (installed > cutoff) continue
            val size = try {
                val s = ssm.queryStatsForPackage(app.storageUuid, app.packageName, Process.myUserHandle())
                s.appBytes + s.dataBytes + s.cacheBytes
            } catch (_: Throwable) { 0L }
            out += AppEntry(app.packageName, app.loadLabel(pm).toString(), last, size)
        }
        return out.sortedByDescending { it.sizeBytes }
    }

    const val DAY = 24L * 60 * 60 * 1000

    // ---------------------------------------------------------------- util

    fun fmt(bytes: Long): String {
        val b = bytes.toDouble()
        return when {
            b >= 1L shl 30 -> String.format(Locale("pt", "BR"), "%.1f GB", b / (1L shl 30))
            b >= 1L shl 20 -> String.format(Locale("pt", "BR"), "%.0f MB", b / (1L shl 20))
            b >= 1L shl 10 -> String.format(Locale("pt", "BR"), "%.0f KB", b / (1L shl 10))
            else -> "$bytes B"
        }
    }
}
