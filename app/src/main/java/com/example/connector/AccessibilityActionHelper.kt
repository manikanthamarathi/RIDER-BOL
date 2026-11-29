package com.example.connector

import android.os.Bundle
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Safe Tier 2 user-initiated Accessibility UI helper.
 *
 * Strictly enforces:
 * - Package allow-list verification (only runs on delivery apps ticked by the rider).
 * - Null safety, visibility/enabled checks, and parent-clickable traversal when labels
 *   sit inside non-clickable child TextViews.
 * - Explicit failure reporting so Rider Bol never pretends a tap succeeded.
 */
object AccessibilityActionHelper {

    fun safeClickMatchingNode(
        root: AccessibilityNodeInfo?,
        allowedPackages: Set<String>,
        actionLabel: String,
        candidateLabels: List<String>,
        candidateViewIds: List<String> = emptyList()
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

        val target = findSafeClickableNode(root, candidateLabels, candidateViewIds)
            ?: return ActionDispatchResult(
                dispatchedViaAccessibility = false,
                buttonNotFound = true,
                message = "Could not find the $actionLabel button on screen. Please tap it manually when safe."
            )

        val clicked = runCatching { target.performAction(AccessibilityNodeInfo.ACTION_CLICK) }
            .getOrDefault(false)
        val matchedLabel = target.text?.toString()?.takeIf { it.isNotBlank() }
            ?: target.contentDescription?.toString()?.takeIf { it.isNotBlank() }
            ?: actionLabel

        return if (clicked) {
            ActionDispatchResult(
                dispatchedViaAccessibility = true,
                buttonNotFound = false,
                message = "Tapped '$matchedLabel' in your delivery app."
            )
        } else {
            ActionDispatchResult(
                dispatchedViaAccessibility = false,
                buttonNotFound = true,
                message = "Button '$matchedLabel' did not respond — please tap it manually when safe."
            )
        }
    }

    fun safeTypeAndSendChat(
        root: AccessibilityNodeInfo?,
        allowedPackages: Set<String>,
        messageText: String,
        sendLabels: List<String>,
        sendViewIds: List<String> = emptyList()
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

        val sendNode = findSafeClickableNode(root, sendLabels, sendViewIds)
        val sent = sendNode != null && runCatching {
            sendNode.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        }.getOrDefault(false)

        return if (sent) {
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
        if (node == null || depth > 14) return null

        val text = node.text?.toString().orEmpty()
        val desc = node.contentDescription?.toString().orEmpty()
        val id = node.viewIdResourceName.orEmpty()
        val combined = "$text $desc".lowercase()

        val idMatched = viewIds.any { it.isNotBlank() && id.endsWith(it, ignoreCase = true) }
        val textMatched = keywords.any { it.isNotBlank() && combined.contains(it.lowercase()) }

        if (idMatched || textMatched) {
            var candidate: AccessibilityNodeInfo? = node
            var hops = 0
            while (candidate != null && hops < 5) {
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

    fun findEditableNode(node: AccessibilityNodeInfo?, depth: Int = 0): AccessibilityNodeInfo? {
        if (node == null || depth > 14) return null
        if (node.isEditable && node.isEnabled && node.isVisibleToUser) return node
        for (i in 0 until node.childCount) {
            val found = findEditableNode(node.getChild(i), depth + 1)
            if (found != null) return found
        }
        return null
    }
}
