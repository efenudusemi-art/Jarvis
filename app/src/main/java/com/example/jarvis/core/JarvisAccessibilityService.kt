package com.example.jarvis.core

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.Build
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class JarvisAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        JarvisRuntimeBridge.setAccessibilityActive(true)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // On-demand control only when requested by the user via Jarvis commands.
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        if (instance === this) {
            instance = null
        }
        JarvisRuntimeBridge.setAccessibilityActive(false)
        super.onDestroy()
    }

    fun executeGlobal(action: Int, label: String): Result<String> = runCatching {
        val ok = performGlobalAction(action)
        if (!ok) error("Android declined global action: $label.")
        "Executed: $label."
    }

    fun goBack() = executeGlobal(GLOBAL_ACTION_BACK, "Back")
    fun goHome() = executeGlobal(GLOBAL_ACTION_HOME, "Home")
    fun openRecents() = executeGlobal(GLOBAL_ACTION_RECENTS, "Recents")
    fun openNotifications() = executeGlobal(GLOBAL_ACTION_NOTIFICATIONS, "Notifications")
    fun openQuickSettings() = executeGlobal(GLOBAL_ACTION_QUICK_SETTINGS, "Quick Settings")

    fun takeScreenShot(): Result<String> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            executeGlobal(GLOBAL_ACTION_TAKE_SCREENSHOT, "Screenshot")
        } else {
            Result.failure(UnsupportedOperationException("Screenshot action requires Android 9 or newer."))
        }

    fun lockDevice(): Result<String> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            executeGlobal(GLOBAL_ACTION_LOCK_SCREEN, "Lock Screen")
        } else {
            Result.failure(UnsupportedOperationException("Lock screen action requires Android 9 or newer."))
        }

    fun readScreenSummary(maxItems: Int = 30): Result<String> = runCatching {
        val root = rootInActiveWindow ?: error("No active window accessible right now.")
        val items = linkedSetOf<String>()
        collectReadableText(root, items, maxItems)
        val appPkg = root.packageName?.toString().orEmpty()
        if (items.isEmpty()) {
            "Active window ($appPkg) has no readable text elements."
        } else {
            "App: $appPkg\nVisible items:\n" + items.joinToString(" · ")
        }
    }

    private fun collectReadableText(node: AccessibilityNodeInfo?, out: MutableSet<String>, maxItems: Int, depth: Int = 0) {
        if (node == null || out.size >= maxItems || depth > MAX_TREE_DEPTH) return
        val label = sequenceOf(node.text?.toString(), node.contentDescription?.toString())
            .mapNotNull { it?.trim() }
            .firstOrNull { it.isNotEmpty() }
        if (label != null && label.length <= 80) {
            out.add(label)
        }
        for (i in 0 until node.childCount) {
            collectReadableText(runCatching { node.getChild(i) }.getOrNull(), out, maxItems, depth + 1)
        }
    }

    fun tapByText(target: String): Result<String> = runCatching {
        val query = target.trim().lowercase()
        require(query.isNotEmpty()) { "Please specify which button or text to tap." }
        val root = rootInActiveWindow ?: error("No active window available.")
        val match = findNodeByText(root, query)
            ?: error("Could not find '$target' on the current screen.")
        var cursor: AccessibilityNodeInfo? = match
        while (cursor != null) {
            if (cursor.isClickable) {
                val clicked = cursor.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                if (clicked) return@runCatching "Tapped '$target'."
            }
            cursor = cursor.parent
        }
        val direct = match.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        if (!direct) error("Found '$target', but it is not clickable.")
        "Tapped '$target'."
    }

    private fun findNodeByText(node: AccessibilityNodeInfo?, query: String, depth: Int = 0): AccessibilityNodeInfo? {
        if (node == null || depth > MAX_TREE_DEPTH) return null
        val text = node.text?.toString()?.trim()?.lowercase().orEmpty()
        val desc = node.contentDescription?.toString()?.trim()?.lowercase().orEmpty()
        if (text == query || desc == query) return node
        if (text.contains(query) || desc.contains(query)) return node
        for (i in 0 until node.childCount) {
            val found = findNodeByText(runCatching { node.getChild(i) }.getOrNull(), query, depth + 1)
            if (found != null) return found
        }
        return null
    }

    fun scrollScreen(direction: String): Result<String> = runCatching {
        val root = rootInActiveWindow ?: error("No active window available.")
        val scrollable = findScrollableNode(root) ?: error("No scrollable view found on screen.")
        val forward = when (direction.lowercase()) {
            "up", "back", "backward", "previous" -> false
            else -> true
        }
        val action = if (forward) {
            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
        } else {
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        }
        if (!scrollable.performAction(action)) {
            error("Unable to scroll further in that direction.")
        }
        if (forward) "Scrolled down." else "Scrolled up."
    }

    private fun findScrollableNode(node: AccessibilityNodeInfo?, depth: Int = 0): AccessibilityNodeInfo? {
        if (node == null || depth > MAX_TREE_DEPTH) return null
        if (node.isScrollable) return node
        for (i in 0 until node.childCount) {
            val found = findScrollableNode(runCatching { node.getChild(i) }.getOrNull(), depth + 1)
            if (found != null) return found
        }
        return null
    }

    fun typeText(text: String): Result<String> = runCatching {
        val root = rootInActiveWindow ?: error("No active window available.")
        val editable = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.takeIf { it.isEditable }
            ?: findEditableNode(root)
            ?: error("No editable text field found on screen.")
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        val ok = editable.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        if (!ok) error("Could not enter text into the active field.")
        "Entered text: \"$text\""
    }

    private fun findEditableNode(node: AccessibilityNodeInfo?, depth: Int = 0): AccessibilityNodeInfo? {
        if (node == null || depth > MAX_TREE_DEPTH) return null
        if (node.isEditable) return node
        for (i in 0 until node.childCount) {
            val found = findEditableNode(runCatching { node.getChild(i) }.getOrNull(), depth + 1)
            if (found != null) return found
        }
        return null
    }

    fun swipeScreen(direction: String): Result<String> = runCatching {
        val dm = resources.displayMetrics
        val w = dm.widthPixels.toFloat().coerceAtLeast(300f)
        val h = dm.heightPixels.toFloat().coerceAtLeast(500f)
        val cx = w * 0.5f
        val cy = h * 0.5f
        val path = Path()
        when (direction.lowercase().trim()) {
            "up" -> {
                path.moveTo(cx, h * 0.72f)
                path.lineTo(cx, h * 0.25f)
            }
            "down" -> {
                path.moveTo(cx, h * 0.28f)
                path.lineTo(cx, h * 0.75f)
            }
            "left" -> {
                path.moveTo(w * 0.82f, cy)
                path.lineTo(w * 0.18f, cy)
            }
            "right" -> {
                path.moveTo(w * 0.18f, cy)
                path.lineTo(w * 0.82f, cy)
            }
            else -> {
                path.moveTo(cx, h * 0.72f)
                path.lineTo(cx, h * 0.25f)
            }
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 280L)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        val ok = dispatchGesture(gesture, null, null)
        if (!ok) error("Android declined swipe gesture '$direction'.")
        "Swiped $direction."
    }

    companion object {
        private const val MAX_TREE_DEPTH = 40

        @Volatile
        var instance: JarvisAccessibilityService? = null
            private set

        fun isConnected(): Boolean = instance != null
    }
}
