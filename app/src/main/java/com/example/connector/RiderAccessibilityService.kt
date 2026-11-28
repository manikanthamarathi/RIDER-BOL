package com.example.connector

import android.accessibilityservice.AccessibilityService
import android.os.Bundle
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.example.connector.adapters.AdapterRegistry
import com.example.connector.adapters.RawScreenSnapshot
import com.example.core.RiderAppsCatalog
import com.example.data.InspectorLogEntity
import com.example.data.RiderDatabase
import com.example.data.RiderRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

private const val TAG = "RiderAccessibilitySvc"

class RiderAccessibilityService : AccessibilityService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val adapterRegistry by lazy { AdapterRegistry(applicationContext) }
    private var lastSnapshotTimestamp = 0L
    private var lastParsedSignature: String = ""
    private var lastParsedAtMillis: Long = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        ConnectorRuntimeBridge.accessibilityRuleExecutor = { action, labels, viewIds ->
            performVoiceActionOnScreen(action, labels, viewIds)
        }
        ConnectorRuntimeBridge.accessibilityChatSender = { text, sendLabels, sendViewIds ->
            fillAndSendChatOnScreen(text, sendLabels, sendViewIds)
        }
        ConnectorRuntimeBridge.accessibilityChatReader = {
            readLastVisibleChatText()
        }
        ConnectorRuntimeBridge.updateLastSummary("Accessibility active — observing ticked apps only")
        Log.d(TAG, "RiderAccessibilityService connected.")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString() ?: return
        val monitored = ConnectorRuntimeBridge.monitoredPackages.value
        // Strictly ignore all non-ticked apps (banking, UPI, SMS, personal apps).
        if (pkg !in monitored) return

        val now = System.currentTimeMillis()
        if (now - lastSnapshotTimestamp < 1_500L) return
        lastSnapshotTimestamp = now

        val root = rootInActiveWindow ?: return
        val buttonLabels = mutableListOf<String>()
        val hierarchyLines = mutableListOf<String>()
        val visibleTexts = mutableListOf<String>()
        collectNodeSummary(root, depth = 0, buttons = buttonLabels, lines = hierarchyLines)
        collectLeafTexts(root, visibleTexts, depth = 0)

        val className = event.className?.toString().orEmpty()
        val summary = "Screen: ${className.substringAfterLast('.')} • ${buttonLabels.size} clickable controls"
        ConnectorRuntimeBridge.updateLastSummary(summary)

        val actionsStr = buttonLabels.distinct().take(15).joinToString(" | ")
        val treeStr = hierarchyLines.take(24).joinToString("\n")
        val snapshot = RawScreenSnapshot(
            packageName = pkg,
            screenClassName = className,
            visibleTexts = visibleTexts.distinct().take(30),
            clickableLabels = buttonLabels.distinct().take(20)
        )

        serviceScope.launch {
            try {
                val repo = RiderRepository(RiderDatabase.getInstance(applicationContext))
                val profile = repo.ensureDefaultProfile()
                val customApps = RiderRepository.parseCustomApps(profile.customAppsSerialized)
                val appLabel = RiderAppsCatalog.labelForPackage(pkg, customApps)

                if (ConnectorRuntimeBridge.isInspectorRecording.value) {
                    repo.insertInspectorLog(
                        InspectorLogEntity(
                            sourceType = "ACCESSIBILITY",
                            packageName = pkg,
                            appLabel = appLabel,
                            title = className.substringAfterLast('.'),
                            bodyText = "Captured ${buttonLabels.size} interactive nodes",
                            actionLabels = actionsStr,
                            viewHierarchy = treeStr
                        )
                    )
                }

                // Automatically parse visible order screens using the app's verified JSON rule set.
                // Unverified apps ("needs_inspector_log") safely return null without inventing UI IDs.
                val adapter = adapterRegistry.resolveForPackage(pkg, isSimulatedSample = false)
                val parsed = adapter.parseOrder(snapshot, profile)
                if (parsed != null) {
                    val signature = "${parsed.packageName}|${parsed.restaurantName}|${parsed.grossPayInr}|${parsed.distanceKm}"
                    val currentTime = System.currentTimeMillis()
                    if (signature != lastParsedSignature || currentTime - lastParsedAtMillis > 20_000L) {
                        lastParsedSignature = signature
                        lastParsedAtMillis = currentTime
                        val insertedId = repo.insertOrder(parsed)
                        ConnectorRuntimeBridge.emitParsedOrder(parsed.copy(id = insertedId))
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error handling accessibility event for $pkg", e)
            }
        }
    }

    override fun onInterrupt() {
        ConnectorRuntimeBridge.updateLastSummary("Accessibility connector interrupted")
    }

    override fun onDestroy() {
        super.onDestroy()
        ConnectorRuntimeBridge.accessibilityRuleExecutor = null
        ConnectorRuntimeBridge.accessibilityChatSender = null
        ConnectorRuntimeBridge.accessibilityChatReader = null
        serviceScope.cancel()
    }

    private fun performVoiceActionOnScreen(
        action: RiderAppAction,
        candidateLabels: List<String>,
        candidateViewIds: List<String>
    ): ActionDispatchResult {
        val root = rootInActiveWindow ?: return ActionDispatchResult(
            dispatchedViaAccessibility = false,
            buttonNotFound = true,
            message = "Could not find an active delivery app screen. Please tap ${action.displayLabel} when safe."
        )
        val pkg = root.packageName?.toString().orEmpty()
        if (pkg !in ConnectorRuntimeBridge.monitoredPackages.value) {
            return ActionDispatchResult(
                dispatchedViaAccessibility = false,
                buttonNotFound = true,
                message = "Current screen is not a ticked delivery app — could not tap ${action.displayLabel}. Please tap it manually."
            )
        }

        val matchingNode = findClickableNodeMatching(root, candidateLabels, candidateViewIds)
        return if (matchingNode != null && matchingNode.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            val clickedLabel = matchingNode.text?.toString()
                ?: matchingNode.contentDescription?.toString()
                ?: action.displayLabel
            ActionDispatchResult(
                dispatchedViaAccessibility = true,
                buttonNotFound = false,
                message = "Pressed '$clickedLabel' in the delivery app."
            )
        } else {
            ActionDispatchResult(
                dispatchedViaAccessibility = false,
                buttonNotFound = true,
                message = "Could not find the ${action.displayLabel} button on screen. Please tap it manually when safe."
            )
        }
    }

    private fun fillAndSendChatOnScreen(
        text: String,
        sendLabels: List<String>,
        sendViewIds: List<String>
    ): ActionDispatchResult {
        val root = rootInActiveWindow ?: return ActionDispatchResult(
            dispatchedViaAccessibility = false,
            buttonNotFound = true,
            message = "Chat screen not open — please tap Chat in the delivery app and send manually."
        )
        val pkg = root.packageName?.toString().orEmpty()
        if (pkg !in ConnectorRuntimeBridge.monitoredPackages.value) {
            return ActionDispatchResult(
                dispatchedViaAccessibility = false,
                buttonNotFound = true,
                message = "Delivery app chat is not in foreground. Please open chat and tap Send."
            )
        }
        val editable = findEditableNode(root) ?: return ActionDispatchResult(
            dispatchedViaAccessibility = false,
            buttonNotFound = true,
            message = "Could not find the chat input box on screen. Please tap Chat in the delivery app."
        )
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        editable.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        val sendNode = findClickableNodeMatching(root, sendLabels, sendViewIds)
        return if (sendNode != null && sendNode.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            ActionDispatchResult(
                dispatchedViaAccessibility = true,
                buttonNotFound = false,
                message = "Sent message through delivery app chat."
            )
        } else {
            ActionDispatchResult(
                dispatchedViaAccessibility = false,
                buttonNotFound = true,
                message = "Typed message into chat, but could not find the Send button. Please tap Send."
            )
        }
    }

    private fun readLastVisibleChatText(): String? {
        val root = rootInActiveWindow ?: return null
        val pkg = root.packageName?.toString().orEmpty()
        if (pkg !in ConnectorRuntimeBridge.monitoredPackages.value) return null
        val texts = mutableListOf<String>()
        collectLeafTexts(root, texts, 0)
        return texts.lastOrNull { it.length in 4..180 }
    }

    private fun findEditableNode(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (node == null) return null
        if (node.isEditable) return node
        for (i in 0 until node.childCount) {
            val found = findEditableNode(node.getChild(i))
            if (found != null) return found
        }
        return null
    }

    private fun collectLeafTexts(node: AccessibilityNodeInfo?, out: MutableList<String>, depth: Int) {
        if (node == null || depth > 10 || out.size > 40) return
        val txt = node.text?.toString()?.trim().orEmpty()
        if (txt.isNotBlank() && !node.isEditable && !node.isClickable) {
            out.add(txt)
        }
        for (i in 0 until node.childCount) {
            collectLeafTexts(node.getChild(i), out, depth + 1)
        }
    }

    private fun findClickableNodeMatching(
        node: AccessibilityNodeInfo?,
        keywords: List<String>,
        viewIds: List<String>
    ): AccessibilityNodeInfo? {
        if (node == null) return null
        val text = node.text?.toString().orEmpty()
        val desc = node.contentDescription?.toString().orEmpty()
        val id = node.viewIdResourceName.orEmpty()
        val combined = "$text $desc".lowercase()

        val idMatched = viewIds.any { it.isNotBlank() && id.endsWith(it, ignoreCase = true) }
        val textMatched = keywords.any { it.isNotBlank() && combined.contains(it.lowercase()) }

        if (idMatched || textMatched) {
            var target: AccessibilityNodeInfo? = node
            while (target != null && !target.isClickable) {
                target = target.parent
            }
            if (target != null) return target
        }

        for (i in 0 until node.childCount) {
            val found = findClickableNodeMatching(node.getChild(i), keywords, viewIds)
            if (found != null) return found
        }
        return null
    }

    private fun collectNodeSummary(
        node: AccessibilityNodeInfo?,
        depth: Int,
        buttons: MutableList<String>,
        lines: MutableList<String>
    ) {
        if (node == null || depth > 8 || lines.size >= 30) return
        val text = node.text?.toString()?.trim().orEmpty()
        val desc = node.contentDescription?.toString()?.trim().orEmpty()
        val resId = node.viewIdResourceName?.substringAfterLast('/').orEmpty()

        if (node.isClickable && (text.isNotEmpty() || desc.isNotEmpty())) {
            buttons.add(text.ifEmpty { desc })
        }
        if (text.isNotEmpty() || desc.isNotEmpty() || resId.isNotEmpty()) {
            val indent = "  ".repeat(depth.coerceAtMost(4))
            val label = text.ifEmpty { desc }.take(40)
            val idTag = if (resId.isNotEmpty()) " #$resId" else ""
            val clickTag = if (node.isClickable) " [CLICK]" else ""
            lines.add("$indent• $label$idTag$clickTag")
        }

        for (i in 0 until node.childCount) {
            collectNodeSummary(node.getChild(i), depth + 1, buttons, lines)
        }
    }
}
