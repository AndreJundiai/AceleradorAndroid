package com.acelerador.android

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast

/** Botão "Turbo" nas Configurações rápidas: libera RAM sem abrir o app. */
class TurboTileService : TileService() {

    override fun onStartListening() {
        qsTile?.apply {
            state = Tile.STATE_INACTIVE
            label = "Turbo"
            updateTile()
        }
    }

    override fun onClick() {
        qsTile?.apply { state = Tile.STATE_ACTIVE; label = "Otimizando…"; updateTile() }
        Thread {
            val r = Optimizer.boost(applicationContext)
            android.os.Handler(mainLooper).post {
                Toast.makeText(applicationContext,
                    "⚡ ${Optimizer.fmt(r.freedBytes)} de RAM liberados", Toast.LENGTH_SHORT).show()
                qsTile?.apply { state = Tile.STATE_INACTIVE; label = "Turbo"; updateTile() }
            }
        }.start()
    }
}
