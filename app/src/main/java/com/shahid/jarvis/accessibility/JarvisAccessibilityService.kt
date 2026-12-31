package com.shahid.jarvis.accessibility

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.os.Bundle
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * Jarvis AccessibilityService:
 * - Uses event-based waiting driven directly by onAccessibilityEvent() instead of fixed delays.
 * - Reads visible screen text (for read_screen action).
 * - Finds nodes by text / contentDescription / resourceId / editable type.
 * - Clicks nodes (with fallback to clickable ancestor or gesture tap), types text, scrolls, global back/home.
 */
class JarvisAccessibilityService : AccessibilityService() {

    private val eventSeq = AtomicLong(0L)
    private val windowEventVersion = MutableStateFlow(0L)

    var lastPackageName: String = ""
        private set

    override fun onServiceConnected() {
        super.onServiceConnected()
        instanceRef.set(this)
        Log.i(TAG, "JarvisAccessibilityService connected")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        event?.packageName?.let { lastPackageName = it.toString() }
        // Wake up any event-based waiter immediately when UI state or content changes
        windowEventVersion.value = eventSeq.incrementAndGet()
    }

    override fun onInterrupt() {
        Log.w(TAG, "JarvisAccessibilityService interrupted")
    }

    override fun onDestroy() {
        instanceRef.compareAndSet(this, null)
        super.onDestroy()
    }

    fun performBack(): Boolean = performGlobalAction(GLOBAL_ACTION_BACK)

    fun performHome(): Boolean = performGlobalAction(GLOBAL_ACTION_HOME)

    /**
     * Collects visible text from the active window, skipping Jarvis's own overlay.
     */
    fun captureScreenText(maxChars: Int = 4000): String {
        val root = rootInActiveWindow ?: return ""
        val sb = StringBuilder()
        val seen = LinkedHashSet<String>()

        fun traverse(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > 25 || sb.length >= maxChars) return
            if (node.packageName?.toString() == packageName) return

            val text = node.text?.toString()?.trim()
            val desc = node.contentDescription?.toString()?.trim()

            if (!text.isNullOrEmpty() && seen.add(text)) {
                sb.appendLine(text)
            } else if (!desc.isNullOrEmpty() && desc.length > 2 && seen.add(desc)) {
                sb.appendLine(desc)
            }

            for (i in 0 until node.childCount) {
                if (sb.length >= maxChars) break
                traverse(node.getChild(i), depth + 1)
            }
        }

        traverse(root, 0)
        return sb.toString().take(maxChars).trim()
    }

    fun findNodesByText(query: String, exact: Boolean = false): List<AccessibilityNodeInfo> {
        val root = rootInActiveWindow ?: return emptyList()
        val needle = query.trim().lowercase()
        if (needle.isEmpty()) return emptyList()

        val matches = mutableListOf<AccessibilityNodeInfo>()

        fun visit(node: AccessibilityNodeInfo?) {
            if (node == null) return
            val text = node.text?.toString()?.trim()?.lowercase().orEmpty()
            val desc = node.contentDescription?.toString()?.trim()?.lowercase().orEmpty()
            val hit = if (exact) {
                text == needle || desc == needle
            } else {
                (text.isNotEmpty() && text.contains(needle)) ||
                    (desc.isNotEmpty() && desc.contains(needle))
            }
            if (hit) matches.add(node)
            for (i in 0 until node.childCount) {
                visit(node.getChild(i))
            }
        }

        visit(root)
        return matches
    }

    fun findNodesByViewId(viewId: String): List<AccessibilityNodeInfo> {
        val root = rootInActiveWindow ?: return emptyList()
        return try {
            root.findAccessibilityNodeInfosByViewId(viewId).orEmpty()
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun findEditableNodes(): List<AccessibilityNodeInfo> {
        val root = rootInActiveWindow ?: return emptyList()
        val result = mutableListOf<AccessibilityNodeInfo>()

        fun visit(node: AccessibilityNodeInfo?) {
            if (node == null) return
            val cls = node.className?.toString().orEmpty()
            if (node.isEditable || cls.contains("EditText")) {
                result.add(node)
            }
            for (i in 0 until node.childCount) {
                visit(node.getChild(i))
            }
        }

        visit(root)
        return result
    }

    fun clickNodeOrAncestor(node: AccessibilityNodeInfo?): Boolean {
        var current = node
        var hops = 0
        while (current != null && hops < 6) {
            if (current.isClickable && current.isEnabled) {
                if (current.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
            }
            current = current.parent
            hops++
        }
        return node?.let { tapNodeBounds(it) } ?: false
    }

    private fun tapNodeBounds(node: AccessibilityNodeInfo): Boolean {
        val rect = Rect()
        node.getBoundsInScreen(rect)
        if (rect.isEmpty) return false
        return tapPoint(rect.exactCenterX(), rect.exactCenterY())
    }

    fun tapPoint(x: Float, y: Float): Boolean {
        val path = Path().apply { moveTo(x, y) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 70))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    fun tapText(query: String): Boolean {
        val exact = findNodesByText(query, exact = true)
        val candidates = if (exact.isNotEmpty()) exact else findNodesByText(query, exact = false)
        for (node in candidates) {
            if (node.packageName?.toString() == packageName) continue
            if (clickNodeOrAncestor(node)) return true
        }
        return false
    }

    fun typeText(node: AccessibilityNodeInfo, text: String): Boolean {
        node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        return node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    fun scroll(direction: String): Boolean {
        val dir = direction.trim().lowercase()
        val root = rootInActiveWindow

        if (root != null) {
            val action = when (dir) {
                "up", "previous", "backward", "left" -> AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                else -> AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
            }
            val scrollable = findFirstScrollable(root)
            if (scrollable != null && scrollable.performAction(action)) {
                return true
            }
        }

        val dm = resources.displayMetrics
        val cx = dm.widthPixels / 2f
        val cy = dm.heightPixels / 2f
        val path = Path()
        when (dir) {
            "up" -> {
                path.moveTo(cx, dm.heightPixels * 0.30f)
                path.lineTo(cx, dm.heightPixels * 0.78f)
            }
            "left" -> {
                path.moveTo(dm.widthPixels * 0.20f, cy)
                path.lineTo(dm.widthPixels * 0.80f, cy)
            }
            "right" -> {
                path.moveTo(dm.widthPixels * 0.80f, cy)
                path.lineTo(dm.widthPixels * 0.20f, cy)
            }
            else -> {
                path.moveTo(cx, dm.heightPixels * 0.78f)
                path.lineTo(cx, dm.heightPixels * 0.30f)
            }
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 250))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    private fun findFirstScrollable(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (node == null) return null
        if (node.isScrollable && node.packageName?.toString() != packageName) return node
        for (i in 0 until node.childCount) {
            val found = findFirstScrollable(node.getChild(i))
            if (found != null) return found
        }
        return null
    }

    /**
     * Event-based WhatsApp automation: waits for actual window/node events instead of fixed sleeps.
     */
    suspend fun automateWhatsAppSend(
        contactName: String,
        message: String,
        openedDirectlyToChat: Boolean,
        isCancelled: () -> Boolean
    ): Result<String> {
        val pkgCandidates = listOf("com.whatsapp", "com.whatsapp.w4b")

        val whatsappVisible = awaitEvent(timeoutMs = 5000, isCancelled = isCancelled) {
            rootInActiveWindow?.packageName?.toString() in pkgCandidates
        }
        if (isCancelled()) return Result.failure(Exception("Cancel kar diya gaya"))
        if (!whatsappVisible) return Result.failure(Exception("WhatsApp screen nahi khuli"))

        if (!openedDirectlyToChat) {
            // Wait for Search button/bar to appear
            val searchBtn = awaitNode(timeoutMs = 3500, isCancelled = isCancelled) {
                (pkgCandidates.flatMap { pkg -> findNodesByViewId("$pkg:id/menuitem_search") } +
                    findNodesByText("Search", exact = false) +
                    findNodesByText("Ask Meta AI or Search", exact = false))
                    .firstOrNull { it.packageName?.toString() in pkgCandidates }
            }
            if (isCancelled()) return Result.failure(Exception("Cancel kar diya gaya"))
            if (searchBtn != null) {
                clickNodeOrAncestor(searchBtn)
            }

            // Wait for search EditText node event
            val searchInput = awaitNode(timeoutMs = 3500, isCancelled = isCancelled) {
                findEditableNodes().firstOrNull { it.packageName?.toString() in pkgCandidates }
            } ?: return Result.failure(Exception("WhatsApp search bar nahi mila"))

            if (isCancelled()) return Result.failure(Exception("Cancel kar diya gaya"))
            typeText(searchInput, contactName)

            // Wait for matching contact row to render in search results
            val contactNode = awaitNode(timeoutMs = 4500, isCancelled = isCancelled) {
                pkgCandidates.flatMap { pkg ->
                    findNodesByViewId("$pkg:id/conversations_row_contact_name")
                }.firstOrNull {
                    it.text?.toString()?.contains(contactName, ignoreCase = true) == true
                } ?: findNodesByText(contactName, exact = false).firstOrNull {
                    !it.isEditable && it.packageName?.toString() in pkgCandidates
                }
            } ?: return Result.failure(Exception("WhatsApp mein '$contactName' nahi mila"))

            if (isCancelled()) return Result.failure(Exception("Cancel kar diya gaya"))
            if (!clickNodeOrAncestor(contactNode)) {
                return Result.failure(Exception("Contact chat khol nahi saka"))
            }
        }

        // Wait for message entry field event
        val entryNode = awaitNode(timeoutMs = 4500, isCancelled = isCancelled) {
            pkgCandidates.flatMap { pkg -> findNodesByViewId("$pkg:id/entry") }.firstOrNull()
                ?: findEditableNodes().lastOrNull { it.packageName?.toString() in pkgCandidates }
        } ?: return Result.failure(Exception("WhatsApp message box nahi mila"))

        if (isCancelled()) return Result.failure(Exception("Cancel kar diya gaya"))
        val existingText = entryNode.text?.toString().orEmpty()
        if (!openedDirectlyToChat || existingText.isBlank()) {
            if (!typeText(entryNode, message)) {
                return Result.failure(Exception("Message type nahi ho saka"))
            }
        }

        // Wait for Send button to appear after text is populated
        val sendBtn = awaitNode(timeoutMs = 3500, isCancelled = isCancelled) {
            (pkgCandidates.flatMap { pkg -> findNodesByViewId("$pkg:id/send") } +
                findNodesByText("Send", exact = true))
                .firstOrNull { it.packageName?.toString() in pkgCandidates && it.isEnabled }
        } ?: return Result.failure(Exception("WhatsApp Send button nahi mila"))

        if (isCancelled()) return Result.failure(Exception("Cancel kar diya gaya"))
        return if (clickNodeOrAncestor(sendBtn)) {
            Result.success("WhatsApp message bhej diya gaya")
        } else {
            Result.failure(Exception("Send button tap nahi ho saka"))
        }
    }

    /**
     * Event-based YouTube automation: waits for video result node events instead of fixed sleep.
     */
    suspend fun automateYouTubePlayFirstVideo(isCancelled: () -> Boolean): Result<String> {
        val ytPkg = "com.google.android.youtube"
        val ytVisible = awaitEvent(timeoutMs = 5000, isCancelled = isCancelled) {
            rootInActiveWindow?.packageName?.toString() == ytPkg
        }
        if (isCancelled()) return Result.failure(Exception("Cancel kar diya gaya"))
        if (!ytVisible) return Result.failure(Exception("YouTube screen nahi khuli"))

        val dm = resources.displayMetrics
        val minTopY = (dm.heightPixels * 0.16f).toInt()
        val maxTopY = (dm.heightPixels * 0.72f).toInt()

        val firstVideoNode = awaitNode(timeoutMs = 4500, isCancelled = isCancelled) {
            val root = rootInActiveWindow ?: return@awaitNode null
            var match: AccessibilityNodeInfo? = null
            fun findCandidate(node: AccessibilityNodeInfo?) {
                if (node == null || match != null) return
                if (node.packageName?.toString() == ytPkg) {
                    val rect = Rect()
                    node.getBoundsInScreen(rect)
                    val desc = node.contentDescription?.toString().orEmpty()
                    val text = node.text?.toString().orEmpty()
                    val isLikelyVideo = (desc.contains("minute", true) ||
                        desc.contains("second", true) ||
                        desc.contains("views", true) ||
                        desc.contains("ago", true) ||
                        desc.contains("hours", true) ||
                        (node.isClickable && rect.width() > dm.widthPixels * 0.7f && rect.height() in 140..900)) &&
                        !desc.contains("Search", true) &&
                        !text.equals("Filters", true)

                    if (rect.top in minTopY..maxTopY && rect.height() >= 80 && isLikelyVideo) {
                        match = node
                        return
                    }
                }
                for (i in 0 until node.childCount) {
                    findCandidate(node.getChild(i))
                }
            }
            findCandidate(root)
            match
        }

        if (isCancelled()) return Result.failure(Exception("Cancel kar diya gaya"))
        if (firstVideoNode != null && clickNodeOrAncestor(firstVideoNode)) {
            return Result.success("YouTube video chala di gayi")
        }

        return if (tapPoint(dm.widthPixels * 0.5f, dm.heightPixels * 0.32f)) {
            Result.success("Pehli YouTube video par tap kiya")
        } else {
            Result.failure(Exception("YouTube video click nahi ho saki"))
        }
    }

    /**
     * Suspends reactively on AccessibilityEvent updates until [condition] returns true or times out.
     */
    private suspend fun awaitEvent(
        timeoutMs: Long,
        isCancelled: () -> Boolean,
        condition: () -> Boolean
    ): Boolean {
        if (isCancelled()) return false
        if (condition()) return true
        val matched = withTimeoutOrNull(timeoutMs) {
            windowEventVersion.first {
                isCancelled() || condition()
            }
        }
        return matched != null && !isCancelled() && condition()
    }

    /**
     * Suspends reactively on AccessibilityEvent updates until [finder] returns a non-null node or times out.
     */
    private suspend fun awaitNode(
        timeoutMs: Long,
        isCancelled: () -> Boolean,
        finder: () -> AccessibilityNodeInfo?
    ): AccessibilityNodeInfo? {
        if (isCancelled()) return null
        finder()?.let { return it }
        var found: AccessibilityNodeInfo? = null
        withTimeoutOrNull(timeoutMs) {
            windowEventVersion.first {
                if (isCancelled()) {
                    true
                } else {
                    found = finder()
                    found != null
                }
            }
        }
        return if (isCancelled()) null else found
    }

    companion object {
        private const val TAG = "JarvisA11y"
        private val instanceRef = AtomicReference<JarvisAccessibilityService?>(null)

        val instance: JarvisAccessibilityService?
            get() = instanceRef.get()
    }
}
