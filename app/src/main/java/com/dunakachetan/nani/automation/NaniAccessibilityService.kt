package com.dunakachetan.nani.automation

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Native Android Accessibility engine giving Nani eyes & hands across apps:
 * - Reads structured screen controls `[1] ... [N]` with privacy scrubbing (OTPs, cards, passwords)
 * - Performs clicks, long-presses, typing, scrolling, and system navigation
 * - Blocks banking/wallet/password manager automation and stops instantly on Vol-Down x2 or STOP
 */
class NaniAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: NaniAccessibilityService? = null
            private set

        @Volatile
        var emergencyStopped: AtomicBoolean = AtomicBoolean(false)

        private val SENSITIVE_PACKAGES = setOf(
            "com.google.android.apps.nbu.paisa.user", // Google Pay
            "com.phonepe.app",
            "net.one97.paytm",
            "in.org.npci.upiapp",
            "com.dreamplug.androidapp",
            "com.agilebits.onepassword",
            "com.x8bit.bitwarden",
            "com.lastpass.lpandroid",
            "com.android.vending", // Play Store billing
        )

        private val CARD_REGEX = Regex("\\b(?:\\d[ -]*?){13,19}\\b")
        private val OTP_REGEX = Regex("\\b\\d{4,8}\\b")
    }

    private data class TrackedNode(
        val index: Int,
        val label: String,
        val kind: String,
        val bounds: Rect,
        val isEditable: Boolean,
        val isPassword: Boolean,
        val isClickable: Boolean,
        val isScrollable: Boolean,
    )

    private var lastNodes: List<TrackedNode> = emptyList()
    private var lastVolDownMs = 0L

    override fun onServiceConnected() {
        instance = this
    }

    override fun onUnbind(intent: Intent?): Boolean {
        instance = null
        return super.onUnbind(intent)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() {
        emergencyStopped.set(true)
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN && event.repeatCount == 0) {
            val now = SystemClock.uptimeMillis()
            if (now - lastVolDownMs < 650L) {
                emergencyStopped.set(true)
            }
            lastVolDownMs = now
        }
        return false
    }

    private fun scrubText(raw: String): String {
        var s = raw.trim().replace(Regex("\\s+"), " ")
        s = CARD_REGEX.replace(s, "[CARD]")
        val low = s.lowercase()
        if (low.contains("otp") || low.contains("verification code") || low.contains("one-time") || low.contains("pin")) {
            s = OTP_REGEX.replace(s, "[CODE]")
        }
        return s.take(120)
    }

    fun readScreen(): Pair<Boolean, String> {
        val root = rootInActiveWindow ?: return false to "No active screen available right now."
        val pkg = root.packageName?.toString().orEmpty()
        if (pkg in SENSITIVE_PACKAGES) {
            return false to "Blocked for safety: financial/password app ($pkg) is in the foreground."
        }

        val collected = mutableListOf<TrackedNode>()
        var idx = 1

        fun walk(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > 24 || collected.size >= 45) return
            if (!node.isVisibleToUser) return

            val bounds = Rect()
            node.getBoundsInScreen(bounds)
            if (bounds.width() > 6 && bounds.height() > 6) {
                val cls = node.className?.toString().orEmpty()
                val rawLabel = listOfNotNull(
                    node.text?.toString(),
                    node.contentDescription?.toString(),
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) node.hintText?.toString() else null,
                ).firstOrNull { it.isNotBlank() }.orEmpty()

                val label = if (node.isPassword) "[PASSWORD FIELD]" else scrubText(rawLabel)
                val meaningful = node.isClickable || node.isEditable || node.isScrollable || label.isNotBlank()
                if (meaningful && (label.isNotBlank() || node.isEditable)) {
                    val kind = when {
                        node.isEditable -> "input"
                        node.isClickable && cls.contains("Button", ignoreCase = true) -> "button"
                        node.isClickable -> "tap"
                        else -> "text"
                    }
                    collected.add(
                        TrackedNode(
                            index = idx++,
                            label = label.ifBlank { "Input box" },
                            kind = kind,
                            bounds = bounds,
                            isEditable = node.isEditable,
                            isPassword = node.isPassword,
                            isClickable = node.isClickable,
                            isScrollable = node.isScrollable,
                        )
                    )
                }
            }
            for (i in 0 until node.childCount) {
                walk(node.getChild(i), depth + 1)
            }
        }

        walk(root, 0)
        lastNodes = collected
        if (collected.isEmpty()) {
            return true to "App: $pkg\nNo readable interactive controls found on this screen."
        }
        val lines = collected.joinToString("\n") {
            "[${it.index}] ${it.label} [${it.kind}] @(${it.bounds.centerX()},${it.bounds.centerY()})"
        }
        return true to "Active app: $pkg\n$lines"
    }

    private fun findNodeAt(bounds: Rect): AccessibilityNodeInfo? {
        val root = rootInActiveWindow ?: return null
        fun search(n: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            if (n == null) return null
            val r = Rect()
            n.getBoundsInScreen(r)
            if (r == bounds && (n.isClickable || n.isEditable || n.isScrollable)) return n
            for (i in 0 until n.childCount) {
                search(n.getChild(i))?.let { return it }
            }
            return null
        }
        return search(root)
    }

    fun tapAt(x: Int, y: Int): Boolean {
        if (emergencyStopped.get()) return false
        val path = Path().apply { moveTo(x.toFloat(), y.toFloat()) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, 45L))
            .build()
        val latch = CountDownLatch(1)
        var ok = false
        val dispatched = dispatchGesture(gesture, object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) {
                ok = true
                latch.countDown()
            }
            override fun onCancelled(gestureDescription: GestureDescription?) {
                latch.countDown()
            }
        }, null)
        if (!dispatched) return false
        latch.await(1500, TimeUnit.MILLISECONDS)
        return ok
    }

    fun clickControl(indexOrLabel: String): Pair<Boolean, String> {
        if (emergencyStopped.get()) return false to "Stopped by user."
        val pkg = rootInActiveWindow?.packageName?.toString().orEmpty()
        if (pkg in SENSITIVE_PACKAGES) return false to "Blocked on sensitive app ($pkg)."

        if (lastNodes.isEmpty()) readScreen()
        val query = indexOrLabel.trim()
        val byNum = query.removePrefix("#").toIntOrNull()
        var target = byNum?.let { n -> lastNodes.firstOrNull { it.index == n } }
        if (target == null) {
            val qLow = query.lowercase()
            target = lastNodes.firstOrNull { it.label.lowercase() == qLow }
                ?: lastNodes.firstOrNull { it.label.lowercase().contains(qLow) }
        }
        if (target == null) {
            readScreen()
            target = byNum?.let { n -> lastNodes.firstOrNull { it.index == n } }
                ?: lastNodes.firstOrNull { it.label.lowercase().contains(query.lowercase()) }
        }
        if (target == null) {
            return false to "Could not find '$indexOrLabel' on screen. Try see_screen first."
        }
        if (target.isPassword) return false to "Blocked: cannot interact automatically with password fields."

        val liveNode = findNodeAt(target.bounds)
        var clicked = false
        if (liveNode != null) {
            var cur: AccessibilityNodeInfo? = liveNode
            var hops = 0
            while (cur != null && hops < 5) {
                if (cur.isClickable && cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    clicked = true
                    break
                }
                cur = cur.parent
                hops++
            }
        }
        if (!clicked) {
            clicked = tapAt(target.bounds.centerX(), target.bounds.centerY())
        }
        return if (clicked) true to "Tapped '${target.label}'" else false to "Tap failed on '${target.label}'"
    }

    fun typeIntoField(text: String, target: String? = null, submit: Boolean = false): Pair<Boolean, String> {
        if (emergencyStopped.get()) return false to "Stopped by user."
        val root = rootInActiveWindow ?: return false to "No active screen."
        val pkg = root.packageName?.toString().orEmpty()
        if (pkg in SENSITIVE_PACKAGES) return false to "Blocked on sensitive app ($pkg)."

        readScreen()
        val editable = lastNodes.firstOrNull { node ->
            node.isEditable && !node.isPassword && (
                target.isNullOrBlank() ||
                    target.toIntOrNull() == node.index ||
                    node.label.lowercase().contains(target.lowercase())
            )
        } ?: lastNodes.firstOrNull { it.isEditable && !it.isPassword }
            ?: return false to "No safe text input box found on screen."

        val liveNode = findNodeAt(editable.bounds) ?: return false to "Input field disappeared."
        if (liveNode.isPassword) return false to "Blocked: cannot type into a password field."

        liveNode.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        liveNode.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        var ok = liveNode.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        if (!ok) {
            val cb = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cb.setPrimaryClip(ClipData.newPlainText("nani_input", text))
            ok = liveNode.performAction(AccessibilityNodeInfo.ACTION_PASTE)
        }

        if (ok && submit) {
            Thread.sleep(150)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                liveNode.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
            }
        }
        return if (ok) true to "Typed text into '${editable.label}'." else false to "Could not type into field."
    }

    fun scroll(direction: String): Pair<Boolean, String> {
        if (emergencyStopped.get()) return false to "Stopped by user."
        val dm = resources.displayMetrics
        val cx = dm.widthPixels / 2f
        val cy = dm.heightPixels / 2f
        val path = Path()
        when (direction.lowercase()) {
            "up" -> { path.moveTo(cx, cy * 0.65f); path.lineTo(cx, cy * 1.45f) }
            "left" -> { path.moveTo(cx * 1.45f, cy); path.lineTo(cx * 0.55f, cy) }
            "right" -> { path.moveTo(cx * 0.55f, cy); path.lineTo(cx * 1.45f, cy) }
            else -> { path.moveTo(cx, cy * 1.45f); path.lineTo(cx, cy * 0.65f) } // down
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, 280L))
            .build()
        val latch = CountDownLatch(1)
        var ok = false
        val started = dispatchGesture(gesture, object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) { ok = true; latch.countDown() }
            override fun onCancelled(gestureDescription: GestureDescription?) { latch.countDown() }
        }, null)
        if (started) latch.await(1500, TimeUnit.MILLISECONDS)
        return if (ok) true to "Scrolled $direction." else false to "Scroll failed."
    }

    fun skipYouTubeAd(): Pair<Boolean, String> {
        readScreen()
        val skip = lastNodes.firstOrNull { node ->
            val low = node.label.lowercase()
            low == "skip" || low == "skip ad" || low == "skip ads" || low.startsWith("skip ad")
        } ?: return false to "No Skip Ad button is currently visible."
        return clickControl(skip.index.toString())
    }

    fun runGlobal(action: String): Pair<Boolean, String> {
        val code = when (action.lowercase()) {
            "back" -> GLOBAL_ACTION_BACK
            "home" -> GLOBAL_ACTION_HOME
            "recents" -> GLOBAL_ACTION_RECENTS
            "notifications" -> GLOBAL_ACTION_NOTIFICATIONS
            "quick_settings" -> GLOBAL_ACTION_QUICK_SETTINGS
            else -> return false to "Unknown system action: $action"
        }
        return if (performGlobalAction(code)) true to "Performed $action." else false to "Could not perform $action."
    }
}
