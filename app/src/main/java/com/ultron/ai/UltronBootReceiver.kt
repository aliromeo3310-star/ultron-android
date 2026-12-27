package com.ultron.ai

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build

class UltronBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action == Intent.ACTION_BOOT_COMPLETED || action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            if (UltronPrefs.isWakeEnabled(context)) {
                val svc = Intent(context, UltronWakeService::class.java).apply {
                    this.action = UltronWakeService.ACTION_START
                }
                try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        context.startForegroundService(svc)
                    } else {
                        context.startService(svc)
                    }
                } catch (_: Exception) {
                }
            }
        }
    }
}
