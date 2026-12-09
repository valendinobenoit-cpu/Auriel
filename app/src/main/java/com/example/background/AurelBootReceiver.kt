package com.example.background

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.ai.IntegrationsPreferencesStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private const val TAG = "AurelBootReceiver"

/**
 * Restores AUREL's Always-On notification and command service automatically after
 * device reboot or app update whenever the user previously enabled Always-On mode.
 */
class AurelBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            return
        }

        val pendingResult = goAsync()
        val appContext = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val prefs = IntegrationsPreferencesStore(appContext)
                val bgConfig = prefs.backgroundControlConfig.first()
                if (bgConfig.alwaysOnEnabled) {
                    AurelBackgroundService.startAlwaysOnAfterBoot(
                        context = appContext,
                        enableWakeWord = bgConfig.wakeWordEnabled
                    )
                }
            } catch (e: Exception) {
                Log.w(TAG, "Unable to restore Always-On Aurel on boot", e)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
