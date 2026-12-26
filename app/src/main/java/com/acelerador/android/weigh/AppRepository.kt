package com.acelerador.android.weigh

import android.app.AppOpsManager
import android.app.usage.StorageStatsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.os.Build
import android.os.Process

data class AppWeight(
    val pkg: String,
    val label: String,
    val system: Boolean,
    val foregroundMs: Long,   // nos últimos 7 dias
    val lastUsed: Long,       // 0 = sem registro
    val installed: Long,
    val totalBytes: Long?,    // null = o sistema não informou
    val cacheBytes: Long?,
) {
    fun forgotten(now: Long, days: Int = 30): Boolean {
        val limit = now - days * DAY
        return !system && lastUsed < limit && installed < limit
    }
    companion object { const val DAY = 24L * 60 * 60 * 1000 }
}

/** Uso e espaço dos apps que têm ícone na tela inicial. */
class AppRepository(private val ctx: Context) {

    fun hasAccess(): Boolean {
        val ops = ctx.getSystemService(AppOpsManager::class.java)
        val mode = if (Build.VERSION.SDK_INT >= 29)
            ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        else @Suppress("DEPRECATION")
            ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun load(alive: () -> Unit = {}): List<AppWeight> {
        val now = System.currentTimeMillis()
        val usage = ctx.getSystemService(UsageStatsManager::class.java)
        val storage = ctx.getSystemService(StorageStatsManager::class.java)
        val pm = ctx.packageManager
        val week = usage.queryAndAggregateUsageStats(now - 7 * AppWeight.DAY, now)
        val last = HashMap<String, Long>()
        for (span in listOf(7L, 30L, 180L)) usage.queryUsageStats(UsageStatsManager.INTERVAL_BEST, now - span * AppWeight.DAY, now)
            .orEmpty().forEach { last[it.packageName] = maxOf(last[it.packageName] ?: 0, it.lastTimeUsed) }

        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(launcher, 0).map { it.activityInfo.applicationInfo }.distinctBy { it.packageName }
            .filter { it.packageName != ctx.packageName }
            .map { app ->
                alive()
                val stats = try {
                    storage.queryStatsForPackage(app.storageUuid, app.packageName, Process.myUserHandle())
                } catch (_: Exception) { null }
                AppWeight(
                    pkg = app.packageName,
                    label = app.loadLabel(pm).toString(),
                    system = app.flags and ApplicationInfo.FLAG_SYSTEM != 0,
                    foregroundMs = week[app.packageName]?.totalTimeInForeground ?: 0,
                    lastUsed = last[app.packageName] ?: 0,
                    installed = try { pm.getPackageInfo(app.packageName, 0).firstInstallTime } catch (_: Exception) { now },
                    totalBytes = stats?.let { it.appBytes + it.dataBytes }, // dataBytes já inclui o cache
                    cacheBytes = stats?.cacheBytes,
                )
            }
    }
}
