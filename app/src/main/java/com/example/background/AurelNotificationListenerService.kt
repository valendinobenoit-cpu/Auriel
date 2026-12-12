package com.example.background

import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import com.example.data.EmployeeRepository
import com.example.data.local.AppDatabase
import com.example.model.CapturedInboxItem
import com.example.model.InboxChannel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

private const val TAG = "AurelNotifListener"
private const val LOCAL_USER_ID = "local_user"

class AurelNotificationListenerService : NotificationListenerService() {

    private val listenerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var employeeRepo: EmployeeRepository

    override fun onCreate() {
        super.onCreate()
        employeeRepo = EmployeeRepository(AppDatabase.getInstance(applicationContext))
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        isConnectedFlag = true
        runCatching { activeNotifications?.forEach { captureNotification(it) } }
    }

    override fun onListenerDisconnected() {
        isConnectedFlag = false
        super.onListenerDisconnected()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        captureNotification(sbn)
    }

    private fun captureNotification(sbn: StatusBarNotification) {
        val pkg = sbn.packageName ?: return
        if (pkg == packageName || pkg == "android" || pkg == "com.android.systemui") return

        val notification = sbn.notification ?: return
        // Ignore ongoing background service status notifications
        if ((notification.flags and Notification.FLAG_ONGOING_EVENT) != 0) return

        val extras = notification.extras ?: Bundle.EMPTY
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val text = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
            ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString()?.trim().orEmpty()
        val subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()?.trim().orEmpty()

        if (title.isBlank() && text.isBlank()) return

        val channel = classifyPackageChannel(pkg, title, text) ?: return
        val appLabel = resolveAppLabel(pkg)

        // Check for a direct RemoteInput reply action (WhatsApp, Messages, Telegram, Gmail, etc.)
        val replyPair = findDirectReplyAction(notification)
        val replyKey = "${pkg}_${sbn.id}_${title.hashCode()}"
        if (replyPair != null) {
            replyActions[replyKey] = replyPair
        }

        val sender = title.ifBlank { appLabel }
        val cleanTitle = if (channel == InboxChannel.EMAIL && subText.isNotBlank()) subText else title
        val preview = if (channel == InboxChannel.EMAIL && subText.isNotBlank()) {
            "$subText — $text".trim(' ', '—')
        } else {
            text
        }

        val itemId = "notif_${pkg}_${sbn.postTime}_${title.hashCode()}"
        listenerScope.launch {
            runCatching {
                employeeRepo.saveInboxItem(
                    CapturedInboxItem(
                        id = itemId,
                        userId = LOCAL_USER_ID,
                        sourceApp = appLabel,
                        packageName = pkg,
                        channel = channel.name,
                        sender = sender,
                        title = cleanTitle.ifBlank { appLabel },
                        bodyPreview = preview.ifBlank { title },
                        canDirectReply = replyPair != null,
                        replyKey = replyKey,
                        replied = false,
                        readByAurel = false,
                        receivedAtEpochMs = sbn.postTime
                    )
                )
            }.onFailure {
                Log.w(TAG, "Failed saving captured inbox item", it)
            }
        }
    }

    private fun resolveAppLabel(pkg: String): String {
        return runCatching {
            val ai = packageManager.getApplicationInfo(pkg, 0)
            packageManager.getApplicationLabel(ai).toString()
        }.getOrElse { pkg.substringAfterLast('.').replaceFirstChar { c -> c.uppercase() } }
    }

    private fun findDirectReplyAction(notification: Notification): Pair<PendingIntent, RemoteInput>? {
        val actions = notification.actions ?: return null
        for (action in actions) {
            val inputs = action.remoteInputs
            if (!inputs.isNullOrEmpty() && action.actionIntent != null) {
                return action.actionIntent to inputs.first()
            }
        }
        return null
    }

    override fun onDestroy() {
        isConnectedFlag = false
        listenerScope.cancel()
        super.onDestroy()
    }

    companion object {
        @Volatile
        private var isConnectedFlag: Boolean = false

        private val replyActions = ConcurrentHashMap<String, Pair<PendingIntent, RemoteInput>>()

        private val EMAIL_PACKAGES = setOf(
            "com.google.android.gm",
            "com.microsoft.office.outlook",
            "com.samsung.android.email.provider",
            "com.yahoo.mobile.client.android.mail",
            "com.readdle.spark",
            "ch.protonmail.android",
            "com.fsck.k9",
            "me.bluemail.mail",
            "com.edisonmail.android"
        )

        private val MESSAGE_PACKAGES = setOf(
            "com.whatsapp",
            "com.whatsapp.w4b",
            "org.telegram.messenger",
            "org.telegram.plus",
            "com.google.android.apps.messaging",
            "com.samsung.android.messaging",
            "com.instagram.android",
            "com.facebook.orca",
            "com.Slack",
            "com.microsoft.teams",
            "com.discord",
            "org.thoughtcrime.securesms"
        )

        private val SOCIAL_NOTIFICATION_PACKAGES = setOf(
            "com.instagram.android",
            "com.instagram.barcelona",
            "com.zhiliaoapp.musically",
            "com.ss.android.ugc.trill",
            "com.facebook.katana",
            "com.facebook.lite",
            "com.linkedin.android",
            "com.twitter.android",
            "com.google.android.youtube"
        )

        fun isConnected(context: Context): Boolean {
            if (isConnectedFlag) return true
            val enabled = android.provider.Settings.Secure.getString(
                context.contentResolver,
                "enabled_notification_listeners"
            ).orEmpty()
            return enabled.contains(context.packageName)
        }

        fun classifyPackageChannel(packageName: String, title: String, text: String): InboxChannel? {
            val lowerPkg = packageName.lowercase(Locale.ROOT)
            return when {
                lowerPkg in EMAIL_PACKAGES || lowerPkg.contains("mail") || lowerPkg.contains("gmail") ->
                    InboxChannel.EMAIL
                lowerPkg in SOCIAL_NOTIFICATION_PACKAGES -> {
                    val combined = "$title $text".lowercase(Locale.ITALIAN)
                    if ("messagg" in combined || "direct" in combined || "rispost" in combined || "inviato" in combined) {
                        InboxChannel.MESSAGE
                    } else {
                        InboxChannel.WORK_ALERT
                    }
                }
                lowerPkg in MESSAGE_PACKAGES ||
                    lowerPkg.contains("whatsapp") ||
                    lowerPkg.contains("telegram") ||
                    lowerPkg.contains("messaging") ||
                    lowerPkg.contains("sms") ->
                    InboxChannel.MESSAGE
                else -> {
                    val combined = "$title $text".lowercase(Locale.ITALIAN)
                    if ("fattura" in combined || "riunione" in combined || "email" in combined ||
                        "appuntamento" in combined || "scadenza" in combined || "bonifico" in combined
                    ) {
                        InboxChannel.WORK_ALERT
                    } else null
                }
            }
        }

        fun hasLiveReplyAction(replyKey: String): Boolean =
            replyKey.isNotBlank() && replyActions.containsKey(replyKey)

        fun sendDirectReply(context: Context, replyKey: String, messageText: String): Boolean {
            val pair = replyActions[replyKey] ?: return false
            val (pendingIntent, remoteInput) = pair
            return try {
                val fillIn = Intent()
                val bundle = Bundle().apply {
                    putCharSequence(remoteInput.resultKey, messageText.trim())
                }
                RemoteInput.addResultsToIntent(arrayOf(remoteInput), fillIn, bundle)
                pendingIntent.send(context, 0, fillIn)
                true
            } catch (e: Exception) {
                Log.w(TAG, "Direct notification reply failed", e)
                false
            }
        }
    }
}
