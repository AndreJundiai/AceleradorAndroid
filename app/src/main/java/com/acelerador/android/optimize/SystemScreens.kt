package com.acelerador.android.optimize

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.storage.StorageManager
import android.provider.Settings

/** Abre telas do Android. Se o fabricante removeu a tela pedida, tenta a próxima opção. */
object SystemScreens {
    private fun pkg(name: String) = Uri.fromParts("package", name, null)

    private fun open(ctx: Context, vararg options: Intent): Boolean = options.any {
        try { ctx.startActivity(it); true } catch (_: Exception) { false }
    }

    fun appDetails(ctx: Context, name: String) = open(ctx,
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg(name)), Intent(Settings.ACTION_APPLICATION_SETTINGS), Intent(Settings.ACTION_SETTINGS))
    fun uninstall(ctx: Context, name: String) = open(ctx, Intent(Intent.ACTION_DELETE, pkg(name)),
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg(name)))
    fun battery(ctx: Context) = open(ctx, Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS), Intent(Settings.ACTION_SETTINGS))
    fun storage(ctx: Context) = open(ctx, Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS), Intent(Settings.ACTION_SETTINGS))
    fun developer(ctx: Context) = open(ctx, Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS), Intent(Settings.ACTION_DEVICE_INFO_SETTINGS), Intent(Settings.ACTION_SETTINGS))
    fun wifi(ctx: Context) = open(ctx, Intent(Settings.ACTION_WIFI_SETTINGS), Intent(Settings.ACTION_SETTINGS))
    fun bluetooth(ctx: Context) = open(ctx, Intent(Settings.ACTION_BLUETOOTH_SETTINGS), Intent(Settings.ACTION_SETTINGS))
    fun usageAccess(ctx: Context) = open(ctx, Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, pkg(ctx.packageName)),
        Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS), Intent(Settings.ACTION_SETTINGS))
    fun allFiles(ctx: Context) = Build.VERSION.SDK_INT >= 30 && open(ctx,
        Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, pkg(ctx.packageName)), Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
    /** O próprio Android pergunta antes de limpar. Exige acesso a todos os arquivos. */
    fun clearAllCaches(ctx: Context) = Build.VERSION.SDK_INT >= 30 && open(ctx, Intent(StorageManager.ACTION_CLEAR_APP_CACHE))
    fun shizuku(ctx: Context) = open(ctx, *listOfNotNull(ctx.packageManager.getLaunchIntentForPackage(Shell.SHIZUKU_PKG),
        Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=${Shell.SHIZUKU_PKG}")),
        Intent(Intent.ACTION_VIEW, Uri.parse("https://shizuku.rikka.app/download/"))).toTypedArray())
}
