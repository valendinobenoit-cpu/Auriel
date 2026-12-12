package com.example.control

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.AlarmClock
import android.provider.ContactsContract
import android.provider.MediaStore
import android.provider.Settings
import android.view.KeyEvent
import androidx.core.content.ContextCompat
import com.example.model.ButlerActionType
import com.example.model.ButlerAiReply
import com.example.model.SocialPlatform
import java.net.URLEncoder
import java.util.Locale

import android.app.role.RoleManager

data class DeviceCapabilitiesSnapshot(
    val microphoneGranted: Boolean = false,
    val notificationsGranted: Boolean = true,
    val contactsGranted: Boolean = false,
    val callPhoneGranted: Boolean = false,
    val writeSettingsGranted: Boolean = false,
    val dndPolicyGranted: Boolean = false,
    val accessibilityActive: Boolean = false,
    val notificationListenerActive: Boolean = false,
    val batteryOptimizationIgnored: Boolean = false,
    val backgroundServiceRunning: Boolean = false,
    val defaultAssistantActive: Boolean = false
)

data class DeviceActionResult(
    val handled: Boolean,
    val succeeded: Boolean,
    val feedbackIt: String,
    val needsSettingsAction: String? = null
)

object DeviceControlManager {

    fun isDefaultDigitalAssistant(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val roleHeld = runCatching {
                val rm = context.getSystemService(RoleManager::class.java)
                rm?.isRoleAvailable(RoleManager.ROLE_ASSISTANT) == true &&
                    rm.isRoleHeld(RoleManager.ROLE_ASSISTANT)
            }.getOrDefault(false)
            if (roleHeld) return true
        }
        val pkg = context.packageName
        val secureAssistant = runCatching {
            Settings.Secure.getString(context.contentResolver, "assistant").orEmpty()
        }.getOrDefault("")
        val secureVoice = runCatching {
            Settings.Secure.getString(context.contentResolver, "voice_interaction_service").orEmpty()
        }.getOrDefault("")
        return secureAssistant.contains(pkg) || secureVoice.contains(pkg)
    }

    fun createDigitalAssistantSetupIntent(context: Context): Intent {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val roleIntent = runCatching {
                val rm = context.getSystemService(RoleManager::class.java)
                if (rm != null &&
                    rm.isRoleAvailable(RoleManager.ROLE_ASSISTANT) &&
                    !rm.isRoleHeld(RoleManager.ROLE_ASSISTANT)
                ) {
                    rm.createRequestRoleIntent(RoleManager.ROLE_ASSISTANT)
                } else null
            }.getOrNull()
            if (roleIntent != null) return roleIntent
        }
        return Intent(Settings.ACTION_VOICE_INPUT_SETTINGS)
    }

    fun getCapabilitiesSnapshot(
        context: Context,
        backgroundServiceRunning: Boolean
    ): DeviceCapabilitiesSnapshot {
        val mic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        val notif = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else true
        val contacts = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) ==
            PackageManager.PERMISSION_GRANTED
        val callPhone = ContextCompat.checkSelfPermission(context, Manifest.permission.CALL_PHONE) ==
            PackageManager.PERMISSION_GRANTED
        val writeSettings = Settings.System.canWrite(context)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        val dnd = nm?.isNotificationPolicyAccessGranted == true
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val batteryIgnored = pm?.isIgnoringBatteryOptimizations(context.packageName) == true

        return DeviceCapabilitiesSnapshot(
            microphoneGranted = mic,
            notificationsGranted = notif,
            contactsGranted = contacts,
            callPhoneGranted = callPhone,
            writeSettingsGranted = writeSettings,
            dndPolicyGranted = dnd,
            accessibilityActive = AurelAccessibilityService.isConnected(),
            notificationListenerActive = com.example.background.AurelNotificationListenerService.isConnected(context),
            batteryOptimizationIgnored = batteryIgnored,
            backgroundServiceRunning = backgroundServiceRunning,
            defaultAssistantActive = isDefaultDigitalAssistant(context)
        )
    }

    fun executeAction(context: Context, reply: ButlerAiReply): DeviceActionResult {
        val title = reply.actionTitle?.trim().orEmpty()
        val notes = reply.actionNotes?.trim().orEmpty()
        val category = reply.actionCategory?.trim().orEmpty()

        return when (reply.actionType) {
            ButlerActionType.OPEN_APP -> openAppByName(context, title)
            ButlerActionType.CALL_CONTACT -> callContactOrNumber(context, title)
            ButlerActionType.SEND_SMS -> composeSms(context, title, notes)
            ButlerActionType.SEND_WHATSAPP -> composeWhatsApp(context, title, notes)
            ButlerActionType.SEND_EMAIL -> composeEmail(context, title, category, notes)
            ButlerActionType.SET_SYSTEM_TIMER -> {
                val minutes = reply.delayMinutes ?: title.filter { it.isDigit() }.toIntOrNull() ?: 5
                setSystemTimer(context, minutes * 60, notes.ifBlank { title.ifBlank { "Timer AUREL" } })
            }
            ButlerActionType.SET_SYSTEM_ALARM -> setSystemAlarmFromText(context, title, notes)
            ButlerActionType.TORCH_ON -> toggleTorch(context, true)
            ButlerActionType.TORCH_OFF -> toggleTorch(context, false)
            ButlerActionType.VOLUME_UP -> adjustVolume(context, AudioManager.ADJUST_RAISE)
            ButlerActionType.VOLUME_DOWN -> adjustVolume(context, AudioManager.ADJUST_LOWER)
            ButlerActionType.VOLUME_MUTE -> setMute(context, true)
            ButlerActionType.VOLUME_MAX -> setMaxVolume(context)
            ButlerActionType.DND_ON -> setDoNotDisturb(context, true)
            ButlerActionType.DND_OFF -> setDoNotDisturb(context, false)
            ButlerActionType.BRIGHTNESS_SET -> setBrightness(context, reply.delayMinutes ?: 75)
            ButlerActionType.OPEN_SETTINGS_PANEL -> openSettingsPanel(context, title)
            ButlerActionType.NAVIGATE_TO -> navigateTo(context, title)
            ButlerActionType.WEB_SEARCH -> searchWeb(context, title)
            ButlerActionType.PLAY_MEDIA -> controlMedia(context, category.ifBlank { "PLAY" }, title)
            ButlerActionType.GLOBAL_NAV -> performAccessibilityNav(title)
            ButlerActionType.SCROLL_SCREEN -> performAccessibilityScroll(title.ifBlank { "DOWN" })
            ButlerActionType.TAP_SCREEN_ELEMENT -> tapScreenElement(title)
            ButlerActionType.TYPE_ON_SCREEN -> typeOnFocusedField(title)
            ButlerActionType.READ_SCREEN -> readScreenState()
            ButlerActionType.NONE,
            ButlerActionType.ADD_REMINDER,
            ButlerActionType.ADD_APPOINTMENT,
            ButlerActionType.ADD_TASK,
            ButlerActionType.SAVE_MEMORY,
            ButlerActionType.GENERATE_BRIEFING,
            ButlerActionType.READ_INBOX,
            ButlerActionType.REPLY_INBOX,
            ButlerActionType.ORGANIZE_FOLDER,
            ButlerActionType.CREATE_PRESENTATION,
            ButlerActionType.CREATE_DOCUMENT,
            ButlerActionType.RUN_AUTOPILOT,
            ButlerActionType.START_AUTONOMOUS_GOAL,
            ButlerActionType.PROACTIVE_CHECK,
            ButlerActionType.CREATE_SOCIAL_DRAFT,
            ButlerActionType.ANALYZE_SOCIAL -> DeviceActionResult(
                handled = false,
                succeeded = true,
                feedbackIt = ""
            )
        }
    }

    fun toggleTorch(context: Context, enable: Boolean): DeviceActionResult {
        return try {
            val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val cameraId = cm.cameraIdList.firstOrNull { id ->
                cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            } ?: return DeviceActionResult(true, false, "Nessun flash torcia rilevato sul dispositivo.")
            cm.setTorchMode(cameraId, enable)
            DeviceActionResult(true, true, if (enable) "Torcia accesa." else "Torcia spenta.")
        } catch (e: Exception) {
            DeviceActionResult(true, false, "Impossibile controllare la torcia: ${e.localizedMessage}")
        }
    }

    fun adjustVolume(context: Context, direction: Int): DeviceActionResult {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        am.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, AudioManager.FLAG_SHOW_UI)
        val label = if (direction == AudioManager.ADJUST_RAISE) "Volume aumentato." else "Volume ridotto."
        return DeviceActionResult(true, true, label)
    }

    fun setMaxVolume(context: Context): DeviceActionResult {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        am.setStreamVolume(AudioManager.STREAM_MUSIC, max, AudioManager.FLAG_SHOW_UI)
        return DeviceActionResult(true, true, "Volume multimediale impostato al massimo.")
    }

    fun setMute(context: Context, mute: Boolean): DeviceActionResult {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        am.adjustStreamVolume(
            AudioManager.STREAM_MUSIC,
            if (mute) AudioManager.ADJUST_MUTE else AudioManager.ADJUST_UNMUTE,
            AudioManager.FLAG_SHOW_UI
        )
        return DeviceActionResult(true, true, if (mute) "Audio silenziato." else "Audio riattivato.")
    }

    fun setDoNotDisturb(context: Context, enable: Boolean): DeviceActionResult {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (!nm.isNotificationPolicyAccessGranted) {
            openActivitySafe(context, Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
            return DeviceActionResult(
                handled = true,
                succeeded = false,
                feedbackIt = "Serve l'autorizzazione Non Disturbare nelle impostazioni aperte ora.",
                needsSettingsAction = Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS
            )
        }
        nm.setInterruptionFilter(
            if (enable) NotificationManager.INTERRUPTION_FILTER_PRIORITY
            else NotificationManager.INTERRUPTION_FILTER_ALL
        )
        return DeviceActionResult(
            handled = true,
            succeeded = true,
            feedbackIt = if (enable) "Modalità Non Disturbare attivata." else "Modalità Non Disturbare disattivata."
        )
    }

    fun setBrightness(context: Context, percent: Int): DeviceActionResult {
        if (!Settings.System.canWrite(context)) {
            val intent = Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS).apply {
                data = Uri.parse("package:${context.packageName}")
            }
            openActivitySafe(context, intent)
            return DeviceActionResult(
                handled = true,
                succeeded = false,
                feedbackIt = "Per modificare la luminosità consenta la modifica delle impostazioni di sistema.",
                needsSettingsAction = Settings.ACTION_MANAGE_WRITE_SETTINGS
            )
        }
        val clamped = percent.coerceIn(5, 100)
        val brightness255 = ((clamped / 100f) * 255f).toInt().coerceIn(10, 255)
        Settings.System.putInt(
            context.contentResolver,
            Settings.System.SCREEN_BRIGHTNESS_MODE,
            Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
        )
        Settings.System.putInt(
            context.contentResolver,
            Settings.System.SCREEN_BRIGHTNESS,
            brightness255
        )
        return DeviceActionResult(true, true, "Luminosità impostata al $clamped%.")
    }

    fun openAppByName(context: Context, appQuery: String): DeviceActionResult {
        val clean = appQuery.trim().lowercase(Locale.ITALIAN)
        if (clean.isEmpty()) {
            return DeviceActionResult(true, false, "Specifichi il nome dell'app da aprire.")
        }
        val pm = context.packageManager
        val mainIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = pm.queryIntentActivities(mainIntent, 0)

        val exactOrContains = apps.firstOrNull { info ->
            val label = info.loadLabel(pm).toString().lowercase(Locale.ITALIAN)
            label == clean
        } ?: apps.firstOrNull { info ->
            val label = info.loadLabel(pm).toString().lowercase(Locale.ITALIAN)
            val pkg = info.activityInfo.packageName.lowercase(Locale.ROOT)
            label.contains(clean) || clean.contains(label) || pkg.contains(clean.replace(" ", ""))
        }

        if (exactOrContains == null) {
            return DeviceActionResult(true, false, "Non ho trovato l'app \"$appQuery\" installata sul dispositivo.")
        }

        val launch = pm.getLaunchIntentForPackage(exactOrContains.activityInfo.packageName)
            ?: return DeviceActionResult(true, false, "Impossibile avviare ${exactOrContains.loadLabel(pm)}.")
        return if (openActivitySafe(context, launch)) {
            DeviceActionResult(true, true, "Apro ${exactOrContains.loadLabel(pm)}.")
        } else {
            DeviceActionResult(true, false, "Impossibile avviare ${exactOrContains.loadLabel(pm)}.")
        }
    }

    fun callContactOrNumber(context: Context, target: String): DeviceActionResult {
        val resolved = resolvePhoneTarget(context, target)
        if (resolved == null) {
            return DeviceActionResult(
                true,
                false,
                "Numero non trovato per \"$target\". Verifichi il permesso Contatti o detti il numero."
            )
        }
        val uri = Uri.parse("tel:${Uri.encode(resolved.second)}")
        val hasCallPerm = ContextCompat.checkSelfPermission(context, Manifest.permission.CALL_PHONE) ==
            PackageManager.PERMISSION_GRANTED
        val intent = if (hasCallPerm) Intent(Intent.ACTION_CALL, uri) else Intent(Intent.ACTION_DIAL, uri)
        openActivitySafe(context, intent)
        val verb = if (hasCallPerm) "Avvio la chiamata a" else "Apro il tastierino per chiamare"
        return DeviceActionResult(true, true, "$verb ${resolved.first}.")
    }

    fun composeSms(context: Context, target: String, body: String): DeviceActionResult {
        val resolved = resolvePhoneTarget(context, target)
        val number = resolved?.second ?: ""
        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${Uri.encode(number)}")).apply {
            if (body.isNotBlank()) putExtra("sms_body", body)
        }
        return if (openActivitySafe(context, intent)) {
            DeviceActionResult(true, true, "Preparato messaggio SMS per ${resolved?.first ?: target}.")
        } else {
            DeviceActionResult(true, false, "Nessuna app SMS trovata sul dispositivo.")
        }
    }

    fun composeWhatsApp(context: Context, target: String, body: String): DeviceActionResult {
        val resolved = resolvePhoneTarget(context, target)
        val digits = resolved?.second?.filter { it.isDigit() }.orEmpty()
        val encodedBody = URLEncoder.encode(body, "UTF-8")
        val uri = if (digits.isNotBlank()) {
            Uri.parse("https://wa.me/$digits?text=$encodedBody")
        } else {
            Uri.parse("https://wa.me/?text=$encodedBody")
        }
        return if (openActivitySafe(context, Intent(Intent.ACTION_VIEW, uri))) {
            DeviceActionResult(true, true, "Apro WhatsApp per ${resolved?.first ?: target}.")
        } else {
            openAppByName(context, "WhatsApp")
        }
    }

    fun composeEmail(context: Context, target: String, subject: String, body: String): DeviceActionResult {
        val email = if (target.contains("@")) target.trim() else (lookupEmailByName(context, target) ?: "")
        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$email")).apply {
            if (subject.isNotBlank()) putExtra(Intent.EXTRA_SUBJECT, subject)
            if (body.isNotBlank()) putExtra(Intent.EXTRA_TEXT, body)
        }
        return if (openActivitySafe(context, intent)) {
            DeviceActionResult(true, true, "Apro il client email per ${email.ifBlank { target.ifBlank { "il destinatario" } }}.")
        } else {
            DeviceActionResult(true, false, "Nessun client email configurato sul dispositivo.")
        }
    }

    fun setSystemTimer(context: Context, seconds: Int, label: String): DeviceActionResult {
        val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
            putExtra(AlarmClock.EXTRA_LENGTH, seconds.coerceAtLeast(1))
            putExtra(AlarmClock.EXTRA_MESSAGE, label.ifBlank { "Timer AUREL" })
            putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        }
        return if (openActivitySafe(context, intent)) {
            DeviceActionResult(true, true, "Timer di sistema avviato.")
        } else {
            DeviceActionResult(true, false, "Nessuna app Orologio disponibile per impostare il timer.")
        }
    }

    fun setSystemAlarmFromText(context: Context, hhmm: String, label: String): DeviceActionResult {
        val match = Regex("(\\d{1,2})[:.](\\d{2})").find(hhmm)
        val hour = match?.groupValues?.getOrNull(1)?.toIntOrNull()?.coerceIn(0, 23) ?: 7
        val minute = match?.groupValues?.getOrNull(2)?.toIntOrNull()?.coerceIn(0, 59) ?: 0
        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, hour)
            putExtra(AlarmClock.EXTRA_MINUTES, minute)
            putExtra(AlarmClock.EXTRA_MESSAGE, label.ifBlank { "Sveglia AUREL" })
            putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        }
        return if (openActivitySafe(context, intent)) {
            DeviceActionResult(true, true, "Sveglia di sistema impostata alle %d:%02d.".format(hour, minute))
        } else {
            DeviceActionResult(true, false, "Impossibile impostare la sveglia nell'app Orologio.")
        }
    }

    fun openSettingsPanel(context: Context, panelType: String): DeviceActionResult {
        val action = when (panelType.trim().uppercase()) {
            "WIFI", "WI-FI" -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) Settings.Panel.ACTION_WIFI else Settings.ACTION_WIFI_SETTINGS
            "INTERNET", "DATI" -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) Settings.Panel.ACTION_INTERNET_CONNECTIVITY else Settings.ACTION_WIRELESS_SETTINGS
            "BLUETOOTH" -> Settings.ACTION_BLUETOOTH_SETTINGS
            "VOLUME", "AUDIO" -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) Settings.Panel.ACTION_VOLUME else Settings.ACTION_SOUND_SETTINGS
            "DISPLAY", "SCHERMO", "LUMINOSITA" -> Settings.ACTION_DISPLAY_SETTINGS
            "LOCATION", "GPS", "POSIZIONE" -> Settings.ACTION_LOCATION_SOURCE_SETTINGS
            "BATTERY", "BATTERIA" -> Settings.ACTION_BATTERY_SAVER_SETTINGS
            "ACCESSIBILITY", "ACCESSIBILITA" -> Settings.ACTION_ACCESSIBILITY_SETTINGS
            else -> Settings.ACTION_SETTINGS
        }
        return if (openActivitySafe(context, Intent(action))) {
            DeviceActionResult(true, true, "Pannello impostazioni aperto.")
        } else {
            openActivitySafe(context, Intent(Settings.ACTION_SETTINGS))
            DeviceActionResult(true, true, "Impostazioni aperte.")
        }
    }

    fun navigateTo(context: Context, destination: String): DeviceActionResult {
        val clean = destination.trim()
        if (clean.isEmpty()) return DeviceActionResult(true, false, "Indichi la destinazione per il navigatore.")
        val navIntent = Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=${Uri.encode(clean)}"))
        if (openActivitySafe(context, navIntent)) {
            return DeviceActionResult(true, true, "Navigazione avviata verso $clean.")
        }
        val geoIntent = Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=${Uri.encode(clean)}"))
        return if (openActivitySafe(context, geoIntent)) {
            DeviceActionResult(true, true, "Apro la mappa per $clean.")
        } else {
            DeviceActionResult(true, false, "Nessun navigatore o app mappe installato.")
        }
    }

    fun searchWeb(context: Context, query: String): DeviceActionResult {
        val clean = query.trim()
        if (clean.isEmpty()) return DeviceActionResult(true, false, "Specifichi cosa cercare.")
        val intent = Intent(Intent.ACTION_WEB_SEARCH).apply {
            putExtra("query", clean)
        }
        if (openActivitySafe(context, intent)) {
            return DeviceActionResult(true, true, "Ricerca web avviata per $clean.")
        }
        val browser = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=${Uri.encode(clean)}"))
        return if (openActivitySafe(context, browser)) {
            DeviceActionResult(true, true, "Apro la ricerca nel browser.")
        } else {
            DeviceActionResult(true, false, "Nessun browser disponibile.")
        }
    }

    fun controlMedia(context: Context, command: String, query: String?): DeviceActionResult {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val keyCode = when (command.trim().uppercase()) {
            "PAUSE", "PAUSA", "STOP" -> KeyEvent.KEYCODE_MEDIA_PAUSE
            "RESUME", "RIPRENDI" -> KeyEvent.KEYCODE_MEDIA_PLAY
            "NEXT", "PROSSIMO", "AVANTI" -> KeyEvent.KEYCODE_MEDIA_NEXT
            "PREVIOUS", "PRECEDENTE", "INDIETRO" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            else -> {
                if (!query.isNullOrBlank()) {
                    val mediaIntent = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).apply {
                        putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")
                        putExtra("query", query)
                    }
                    if (openActivitySafe(context, mediaIntent)) {
                        return DeviceActionResult(true, true, "Riproduzione avviata per \"$query\".")
                    }
                }
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
            }
        }
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
        return DeviceActionResult(true, true, "Comando multimediale inviato.")
    }

    private fun performAccessibilityNav(actionKey: String): DeviceActionResult {
        val service = AurelAccessibilityService.instance
            ?: return DeviceActionResult(
                true,
                false,
                "Attivi \"AUREL Controllo Dispositivo\" in Accessibilità per eseguire azioni di sistema.",
                needsSettingsAction = Settings.ACTION_ACCESSIBILITY_SETTINGS
            )
        val ok = service.performNavigationAction(actionKey)
        return DeviceActionResult(
            handled = true,
            succeeded = ok,
            feedbackIt = if (ok) "Comando di sistema eseguito." else "Azione di sistema non supportata su questo schermo."
        )
    }

    private fun performAccessibilityScroll(direction: String): DeviceActionResult {
        val service = AurelAccessibilityService.instance
            ?: return DeviceActionResult(
                true,
                false,
                "Attivi \"AUREL Controllo Dispositivo\" in Accessibilità per scorrere le schermate.",
                needsSettingsAction = Settings.ACTION_ACCESSIBILITY_SETTINGS
            )
        val ok = service.performScroll(direction)
        return DeviceActionResult(true, ok, if (ok) "Schermo scorso." else "Impossibile scorrere questo schermo.")
    }

    private fun tapScreenElement(targetText: String): DeviceActionResult {
        val service = AurelAccessibilityService.instance
            ?: return DeviceActionResult(
                true,
                false,
                "Attivi \"AUREL Controllo Dispositivo\" in Accessibilità per interagire con gli elementi sullo schermo.",
                needsSettingsAction = Settings.ACTION_ACCESSIBILITY_SETTINGS
            )
        val ok = service.tapNodeByText(targetText)
        return DeviceActionResult(
            true,
            ok,
            if (ok) "Ho premuto \"$targetText\"." else "Non trovo \"$targetText\" sullo schermo corrente."
        )
    }

    private fun typeOnFocusedField(text: String): DeviceActionResult {
        val service = AurelAccessibilityService.instance
            ?: return DeviceActionResult(
                true,
                false,
                "Attivi \"AUREL Controllo Dispositivo\" in Accessibilità per scrivere nei campi di testo.",
                needsSettingsAction = Settings.ACTION_ACCESSIBILITY_SETTINGS
            )
        val ok = service.typeTextIntoFocusedField(text)
        return DeviceActionResult(
            true,
            ok,
            if (ok) "Testo inserito nel campo attivo." else "Nessun campo di testo selezionato sullo schermo."
        )
    }

    private fun readScreenState(): DeviceActionResult {
        val service = AurelAccessibilityService.instance
            ?: return DeviceActionResult(
                true,
                false,
                "Attivi \"AUREL Controllo Dispositivo\" in Accessibilità per consentirmi di leggere le schermate delle altre app.",
                needsSettingsAction = Settings.ACTION_ACCESSIBILITY_SETTINGS
            )
        val summary = service.captureScreenSummary()
        return DeviceActionResult(
            true,
            summary.isNotBlank(),
            summary.ifBlank { "Nessun testo leggibile nella finestra attiva." }
        )
    }

    private fun resolvePhoneTarget(context: Context, rawTarget: String): Pair<String, String>? {
        val clean = rawTarget.trim()
        if (clean.isEmpty()) return null
        val digitsOnly = clean.filter { it.isDigit() || it == '+' }
        if (digitsOnly.length >= 3 && clean.count { it.isLetter() } <= 1) {
            return clean to digitsOnly
        }
        val hasContacts = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) ==
            PackageManager.PERMISSION_GRANTED
        if (!hasContacts) return null

        val uri = ContactsContract.CommonDataKinds.Phone.CONTENT_URI
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER
        )
        val selection = "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?"
        val args = arrayOf("%$clean%")
        return try {
            context.contentResolver.query(uri, projection, selection, args, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val name = cursor.getString(0)?.trim().orEmpty().ifBlank { clean }
                    val num = cursor.getString(1)?.trim().orEmpty()
                    if (num.isNotBlank()) name to num else null
                } else null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun lookupEmailByName(context: Context, name: String): String? {
        val hasContacts = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) ==
            PackageManager.PERMISSION_GRANTED
        if (!hasContacts || name.isBlank()) return null
        val uri = ContactsContract.CommonDataKinds.Email.CONTENT_URI
        val projection = arrayOf(ContactsContract.CommonDataKinds.Email.ADDRESS)
        val selection = "${ContactsContract.CommonDataKinds.Email.DISPLAY_NAME} LIKE ?"
        val args = arrayOf("%${name.trim()}%")
        return try {
            context.contentResolver.query(uri, projection, selection, args, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0)?.trim() else null
            }
        } catch (_: Exception) {
            null
        }
    }

    fun openAccessibilitySettings(context: Context): Boolean =
        openActivitySafe(context, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))

    fun openSocialPlatformApp(context: Context, platform: SocialPlatform): DeviceActionResult {
        val packages = when (platform) {
            SocialPlatform.INSTAGRAM -> listOf("com.instagram.android")
            SocialPlatform.TIKTOK -> listOf("com.zhiliaoapp.musically", "com.ss.android.ugc.trill")
            SocialPlatform.FACEBOOK -> listOf("com.facebook.katana", "com.facebook.lite")
            SocialPlatform.YOUTUBE_SHORTS -> listOf("com.google.android.youtube")
            SocialPlatform.LINKEDIN -> listOf("com.linkedin.android")
            SocialPlatform.X -> listOf("com.twitter.android")
            SocialPlatform.THREADS -> listOf("com.instagram.barcelona")
        }
        val pm = context.packageManager
        for (pkg in packages) {
            val launch = pm.getLaunchIntentForPackage(pkg)
            if (launch != null && openActivitySafe(context, launch)) {
                return DeviceActionResult(true, true, "Apro ${platform.labelIt}. Naviga sul profilo o sugli Insights: Aurel legge automaticamente i dati.")
            }
        }
        val fallbackUrl = when (platform) {
            SocialPlatform.INSTAGRAM -> "https://www.instagram.com/"
            SocialPlatform.TIKTOK -> "https://www.tiktok.com/"
            SocialPlatform.FACEBOOK -> "https://www.facebook.com/"
            SocialPlatform.YOUTUBE_SHORTS -> "https://studio.youtube.com/"
            SocialPlatform.LINKEDIN -> "https://www.linkedin.com/"
            SocialPlatform.X -> "https://x.com/"
            SocialPlatform.THREADS -> "https://www.threads.net/"
        }
        return if (openActivitySafe(context, Intent(Intent.ACTION_VIEW, Uri.parse(fallbackUrl)))) {
            DeviceActionResult(true, true, "Apro ${platform.labelIt} nel browser.")
        } else {
            DeviceActionResult(true, false, "Impossibile aprire ${platform.labelIt}.")
        }
    }

    private fun openActivitySafe(context: Context, intent: Intent): Boolean {
        return try {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }
}
