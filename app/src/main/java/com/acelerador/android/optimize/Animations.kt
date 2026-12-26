package com.acelerador.android.optimize

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings

/** Escala das animações do sistema, com os valores originais guardados para desfazer. */
class Animations(private val ctx: Context) {
    private val keys = listOf(
        Settings.Global.WINDOW_ANIMATION_SCALE, Settings.Global.TRANSITION_ANIMATION_SCALE, Settings.Global.ANIMATOR_DURATION_SCALE)
    private val prefs = ctx.getSharedPreferences("animacoes", Context.MODE_PRIVATE)

    val canChange get() = ctx.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED
    val canUndo get() = prefs.getBoolean("salvo", false)
    fun current(): Float = Settings.Global.getFloat(ctx.contentResolver, keys[0], 1f)

    fun set(scale: Float): Boolean {
        if (!canUndo) prefs.edit().apply {
            keys.forEach { putFloat(it, Settings.Global.getFloat(ctx.contentResolver, it, 1f)) }
            putBoolean("salvo", true)
        }.commit()
        return write { scale }
    }

    fun undo(): Boolean = write { prefs.getFloat(it, 1f) }.also { if (it) prefs.edit().clear().apply() }

    private fun write(value: (String) -> Float): Boolean = try {
        keys.all { Settings.Global.putFloat(ctx.contentResolver, it, value(it)) }
    } catch (_: SecurityException) { false }
}
