package com.cheaterxi.horlogefold

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Relance la détection du pli après un redémarrage ou une mise à jour de l'appli. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED ->
                FoldWatchService.startIfEnabled(context)
        }
    }
}
