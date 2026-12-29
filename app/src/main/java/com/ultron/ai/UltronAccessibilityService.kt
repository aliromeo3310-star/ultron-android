package com.ultron.ai

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class UltronAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: UltronAccessibilityService? = null
            private set

        val isConnected: Boolean
            get() = instance != null
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Live event stream kept lightweight; agent queries rootInActiveWindow on demand.
    }

    override fun onInterrupt() {
        // No-op
    }

    override fun onDestroy() {
        if (instance === this) {
            instance = null
        }
        super.onDestroy()
    }

    fun getCurrentPackageName(): String? {
        return rootInActiveWindow?.packageName?.toString()
    }

    fun readScreenSummary(maxItems: Int = 60): String {
        val root = rootInActiveWindow ?: return "Screen unavailable"
        val items = mutableListOf<String>()
        collectNodes(root, items, maxItems)
        if (items.isEmpty()) return "No interactive elements detected"
        return items.joinToString("\n")
    }

    private fun collectNodes(node: AccessibilityNodeInfo?, out: MutableList<String>, maxItems: Int) {
        if (node == null || out.size >= maxItems) return
        if (node.isVisibleToUser) {
            val text = node.text?.toString()?.trim().orEmpty()
            val desc = node.contentDescription?.toString()?.trim().orEmpty()
            val resId = node.viewIdResourceName?.substringAfterLast("/")?.trim().orEmpty()
            val label = when {
                text.isNotEmpty() -> text
                desc.isNotEmpty() -> desc
                node.isClickable || node.isEditable -> resId
                else -> ""
            }
            if (label.isNotEmpty() && (node.isClickable || node.isEditable || node.isScrollable || label.length <= 65)) {
                val rect = Rect()
                node.getBoundsInScreen(rect)
                val coords = if (!rect.isEmpty) " @(${rect.exactCenterX().toInt()},${rect.exactCenterY().toInt()})" else ""
                val tag = buildString {
                    when {
                        node.isEditable -> append("[INPUT] ")
                        node.isClickable -> append("[BTN] ")
                        node.isScrollable -> append("[SCROLL] ")
                    }
                    append(label.take(75))
                    if (node.isClickable || node.isEditable) append(coords)
                }
                if (out.lastOrNull() != tag) {
                    out.add(tag)
                }
            }
        }
        for (i in 0 until node.childCount) {
            collectNodes(node.getChild(i), out, maxItems)
            if (out.size >= maxItems) return
        }
    }

    fun clickByText(query: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val q = query.trim().lowercase()
        if (q.isEmpty()) return false
        val target = findNodeByText(root, q, exact = true)
            ?: findNodeByText(root, q, exact = false)
            ?: return false
        if (clickNodeOrParent(target)) return true
        val rect = Rect()
        target.getBoundsInScreen(rect)
        if (!rect.isEmpty) {
            return tapAt(rect.exactCenterX(), rect.exactCenterY())
        }
        return false
    }

    private fun findNodeByText(node: AccessibilityNodeInfo?, q: String, exact: Boolean): AccessibilityNodeInfo? {
        if (node == null || q.isEmpty()) return null
        if (node.isVisibleToUser) {
            val text = node.text?.toString()?.trim()?.lowercase().orEmpty()
            val desc = node.contentDescription?.toString()?.trim()?.lowercase().orEmpty()
            val resId = node.viewIdResourceName?.substringAfterLast("/")?.trim()?.lowercase().orEmpty()
            val matched = if (exact) {
                text == q || desc == q || resId == q
            } else {
                text.contains(q) || desc.contains(q) || resId.contains(q)
            }
            if (matched) return node
        }
        for (i in 0 until node.childCount) {
            val found = findNodeByText(node.getChild(i), q, exact)
            if (found != null) return found
        }
        return null
    }

    private fun clickNodeOrParent(node: AccessibilityNodeInfo): Boolean {
        var current: AccessibilityNodeInfo? = node
        var depth = 0
        while (current != null && depth < 5) {
            if (current.isClickable && current.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                return true
            }
            current = current.parent
            depth++
        }
        return false
    }

    fun typeText(text: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val input = findFocusedOrEditableNode(root) ?: return false
        input.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        return input.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    fun submitInput(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false
        val root = rootInActiveWindow ?: return false
        val input = findFocusedOrEditableNode(root) ?: return false
        return input.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
    }

    private fun findFocusedOrEditableNode(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (node == null) return null
        if (node.isEditable && node.isFocused) return node
        for (i in 0 until node.childCount) {
            val found = findFocusedOrEditableNode(node.getChild(i))
            if (found != null) return found
        }
        return findFirstEditable(node)
    }

    private fun findFirstEditable(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (node == null) return null
        if (node.isEditable) return node
        for (i in 0 until node.childCount) {
            val found = findFirstEditable(node.getChild(i))
            if (found != null) return found
        }
        return null
    }

    fun tapXY(value: String): Boolean {
        val parts = value.replace("(", "").replace(")", "").split(",", " ").mapNotNull {
            it.trim().toFloatOrNull()
        }
        if (parts.size < 2) return false
        return tapAt(parts[0], parts[1])
    }

    fun tapAt(x: Float, y: Float): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return false
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 80L)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return dispatchGesture(gesture, null, null)
    }

    fun swipe(startX: Float, startY: Float, endX: Float, endY: Float, durationMs: Long = 350L): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return false
        val path = Path().apply {
            moveTo(startX, startY)
            lineTo(endX, endY)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return dispatchGesture(gesture, null, null)
    }

    fun goBack(): Boolean = performGlobalAction(GLOBAL_ACTION_BACK)
    fun goHome(): Boolean = performGlobalAction(GLOBAL_ACTION_HOME)
    fun openRecents(): Boolean = performGlobalAction(GLOBAL_ACTION_RECENTS)

    fun openApp(packageName: String): Boolean {
        return try {
            val intent = packageManager.getLaunchIntentForPackage(packageName) ?: return false
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun openUrl(url: String): Boolean {
        return try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }
}
