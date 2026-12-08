package xyz.x91m0n.sne.tile

import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import xyz.x91m0n.sne.R
import xyz.x91m0n.sne.data.AppRepository
import xyz.x91m0n.sne.nfc.RootNfcController
import xyz.x91m0n.sne.util.LocaleHelper
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class SneTileService : TileService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onStartListening() {
        super.onStartListening()
        refreshTileVisuals()
    }

    override fun onClick() {
        super.onClick()
        val repo = AppRepository.getInstance(applicationContext)
        val ctx = LocaleHelper.localizedContext(applicationContext, repo.settings.value.language)
        val nextCard = repo.getNextCardInCycle() ?: run { refreshTileVisuals(); return }

        qsTile?.let { tile ->
            tile.label = ctx.getString(R.string.tile_switching)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) tile.subtitle = nextCard.name
            tile.updateTile()
        }

        scope.launch {
            val res = RootNfcController.applyCard(applicationContext, nextCard, repo.settings.value)
            val time = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
            val srcTag = ctx.getString(R.string.tile_log_label)
            if (res.success) {
                repo.setActiveCardId(nextCard.id)
                repo.appendEventLog("[$time] $srcTag -> ${nextCard.name} (${nextCard.formattedUid()})")
                RootNfcController.notifySurfaces(applicationContext)
            } else {
                repo.appendEventLog("[$time] $srcTag ERR -> ${res.message}")
            }
            refreshTileVisuals()
        }
    }

    override fun onDestroy() { scope.cancel(); super.onDestroy() }

    private fun refreshTileVisuals() {
        val tile = qsTile ?: return
        val repo = AppRepository.getInstance(applicationContext)
        val ctx = LocaleHelper.localizedContext(applicationContext, repo.settings.value.language)
        val active = repo.getActiveCard()
        if (active != null) {
            tile.state = Tile.STATE_ACTIVE
            tile.label = active.name
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) tile.subtitle = active.formattedUid()
        } else {
            tile.state = Tile.STATE_INACTIVE
            tile.label = ctx.getString(R.string.tile_label)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) tile.subtitle = ctx.getString(R.string.tile_stock)
        }
        tile.updateTile()
    }

    companion object {
        fun requestTileRefresh(context: Context) {
            requestListeningState(context.applicationContext, ComponentName(context.applicationContext, SneTileService::class.java))
        }
    }
}
