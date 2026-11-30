package com.example.connector

import android.graphics.Rect
import android.os.Bundle
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Callback backed by `AccessibilityService.dispatchGesture` for:
 * - Left-to-right **Slide-to-Accept / Swipe-to-Accept** sliders (Blinkit, Zomato, Swiggy, Zepto)
 * - Coordinate tap fallback when custom Flutter/Compose/React Native buttons ignore `ACTION_CLICK`
 */
fun interface AccessibilityGestureDispatcher {
    fun dispatchStroke(
        startX: Float,
        startY: Float,
        endX: Float,
        endY: Float,
        durationMs: Long
    ): Boolean
}

/**
 * Safe Tier 2 user-initiated Accessibility UI helper.
 *
 * Strictly enforces:
 * - Package allow-list verification (only runs on delivery apps ticked by the rider).
 * - Null safety, visibility/enabled checks, parent-clickable traversal, AND
 *   Slide-to-Accept / coordinate tap gesture fallback for modern Indian delivery apps.
 * - Explicit failure reporting so Rider Bol never pretends an action succeeded.
 */
object AccessibilityActionHelper {

    fun safeClickMatchingNode(
        root: AccessibilityNodeInfo?,
        allowedPackages: Set<String>,
        actionLabel: String,
        candidateLabels: List<String>,
        candidateViewIds: List<String> = emptyList(),
        preferSlideGesture: Boolean = false,
        gestureDispatcher: AccessibilityGestureDispatcher? = null
    ): ActionDispatchResult {
        if (root == null) {
            return ActionDispatchResult(
                dispatchedViaAccessibility = false,
                buttonNotFound = true,
                message = "No active delivery screen found. Please tap $actionLabel manually when safe."
            )
        }
        val pkg = root.packageName?.toString().orEmpty()
        if (pkg.isBlank() || pkg !in allowedPackages) {
            return ActionDispatchResult(
                dispatchedViaAccessibility = false,
                buttonNotFound = true,
                message = "Current screen is not a connected delivery app — please tap $actionLabel manually."
            )
        }

        // First search clickable nodes; if not found (custom slider or Flutter/RN view), search visible text nodes too
        val clickableTarget = findSafeClickableNode(root, candidateLabels, candidateViewIds)
        val rawTarget = clickableTarget ?: findMatchingVisibleNode(root, candidateLabels, candidateViewIds)
            ?: return ActionDispatchResult(
                dispatchedViaAccessibility = false,
                buttonNotFound = true,
                message = "Could not find the $actionLabel button on screen. Please tap it manually when safe."
            )

        val matchedLabel = extractNodeLabel(rawTarget).ifBlank { actionLabel }
        val bounds = Rect()
        rawTarget.getBoundsInScreen(bounds)

        val looksLikeSlider = preferSlideGesture ||
            matchedLabel.contains("slide", ignoreCase = true) ||
            matchedLabel.contains("swipe", ignoreCase = true) ||
            rawTarget.className?.toString()?.contains("SeekBar", ignoreCase = true) == true ||
            rawTarget.viewIdResourceName?.contains("slide", ignoreCase = true) == true ||
            rawTarget.viewIdResourceName?.contains("swipe", ignoreCase = true) == true

        // 1. Handle Slide-to-Accept / Swipe-to-Accept sliders via smooth left-to-right gesture
        if (looksLikeSlider && gestureDispatcher != null && bounds.width() >= 140 && bounds.height() >= 30) {
            // Walk up once if the text node itself is narrow inside a wider slider bar
            val sliderBounds = resolveSliderTrackBounds(rawTarget, bounds)
            val startX = sliderBounds.left + sliderBounds.width() * 0.12f
            val endX = sliderBounds.right - sliderBounds.width() * 0.08f
            val midY = sliderBounds.exactCenterY()
            val swiped = runCatching {
                gestureDispatcher.dispatchStroke(startX, midY, endX, midY, 340L)
            }.getOrDefault(false)
            if (swiped) {
                return ActionDispatchResult(
                    dispatchedViaAccessibility = true,
                    buttonNotFound = false,
                    message = "Swiped '$matchedLabel' in your delivery app."
                )
            }
        }

        // 2. Standard Accessibility ACTION_CLICK
        val clicked = clickableTarget != null &&
            runCatching { clickableTarget.performAction(AccessibilityNodeInfo.ACTION_CLICK) }
                .getOrDefault(false)
        if (clicked) {
            return ActionDispatchResult(
                dispatchedViaAccessibility = true,
                buttonNotFound = false,
                message = "Tapped '$matchedLabel' in your delivery app."
            )
        }

        // 3. Coordinate tap gesture fallback (essential for Blinkit/Zepto custom views & Compose/Flutter buttons)
        if (gestureDispatcher != null && bounds.width() > 8 && bounds.height() > 8) {
            val cx = bounds.exactCenterX()
            val cy = bounds.exactCenterY()
            val tapped = runCatching {
                gestureDispatcher.dispatchStroke(cx, cy, cx, cy, 80L)
            }.getOrDefault(false)
            if (tapped) {
                return ActionDispatchResult(
                    dispatchedViaAccessibility = true,
                    buttonNotFound = false,
                    message = "Tapped '$matchedLabel' in your delivery app."
                )
            }
        }

        return ActionDispatchResult(
            dispatchedViaAccessibility = false,
            buttonNotFound = true,
            message = "Button '$matchedLabel' did not respond — please tap it manually when safe."
        )
    }

    private fun resolveSliderTrackBounds(node: AccessibilityNodeInfo, currentBounds: Rect): Rect {
        var best = Rect(currentBounds)
        var parent = node.parent
        var hops = 0
        while (parent != null && hops < 3) {
            val pRect = Rect()
            parent.getBoundsInScreen(pRect)
            if (pRect.width() > best.width() && pRect.height() <= best.height() * 3 && pRect.height() <= 260) {
                best = pRect
            }
            parent = parent.parent
            hops++
        }
        return best
    }

    private fun extractNodeLabel(node: AccessibilityNodeInfo): String {
        val direct = node.text?.toString()?.trim().orEmpty()
        if (direct.isNotBlank()) return direct
        val desc = node.contentDescription?.toString()?.trim().orEmpty()
        if (desc.isNotBlank()) return desc
        for (i in 0 until node.childCount) {
            val childTxt = node.getChild(i)?.text?.toString()?.trim().orEmpty()
            if (childTxt.isNotBlank()) return childTxt
        }
        return ""
    }

    fun safeTypeAndSendChat(
        root: AccessibilityNodeInfo?,
        allowedPackages: Set<String>,
        messageText: String,
        sendLabels: List<String>,
        sendViewIds: List<String> = emptyList(),
        gestureDispatcher: AccessibilityGestureDispatcher? = null
    ): ActionDispatchResult {
        if (root == null) {
            return ActionDispatchResult(
                dispatchedViaAccessibility = false,
                buttonNotFound = true,
                message = "Chat screen not open — open chat in your delivery app to send."
            )
        }
        val pkg = root.packageName?.toString().orEmpty()
        if (pkg.isBlank() || pkg !in allowedPackages) {
            return ActionDispatchResult(
                dispatchedViaAccessibility = false,
                buttonNotFound = true,
                message = "Delivery app chat is not open in foreground."
            )
        }
        val editable = findEditableNode(root) ?: return ActionDispatchResult(
            dispatchedViaAccessibility = false,
            buttonNotFound = true,
            message = "Could not find the chat text box on screen. Please tap Chat in your delivery app."
        )

        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, messageText)
        }
        val typed = runCatching { editable.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args) }
            .getOrDefault(false)
        if (!typed) {
            return ActionDispatchResult(
                dispatchedViaAccessibility = false,
                buttonNotFound = true,
                message = "Could not fill the chat input box — please paste and send manually."
            )
        }

        val sendResult = safeClickMatchingNode(
            root = root,
            allowedPackages = allowedPackages,
            actionLabel = "Send",
            candidateLabels = sendLabels,
            candidateViewIds = sendViewIds,
            gestureDispatcher = gestureDispatcher
        )

        return if (sendResult.dispatchedViaAccessibility) {
            ActionDispatchResult(
                dispatchedViaAccessibility = true,
                buttonNotFound = false,
                message = "Sent message through delivery app chat."
            )
        } else {
            ActionDispatchResult(
                dispatchedViaAccessibility = false,
                buttonNotFound = true,
                message = "Typed your message in chat — tap Send when ready."
            )
        }
    }

    fun findSafeClickableNode(
        node: AccessibilityNodeInfo?,
        keywords: List<String>,
        viewIds: List<String>,
        depth: Int = 0
    ): AccessibilityNodeInfo? {
        if (node == null || depth > 16) return null

        val text = node.text?.toString().orEmpty()
        val desc = node.contentDescription?.toString().orEmpty()
        val id = node.viewIdResourceName.orEmpty()
        val combined = "$text $desc".lowercase()

        val idMatched = viewIds.any { it.isNotBlank() && id.endsWith(it, ignoreCase = true) }
        val textMatched = keywords.any { it.isNotBlank() && combined.contains(it.lowercase()) }

        if (idMatched || textMatched) {
            var candidate: AccessibilityNodeInfo? = node
            var hops = 0
            while (candidate != null && hops < 6) {
                if (candidate.isClickable && candidate.isEnabled && candidate.isVisibleToUser) {
                    return candidate
                }
                candidate = candidate.parent
                hops++
            }
        }

        for (i in 0 until node.childCount) {
            val found = findSafeClickableNode(node.getChild(i), keywords, viewIds, depth + 1)
            if (found != null) return found
        }
        return null
    }

    fun findMatchingVisibleNode(
        node: AccessibilityNodeInfo?,
        keywords: List<String>,
        viewIds: List<String>,
        depth: Int = 0
    ): AccessibilityNodeInfo? {
        if (node == null || depth > 16) return null

        val text = node.text?.toString().orEmpty()
        val desc = node.contentDescription?.toString().orEmpty()
        val id = node.viewIdResourceName.orEmpty()
        val combined = "$text $desc".lowercase()

        val idMatched = viewIds.any { it.isNotBlank() && id.endsWith(it, ignoreCase = true) }
        val textMatched = keywords.any { it.isNotBlank() && combined.contains(it.lowercase()) }

        if ((idMatched || textMatched) && node.isVisibleToUser) {
            return node
        }

        for (i in 0 until node.childCount) {
            val found = findMatchingVisibleNode(node.getChild(i), keywords, viewIds, depth + 1)
            if (found != null) return found
        }
        return null
    }

    fun findEditableNode(node: AccessibilityNodeInfo?, depth: Int = 0): AccessibilityNodeInfo? {
        if (node == null || depth > 16) return null
        if (node.isEditable && node.isEnabled && node.isVisibleToUser) return node
        for (i in 0 until node.childCount) {
            val found = findEditableNode(node.getChild(i), depth + 1)
            if (found != null) return found
        }
        return null
    }
}
