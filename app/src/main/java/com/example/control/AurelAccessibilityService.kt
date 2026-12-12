package com.example.control

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.example.model.SocialScreenSnapshot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

private const val TAG = "AurelAccessibility"
private const val SOCIAL_CAPTURE_THROTTLE_MS = 1_500L

class AurelAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        Log.i(TAG, "AurelAccessibilityService connected")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString()?.trim().orEmpty()
        if (pkg.isEmpty() || pkg !in SOCIAL_PACKAGES) return
        val now = System.currentTimeMillis()
        val lastCaptured = lastSocialCaptureMs[pkg] ?: 0L
        if (now - lastCaptured < SOCIAL_CAPTURE_THROTTLE_MS) return
        lastSocialCaptureMs[pkg] = now
        captureSocialPackageWindow(pkg, now)
    }

    fun captureActiveWindowIfSocial(): SocialScreenSnapshot? {
        val root = runCatching { rootInActiveWindow }.getOrNull() ?: return null
        val pkg = root.packageName?.toString()?.trim().orEmpty()
        if (pkg !in SOCIAL_PACKAGES) return null
        val now = System.currentTimeMillis()
        lastSocialCaptureMs[pkg] = now
        return captureFromRoot(pkg, root, now)
    }

    private fun captureSocialPackageWindow(pkg: String, nowMs: Long) {
        val root = runCatching { rootInActiveWindow }.getOrNull() ?: return
        val rootPkg = root.packageName?.toString()?.trim().orEmpty()
        val effectivePkg = if (rootPkg in SOCIAL_PACKAGES) rootPkg else pkg
        captureFromRoot(effectivePkg, root, nowMs)
    }

    private fun captureFromRoot(
        pkg: String,
        root: AccessibilityNodeInfo,
        nowMs: Long
    ): SocialScreenSnapshot? {
        val collected = LinkedHashSet<String>()
        collectReadableText(root, collected, 0, maxItems = 75)
        if (collected.isEmpty()) return null
        val snapshot = buildSocialSnapshotFromLines(pkg, collected.toList(), nowMs)
        socialSnapshotsMap[pkg] = snapshot
        emitSnapshotsSorted()
        return snapshot
    }

    override fun onInterrupt() {
        Log.w(TAG, "AurelAccessibilityService interrupted")
    }

    override fun onDestroy() {
        if (instance === this) {
            instance = null
        }
        super.onDestroy()
    }

    fun performNavigationAction(actionKey: String): Boolean {
        val code = when (actionKey.trim().uppercase()) {
            "HOME" -> GLOBAL_ACTION_HOME
            "BACK", "INDIETRO" -> GLOBAL_ACTION_BACK
            "RECENTS", "RECENTI", "APP_RECENTI" -> GLOBAL_ACTION_RECENTS
            "NOTIFICATIONS", "NOTIFICHE" -> GLOBAL_ACTION_NOTIFICATIONS
            "QUICK_SETTINGS", "IMPOSTAZIONI_RAPIDE" -> GLOBAL_ACTION_QUICK_SETTINGS
            "POWER_DIALOG", "SPEGNIMENTO" -> GLOBAL_ACTION_POWER_DIALOG
            "LOCK_SCREEN", "BLOCCA_SCHERMO" -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) GLOBAL_ACTION_LOCK_SCREEN else return false
            }
            "SCREENSHOT" -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) GLOBAL_ACTION_TAKE_SCREENSHOT else return false
            }
            else -> return false
        }
        return performGlobalAction(code)
    }

    fun performScroll(direction: String): Boolean {
        val metrics = resources.displayMetrics
        val w = metrics.widthPixels.toFloat().coerceAtLeast(300f)
        val h = metrics.heightPixels.toFloat().coerceAtLeast(600f)
        val cx = w / 2f
        val cy = h / 2f

        val path = Path()
        when (direction.trim().uppercase()) {
            "DOWN", "GIU", "GIÙ" -> {
                path.moveTo(cx, h * 0.72f)
                path.lineTo(cx, h * 0.28f)
            }
            "UP", "SU" -> {
                path.moveTo(cx, h * 0.28f)
                path.lineTo(cx, h * 0.72f)
            }
            "LEFT", "SINISTRA" -> {
                path.moveTo(w * 0.80f, cy)
                path.lineTo(w * 0.20f, cy)
            }
            "RIGHT", "DESTRA" -> {
                path.moveTo(w * 0.20f, cy)
                path.lineTo(w * 0.80f, cy)
            }
            else -> {
                path.moveTo(cx, h * 0.72f)
                path.lineTo(cx, h * 0.28f)
            }
        }

        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, 280L))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    fun tapNodeByText(targetText: String): Boolean {
        val query = targetText.trim()
        if (query.isEmpty()) return false
        val root = rootInActiveWindow ?: return false

        val byText = root.findAccessibilityNodeInfosByText(query).orEmpty()
        for (node in byText) {
            if (clickSelfOrParent(node)) return true
        }

        val fallback = findMatchingNodeRecursive(root, query.lowercase())
        if (fallback != null) {
            return clickSelfOrParent(fallback)
        }
        return false
    }

    private fun clickSelfOrParent(node: AccessibilityNodeInfo?): Boolean {
        var current = node
        var depth = 0
        while (current != null && depth < 6) {
            if (current.isClickable && current.isEnabled) {
                return current.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            }
            current = current.parent
            depth++
        }
        return false
    }

    private fun findMatchingNodeRecursive(
        node: AccessibilityNodeInfo?,
        queryLower: String,
        depth: Int = 0
    ): AccessibilityNodeInfo? {
        if (node == null || depth > 14) return null
        val text = node.text?.toString()?.lowercase().orEmpty()
        val desc = node.contentDescription?.toString()?.lowercase().orEmpty()
        if ((text.contains(queryLower) || desc.contains(queryLower)) && node.isVisibleToUser) {
            return node
        }
        for (i in 0 until node.childCount) {
            val match = findMatchingNodeRecursive(node.getChild(i), queryLower, depth + 1)
            if (match != null) return match
        }
        return null
    }

    fun typeTextIntoFocusedField(text: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            ?: findFirstEditableRecursive(root)
            ?: return false
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        return focused.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    private fun findFirstEditableRecursive(
        node: AccessibilityNodeInfo?,
        depth: Int = 0
    ): AccessibilityNodeInfo? {
        if (node == null || depth > 14) return null
        if (node.isEditable && node.isVisibleToUser) return node
        for (i in 0 until node.childCount) {
            val found = findFirstEditableRecursive(node.getChild(i), depth + 1)
            if (found != null) return found
        }
        return null
    }

    fun captureScreenSummary(maxChars: Int = 1400): String {
        val root = rootInActiveWindow ?: return ""
        val pkg = root.packageName?.toString().orEmpty()
        val collected = LinkedHashSet<String>()
        collectReadableText(root, collected, 0)
        if (collected.isEmpty()) return if (pkg.isNotBlank()) "App attiva: $pkg" else ""
        val joined = collected.joinToString(" • ").take(maxChars)
        return if (pkg.isNotBlank()) "App attiva ($pkg): $joined" else joined
    }

    private fun collectReadableText(
        node: AccessibilityNodeInfo?,
        out: MutableSet<String>,
        depth: Int,
        maxItems: Int = 45
    ) {
        if (node == null || depth > 15 || out.size >= maxItems) return
        if (node.isVisibleToUser) {
            val t = node.text?.toString()?.trim().orEmpty()
            val d = node.contentDescription?.toString()?.trim().orEmpty()
            if (t.isNotEmpty() && t.length <= 220) out.add(t)
            else if (d.isNotEmpty() && d.length <= 160) out.add(d)
        }
        for (i in 0 until node.childCount) {
            collectReadableText(node.getChild(i), out, depth + 1, maxItems)
        }
    }

    companion object {
        val SOCIAL_PACKAGES: Map<String, String> = mapOf(
            "com.instagram.android" to "Instagram",
            "com.instagram.barcelona" to "Threads",
            "com.zhiliaoapp.musically" to "TikTok",
            "com.ss.android.ugc.trill" to "TikTok",
            "com.facebook.katana" to "Facebook",
            "com.facebook.lite" to "Facebook",
            "com.linkedin.android" to "LinkedIn",
            "com.twitter.android" to "X / Twitter",
            "com.google.android.youtube" to "YouTube"
        )

        private val METRIC_KEYWORDS = listOf(
            "follower", "seguaci", "seguiti", "following", "post", "reel", "video",
            "visualizz", "views", "like", "mi piace", "comment", "condivis", "share",
            "copertura", "reach", "interazion", "engagement", "iscritti", "subscriber",
            "impression", "visite", "profilo", "collegamenti", "connessioni"
        )

        private val COMPACT_METRIC_REGEX = Regex("\\b\\d+[.,]?\\d*\\s*[KkMm]\\b")

        private val lastSocialCaptureMs = ConcurrentHashMap<String, Long>()
        private val socialSnapshotsMap = ConcurrentHashMap<String, SocialScreenSnapshot>()

        private val _socialSnapshotsFlow = MutableStateFlow<List<SocialScreenSnapshot>>(emptyList())
        val socialSnapshotsFlow: StateFlow<List<SocialScreenSnapshot>> = _socialSnapshotsFlow.asStateFlow()

        @Volatile
        var instance: AurelAccessibilityService? = null
            private set

        fun isConnected(): Boolean = instance != null

        fun getCapturedSocialSnapshots(): List<SocialScreenSnapshot> =
            socialSnapshotsMap.values.sortedByDescending { it.capturedAtEpochMs }

        fun recordSocialSnapshot(snapshot: SocialScreenSnapshot) {
            socialSnapshotsMap[snapshot.packageName] = snapshot
            emitSnapshotsSorted()
        }

        fun clearSocialSnapshots() {
            socialSnapshotsMap.clear()
            lastSocialCaptureMs.clear()
            _socialSnapshotsFlow.value = emptyList()
        }

        private fun emitSnapshotsSorted() {
            _socialSnapshotsFlow.value = getCapturedSocialSnapshots()
        }

        fun isSocialPackage(packageName: String): Boolean =
            packageName.trim() in SOCIAL_PACKAGES

        fun extractSocialMetricsHint(lines: List<String>): String {
            val matched = lines.filter { line ->
                val lower = line.lowercase(Locale.ITALIAN)
                val hasKeyword = METRIC_KEYWORDS.any { kw -> kw in lower }
                val hasCompactMetric = COMPACT_METRIC_REGEX.containsMatchIn(line)
                val hasPercent = "%" in line && line.any { it.isDigit() }
                (hasKeyword && line.any { it.isDigit() }) || hasCompactMetric || hasPercent
            }.distinct().take(6)
            return matched.joinToString(" • ").take(260)
        }

        fun buildSocialSnapshotFromLines(
            packageName: String,
            lines: List<String>,
            capturedAtEpochMs: Long = System.currentTimeMillis()
        ): SocialScreenSnapshot {
            val cleanLines = lines.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(60)
            val platformLabel = SOCIAL_PACKAGES[packageName]
                ?: packageName.substringAfterLast('.').replaceFirstChar { it.uppercase() }
            val metricsHint = extractSocialMetricsHint(cleanLines)
            val summary = cleanLines.joinToString(" • ").take(2200)
            return SocialScreenSnapshot(
                packageName = packageName,
                platformLabel = platformLabel,
                summaryText = summary,
                extractedLines = cleanLines,
                detectedMetricsHint = metricsHint,
                capturedAtEpochMs = capturedAtEpochMs
            )
        }
    }
}

