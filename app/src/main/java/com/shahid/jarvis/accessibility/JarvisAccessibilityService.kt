package com.shahid.jarvis.accessibility

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.os.Bundle
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.delay
import java.util.concurrent.atomic.AtomicReference

/**
 * Jarvis AccessibilityService:
 * - Reads visible screen text (for read_screen action)
 * - Finds nodes by text / contentDescription / resourceId / class
 * - Clicks nodes (with fallback to clickable ancestor or gesture tap)
 * - Types text into focused/editable inputs via ACTION_SET_TEXT
 * - Scrolls forward/backward/left/right
 * - Performs global actions (back, home, recents)
 * - Automation helpers for WhatsApp sending and YouTube first-video playback
 */
class JarvisAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instanceRef.set(this)
        Log.i(TAG, "JarvisAccessibilityService connected")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.packageName != null) {
            lastPackageName = event.packageName.toString()
        }
    }

    override fun onInterrupt() {
        Log.w(TAG, "JarvisAccessibilityService interrupted")
    }

    override fun onDestroy() {
        instanceRef.compareAndSet(this, null)
        super.onDestroy()
    }

    var lastPackageName: String = ""
        private set

    fun performBack(): Boolean = performGlobalAction(GLOBAL_ACTION_BACK)

    fun performHome(): Boolean = performGlobalAction(GLOBAL_ACTION_HOME)

    /**
     * Collects visible text from the active window, capped to keep Claude token usage bounded.
     */
    fun captureScreenText(maxChars: Int = 5000): String {
        val root = rootInActiveWindow ?: return ""
        val sb = StringBuilder()
        val seen = LinkedHashSet<String>()

        fun traverse(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > 25 || sb.length >= maxChars) return
            val pkg = node.packageName?.toString() ?: ""
            // Skip our own overlay text so we don't feed Jarvis's own status back as screen content
            if (pkg == packageName) return

            val text = node.text?.toString()?.trim()
            val desc = node.contentDescription?.toString()?.trim()

            if (!text.isNullOrEmpty() && seen.add(text)) {
                sb.appendLine(text)
            } else if (!desc.isNullOrEmpty() && desc.length > 2 && seen.add(desc)) {
                sb.appendLine(desc)
            }

            for (i in 0 until node.childCount) {
                if (sb.length >= maxChars) break
                val child = node.getChild(i)
                traverse(child, depth + 1)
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
            if (hit) {
                matches.add(node)
            }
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
        // Fallback: tap center coordinates using gesture dispatch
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
            .addStroke(GestureDescription.StrokeDescription(path, 0, 80))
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

        // First try native scrollable container action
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

        // Fallback to swipe gesture across screen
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
            else -> { // down
                path.moveTo(cx, dm.heightPixels * 0.78f)
                path.lineTo(cx, dm.heightPixels * 0.30f)
            }
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 280))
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
     * WhatsApp automation helper:
     * If WhatsApp is already open on the target chat (via direct phone intent), it types & taps Send.
     * Otherwise it taps Search, searches the contact name, opens the matching chat, types message, and taps Send.
     */
    suspend fun automateWhatsAppSend(
        contactName: String,
        message: String,
        openedDirectlyToChat: Boolean,
        isCancelled: () -> Boolean
    ): Result<String> {
        val pkgCandidates = listOf("com.whatsapp", "com.whatsapp.w4b")
        // Wait for WhatsApp window to come to foreground
        waitUntil(timeoutMs = 5000, isCancelled = isCancelled) {
            rootInActiveWindow?.packageName?.toString() in pkgCandidates
        }
        if (isCancelled()) return Result.failure(Exception("Cancel kar diya gaya"))

        if (!openedDirectlyToChat) {
            // Step 1: Click Search icon / bar
            val searchNodes = pkgCandidates.flatMap { pkg ->
                findNodesByViewId("$pkg:id/menuitem_search")
            } + findNodesByText("Search", exact = false) + findNodesByText("Ask Meta AI or Search", exact = false)

            val searchBtn = searchNodes.firstOrNull { it.packageName?.toString() in pkgCandidates }
            if (searchBtn != null) {
                clickNodeOrAncestor(searchBtn)
                delay(650)
            } else {
                // Retry once more after short wait
                delay(700)
                val retry = findNodesByText("Search", exact = false)
                    .firstOrNull { it.packageName?.toString() in pkgCandidates }
                if (retry != null) {
                    clickNodeOrAncestor(retry)
                    delay(650)
                }
            }
            if (isCancelled()) return Result.failure(Exception("Cancel kar diya gaya"))

            // Step 2: Type contact name into search input
            val searchInput = findEditableNodes().firstOrNull { it.packageName?.toString() in pkgCandidates }
                ?: return Result.failure(Exception("WhatsApp search bar nahi mila"))
            typeText(searchInput, contactName)
            delay(1300)
            if (isCancelled()) return Result.failure(Exception("Cancel kar diya gaya"))

            // Step 3: Click matching contact row
            val rowMatches = pkgCandidates.flatMap { pkg ->
                findNodesByViewId("$pkg:id/conversations_row_contact_name")
            }.filter {
                it.text?.toString()?.contains(contactName, ignoreCase = true) == true
            }.ifEmpty {
                findNodesByText(contactName, exact = false).filter {
                    val isSearchInput = it.isEditable
                    !isSearchInput && it.packageName?.toString() in pkgCandidates
                }
            }

            val contactNode = rowMatches.firstOrNull()
                ?: return Result.failure(Exception("WhatsApp mein '$contactName' nahi mila"))
            if (!clickNodeOrAncestor(contactNode)) {
                return Result.failure(Exception("Contact chat khol nahi saka"))
            }
            delay(1100)
        } else {
            delay(900)
        }

        if (isCancelled()) return Result.failure(Exception("Cancel kar diya gaya"))

        // Step 4: Find message input field (entry) and set text
        var entryNode: AccessibilityNodeInfo? = null
        waitUntil(timeoutMs = 3500, isCancelled = isCancelled) {
            entryNode = pkgCandidates.flatMap { pkg ->
                findNodesByViewId("$pkg:id/entry")
            }.firstOrNull() ?: findEditableNodes().lastOrNull { it.packageName?.toString() in pkgCandidates }
            entryNode != null
        }
        val targetEntry = entryNode
            ?: return Result.failure(Exception("WhatsApp message box nahi mila"))
        if (!typeText(targetEntry, message)) {
            return Result.failure(Exception("Message type nahi ho saka"))
        }
        delay(550)
        if (isCancelled()) return Result.failure(Exception("Cancel kar diya gaya"))

        // Step 5: Click Send button
        val sendCandidates = pkgCandidates.flatMap { pkg ->
            findNodesByViewId("$pkg:id/send")
        } + findNodesByText("Send", exact = true)

        val sendBtn = sendCandidates.firstOrNull { it.packageName?.toString() in pkgCandidates }
            ?: return Result.failure(Exception("WhatsApp Send button nahi mila"))
        val sent = clickNodeOrAncestor(sendBtn)
        return if (sent) {
            Result.success("WhatsApp message bhej diya gaya")
        } else {
            Result.failure(Exception("Send button tap nahi ho saka"))
        }
    }

    /**
     * YouTube automation helper: waits for search results and clicks the first video item.
     */
    suspend fun automateYouTubePlayFirstVideo(isCancelled: () -> Boolean): Result<String> {
        val ytPkg = "com.google.android.youtube"
        waitUntil(timeoutMs = 5000, isCancelled = isCancelled) {
            rootInActiveWindow?.packageName?.toString() == ytPkg
        }
        delay(1800)
        if (isCancelled()) return Result.failure(Exception("Cancel kar diya gaya"))

        // Heuristic 1: Try tapping nodes in the results region with video-like descriptions
        val root = rootInActiveWindow ?: return Result.failure(Exception("YouTube screen nahi mili"))
        val dm = resources.displayMetrics
        val minTopY = (dm.heightPixels * 0.16f).toInt()
        val maxTopY = (dm.heightPixels * 0.72f).toInt()

        var firstVideoNode: AccessibilityNodeInfo? = null
        fun findCandidate(node: AccessibilityNodeInfo?) {
            if (node == null || firstVideoNode != null) return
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
                    firstVideoNode = node
                    return
                }
            }
            for (i in 0 until node.childCount) {
                findCandidate(node.getChild(i))
            }
        }
        findCandidate(root)

        if (firstVideoNode != null && clickNodeOrAncestor(firstVideoNode)) {
            return Result.success("YouTube video chala di gayi")
        }

        // Heuristic 2: Fallback tap at typical first-video result position below header/filter chips
        val tapped = tapPoint(dm.widthPixels * 0.5f, dm.heightPixels * 0.32f)
        return if (tapped) {
            Result.success("Pehli YouTube video par tap kiya")
        } else {
            Result.failure(Exception("YouTube video click nahi ho saki"))
        }
    }

    private suspend fun waitUntil(
        timeoutMs: Long,
        intervalMs: Long = 250L,
        isCancelled: () -> Boolean,
        condition: () -> Boolean
    ): Boolean {
        val start = System.currentTimeMillis()
        while (System.currentTimeMillis() - start < timeoutMs) {
            if (isCancelled()) return false
            if (condition()) return true
            delay(intervalMs)
        }
        return false
    }

    companion object {
        private const val TAG = "JarvisA11y"
        private val instanceRef = AtomicReference<JarvisAccessibilityService?>(null)

        val instance: JarvisAccessibilityService?
            get() = instanceRef.get()
    }
}
