package com.example.control

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

private const val TAG = "AurelAccessibility"

class AurelAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        Log.i(TAG, "AurelAccessibilityService connected")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Screen context is captured on demand when the user issues a device or screen command.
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
        depth: Int
    ) {
        if (node == null || depth > 14 || out.size >= 45) return
        if (node.isVisibleToUser) {
            val t = node.text?.toString()?.trim().orEmpty()
            val d = node.contentDescription?.toString()?.trim().orEmpty()
            if (t.isNotEmpty() && t.length <= 160) out.add(t)
            else if (d.isNotEmpty() && d.length <= 120) out.add(d)
        }
        for (i in 0 until node.childCount) {
            collectReadableText(node.getChild(i), out, depth + 1)
        }
    }

    companion object {
        @Volatile
        var instance: AurelAccessibilityService? = null
            private set

        fun isConnected(): Boolean = instance != null
    }
}
