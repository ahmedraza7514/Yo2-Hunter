package com.yo2.autoclaim

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import java.util.regex.Pattern

/**
 * Text-node based detection over the accessibility tree — the old app's core
 * approach. Scans node text/contentDescription for envelope keywords, open
 * buttons, countdown timers and claim results.
 */
object TargetDetection {

    enum class TargetType {
        FLOATING_ENVELOPE,
        OPEN_BUTTON,
        COUNTDOWN_LABEL,
        CLAIM_CONFIRMATION,
        CLAIM_FAILED_LABEL
    }

    data class IdentifiedTarget(
        val node: AccessibilityNodeInfo,
        val bounds: Rect,
        val targetType: TargetType,
        val textSnippet: String,
        val countdownSeconds: Int? = null,
        val amount: Int? = null
    )

    private val countdownPatternMinutesSeconds: Pattern = Pattern.compile("(\\d{1,2}):(\\d{2})")
    private val countdownPatternSeconds: Pattern = Pattern.compile("(\\d{1,3})\\s*(?:s|sec|秒)")

    // Tokens that always mark an envelope, whatever the user's keyword list says
    // (the banner writes the multiplier with a "×" sign, not the letter "x").
    private val ALWAYS_ENVELOPE_TOKENS = listOf("×599999", "×99999", "×39999", "×9999", "x599999", "x99999", "x39999", "x9999", "lucky money")

    // A longer label may still be a countdown ("Open after 07:08") — accept
    // up to 24 chars when it also carries one of these hints; a bare MM:SS
    // in a long text is more likely a chat timestamp than a popup timer.
    private val countdownHints = listOf(
        "open", "after", "left", "countdown", "lucky", "ready", "in "
    )

    private val failedTexts = listOf(
        "received completely", // NOTE: this phrase means empty-but-shown; handled by caller context
        "too late", "already finished", "has been received", "抢光了", "已抢完", "no more"
    )

    fun parseCountdownSeconds(text: String): Int? {
        val minSec = countdownPatternMinutesSeconds.matcher(text)
        if (minSec.find()) {
            val minutes = minSec.group(1)?.toIntOrNull() ?: 0
            val seconds = minSec.group(2)?.toIntOrNull() ?: 0
            return minutes * 60 + seconds
        }
        val sec = countdownPatternSeconds.matcher(text)
        if (sec.find()) {
            return sec.group(1)?.toIntOrNull()
        }
        return null
    }

    fun scanScreen(
        rootNode: AccessibilityNodeInfo?,
        envelopeKeywords: List<String>,
        openKeywords: List<String>,
        successKeywords: List<String>
    ): List<IdentifiedTarget> {
        if (rootNode == null) return emptyList()
        val results = ArrayList<IdentifiedTarget>()
        traverseNodes(rootNode) { node ->
            val viewId = node.viewIdResourceName?.lowercase().orEmpty()
            if (viewId.contains("envelope") || viewId.contains("redpacket") ||
                viewId.contains("red_packet") || viewId.contains("hongbao")
            ) {
                val bounds = Rect()
                node.getBoundsInScreen(bounds)
                if (bounds.width() > 0 && bounds.height() > 0) {
                    results.add(
                        IdentifiedTarget(node, bounds, TargetType.FLOATING_ENVELOPE, "viewId:$viewId")
                    )
                }
            }
            val text = nodeText(node)
            if (text.isNotEmpty()) {
                val lower = text.lowercase()
                val bounds = Rect()
                node.getBoundsInScreen(bounds)
                when {
                    // Claim confirmation — strongest signal, checked first.
                    lower.contains("received completely") || lower.contains("lucky money has been received") -> {
                        results.add(IdentifiedTarget(node, bounds, TargetType.CLAIM_CONFIRMATION, text))
                    }
                    successKeywords.any { lower.contains(it) } && bounds.top > 0 -> {
                        // Success keywords alone are weak (they appear in history lists too);
                        // the service confirms them only inside a claim flow.
                        results.add(IdentifiedTarget(node, bounds, TargetType.CLAIM_CONFIRMATION, text))
                    }
                    failedTexts.any { lower.contains(it) } && !lower.contains("received completely") -> {
                        results.add(IdentifiedTarget(node, bounds, TargetType.CLAIM_FAILED_LABEL, text))
                    }
                    // Open button: exact-ish match on a short label.
                    openKeywords.any { lower == it || (lower.length <= 14 && lower.contains(it)) } -> {
                        results.add(IdentifiedTarget(node, bounds, TargetType.OPEN_BUTTON, text))
                    }
                    // Countdown label: a timer with MM:SS or "NN s".
                    parseCountdownSeconds(text) != null &&
                        (text.length <= 12 ||
                            (text.length <= 24 &&
                                countdownHints.any { lower.contains(it) })) -> {
                        results.add(
                            IdentifiedTarget(
                                node, bounds, TargetType.COUNTDOWN_LABEL, text,
                                parseCountdownSeconds(text)
                            )
                        )
                    }
                    // Floating banner / envelope entry.
                    envelopeKeywords.any { lower.contains(it) } ||
                        ALWAYS_ENVELOPE_TOKENS.any { lower.contains(it) } -> {
                        results.add(
                            IdentifiedTarget(
                                node, bounds, TargetType.FLOATING_ENVELOPE, text,
                                amount = EnvelopePriority.parseAmount(text)
                            )
                        )
                    }
                }
            }
        }
        return results
    }

    /** Collect every visible text on screen (for Tips dialog checks etc.). */
    fun collectTexts(rootNode: AccessibilityNodeInfo?): List<String> {
        if (rootNode == null) return emptyList()
        val out = ArrayList<String>()
        traverseNodes(rootNode) { node ->
            val t = nodeText(node)
            if (t.isNotEmpty()) out.add(t)
        }
        return out
    }

    fun screenHasAnyText(rootNode: AccessibilityNodeInfo?, needles: List<String>): Boolean {
        val texts = collectTexts(rootNode)
        return texts.any { t -> needles.any { n -> t.contains(n, ignoreCase = true) } }
    }

    /** Find a node whose text matches one of the needles (exact or contains). */
    fun findNodeByText(rootNode: AccessibilityNodeInfo?, needles: List<String>): IdentifiedTarget? {
        if (rootNode == null) return null
        var found: IdentifiedTarget? = null
        traverseNodes(rootNode) { node ->
            if (found == null) {
                val t = nodeText(node)
                if (t.isNotEmpty() && needles.any { n -> t.equals(n, ignoreCase = true) || t.contains(n, ignoreCase = true) }) {
                    val bounds = Rect()
                    node.getBoundsInScreen(bounds)
                    found = IdentifiedTarget(node, bounds, TargetType.OPEN_BUTTON, t)
                }
            }
        }
        return found
    }

    fun nodeText(node: AccessibilityNodeInfo): String {
        val t = node.text?.toString()?.trim().orEmpty()
        if (t.isNotEmpty()) return t
        return node.contentDescription?.toString()?.trim().orEmpty()
    }

    fun findClickableNode(node: AccessibilityNodeInfo): AccessibilityNodeInfo {
        var current: AccessibilityNodeInfo? = node
        while (current != null) {
            if (current.isClickable) return current
            current = current.parent
        }
        return node
    }

    private fun traverseNodes(root: AccessibilityNodeInfo, action: (AccessibilityNodeInfo) -> Unit) {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var count = 0
        while (!queue.isEmpty() && count < 600) {
            val current = queue.removeFirst()
            count++
            try {
                action(current)
                for (i in 0 until current.childCount) {
                    val child = current.getChild(i)
                    if (child != null) queue.add(child)
                }
            } catch (e: Exception) {
                // node recycled mid-scan — ignore
            }
        }
    }
}

/**
 * v3.0 priority rules (Ahmed Bhai, 2026-12-27 real-time test):
 * OPEN > x599999 > x99999 > x39999 > x9999; same amount = least
 * remaining timer first (Open > 59s > 2:59s > ...).
 */
object EnvelopePriority {
    val AMOUNTS = listOf(599999, 99999, 39999, 9999)
    private val amountPattern = Regex("""[x×]\s*(599999|99999|39999|9999)\b""")

    /** Parse "Send x599999" / "Send ×9999" from banner text, if present. */
    fun parseAmount(text: String): Int? =
        amountPattern.find(text.lowercase())?.groupValues?.get(1)?.toIntOrNull()

    /** Higher = claim sooner. Unknown amount ranks between 39999 and 9999
     *  (fail-to-action: never skip it, never let it beat a known big bag). */
    fun amountRank(amount: Int?): Int = when (amount) {
        599999 -> 50
        99999 -> 40
        39999 -> 30
        null -> 20
        9999 -> 10
        else -> 20
    }

    /**
     * Should a newly-seen banner preempt the countdown we are sitting on?
     * [newIsOpen] true for a DIRECT (Normal) banner. A fresh countdown
     * banner carries no readable remaining time, so amount decides; an
     * unreadable amount switches only when the current bag still has
     * >59s left (the current bag is queued, so nothing is wasted), and
     * never when the current bag is about to open.
     */
    fun shouldSwitch(
        currentAmount: Int?,
        currentRemainingSec: Int?,
        newIsOpen: Boolean,
        newAmount: Int?
    ): Boolean {
        if (newIsOpen) return true
        val remaining = currentRemainingSec ?: Int.MAX_VALUE
        if (remaining <= 59) return false
        if (newAmount != null && currentAmount != null) {
            return amountRank(newAmount) > amountRank(currentAmount)
        }
        if (newAmount != null && currentAmount == null) {
            return amountRank(newAmount) >= amountRank(39999)
        }
        // New amount unreadable (canvas banner): switch and queue the
        // current bag; it is remembered with its expiry.
        return true
    }
}

/** A countdown left behind, remembered until it expires (v3.0 queue). */
data class PendingEnvelope(
    val amount: Int?,
    val expiryMs: Long,
    val queuedAtMs: Long
) {
    fun remainingSec(nowMs: Long): Int = ((expiryMs - nowMs) / 1000L).toInt()
}
