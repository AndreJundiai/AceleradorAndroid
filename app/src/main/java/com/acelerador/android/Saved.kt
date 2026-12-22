package com.acelerador.android

import android.content.Context
import android.provider.Settings

/** Guarda os valores originais do sistema antes da primeira mudança, para poder desfazer. */
object Saved {
    private val SCALES = listOf("window_animation_scale", "transition_animation_scale", "animator_duration_scale")
    private val SCANS = listOf("wifi_scan_always_enabled", "ble_scan_always_enabled")

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("saved", Context.MODE_PRIVATE)

    fun hasSnapshot(ctx: Context) = prefs(ctx).getBoolean("snapshot", false)

    /** Chame fora da thread principal quando o Shizuku puder estar ativo. */
    @Synchronized fun snapshot(ctx: Context) {
        val p = prefs(ctx)
        if (p.getBoolean("snapshot", false)) return
        val e = p.edit()
        for (k in SCALES + SCANS) {
            val v = try { Settings.Global.getString(ctx.contentResolver, k) } catch (_: SecurityException) { null }
                ?: if (Shell.ready(ctx)) Shell.run("settings get global $k").takeIf { it.ok }?.out else null
            // Ausente: animação padrão é 1; para as buscas, 0 é o padrão do Android.
            e.putString(k, v?.takeIf { it.toFloatOrNull() != null } ?: if (k in SCALES) "1" else "0")
        }
        e.putBoolean("snapshot", true).commit()
    }

    fun restore(ctx: Context): Boolean {
        val p = prefs(ctx)
        val ok = try {
            (SCALES + SCANS).all { k ->
                p.getString(k, null)?.let { Settings.Global.putString(ctx.contentResolver, k, it) } ?: true
            }
        } catch (_: SecurityException) { false }
        if (ok) p.edit().clear().commit()
        return ok
    }

    // Apps congelados/bloqueados por aqui continuam na lista, para dar para desfazer.
    private fun apps(ctx: Context) = ctx.getSharedPreferences("apps", Context.MODE_PRIVATE)
    fun managed(ctx: Context): Set<String> = marked(ctx, "frozen") + marked(ctx, "blocked")
    fun marked(ctx: Context, kind: String): Set<String> = apps(ctx).getStringSet(kind, emptySet())!!.toSet()
    @Synchronized fun mark(ctx: Context, kind: String, pkg: String, on: Boolean) {
        val s = marked(ctx, kind)
        apps(ctx).edit().putStringSet(kind, if (on) s + pkg else s - pkg).apply()
    }
}
