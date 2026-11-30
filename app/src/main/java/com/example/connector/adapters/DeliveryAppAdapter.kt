package com.example.connector.adapters

import com.example.connector.ActionDispatchResult
import com.example.connector.ConnectorRuntimeBridge
import com.example.connector.DeliveryScreenIntelligence
import com.example.connector.RiderAppAction
import com.example.data.OrderRecordEntity
import com.example.data.RiderProfileEntity
import org.json.JSONObject

data class ActionRule(
    val labels: List<String> = emptyList(),
    val viewIds: List<String> = emptyList()
)

data class AdapterRuleSet(
    val appId: String,
    val displayName: String,
    val status: String, // "needs_inspector_log", "active", "test_mode"
    val verified: Boolean,
    val packageName: String,
    val packageNames: List<String> = emptyList(),
    val packageKeywords: List<String> = emptyList(),
    val notes: String,
    val notificationPatterns: List<String>,
    val screenClassNames: List<String>,
    val actions: Map<String, ActionRule>
) {
    val needsInspectorLog: Boolean
        get() = !verified || status.equals("needs_inspector_log", ignoreCase = true)

    val allPackageNames: List<String>
        get() = (listOf(packageName) + packageNames)
            .map { it.trim() }
            .filter { it.isNotBlank() && it != "*" }
            .distinct()

    fun matchesPackage(pkg: String): Boolean {
        if (pkg.isBlank()) return false
        if (packageName == "*") return true
        if (allPackageNames.any { it.equals(pkg, ignoreCase = true) }) return true
        val lower = pkg.lowercase()
        return packageKeywords.any { kw -> kw.isNotBlank() && lower.contains(kw.lowercase()) }
    }

    companion object {
        fun fromJson(jsonText: String): AdapterRuleSet {
            val obj = JSONObject(jsonText)
            val notifArr = obj.optJSONArray("notificationPatterns")
            val patterns = mutableListOf<String>()
            if (notifArr != null) {
                for (i in 0 until notifArr.length()) patterns.add(notifArr.optString(i))
            }
            val screenArr = obj.optJSONArray("screenClassNames")
            val screens = mutableListOf<String>()
            if (screenArr != null) {
                for (i in 0 until screenArr.length()) screens.add(screenArr.optString(i))
            }
            val pkgArr = obj.optJSONArray("packageNames")
            val packages = mutableListOf<String>()
            if (pkgArr != null) {
                for (i in 0 until pkgArr.length()) {
                    val p = pkgArr.optString(i).trim()
                    if (p.isNotBlank()) packages.add(p)
                }
            }
            val kwArr = obj.optJSONArray("packageKeywords")
            val keywords = mutableListOf<String>()
            if (kwArr != null) {
                for (i in 0 until kwArr.length()) {
                    val k = kwArr.optString(i).trim()
                    if (k.isNotBlank()) keywords.add(k)
                }
            }
            val actionsObj = obj.optJSONObject("actions")
            val actionsMap = mutableMapOf<String, ActionRule>()
            if (actionsObj != null) {
                val keys = actionsObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val ruleObj = actionsObj.optJSONObject(k)
                    val labels = mutableListOf<String>()
                    val viewIds = mutableListOf<String>()
                    ruleObj?.optJSONArray("labels")?.let { arr ->
                        for (i in 0 until arr.length()) labels.add(arr.optString(i))
                    }
                    ruleObj?.optJSONArray("viewIds")?.let { arr ->
                        for (i in 0 until arr.length()) viewIds.add(arr.optString(i))
                    }
                    actionsMap[k] = ActionRule(labels = labels, viewIds = viewIds)
                }
            }
            return AdapterRuleSet(
                appId = obj.optString("appId"),
                displayName = obj.optString("displayName"),
                status = obj.optString("status", "needs_inspector_log"),
                verified = obj.optBoolean("verified", false),
                packageName = obj.optString("packageName", ""),
                packageNames = packages,
                packageKeywords = keywords,
                notes = obj.optString("notes", ""),
                notificationPatterns = patterns,
                screenClassNames = screens,
                actions = actionsMap
            )
        }
    }
}

data class RawNotificationData(
    val packageName: String,
    val title: String,
    val body: String,
    val actionLabels: List<String> = emptyList()
)

data class RawScreenSnapshot(
    val packageName: String,
    val screenClassName: String,
    val visibleTexts: List<String>,
    val clickableLabels: List<String>
)

interface DeliveryAppAdapter {
    val appId: String
    val displayName: String
    val rules: AdapterRuleSet

    fun detectNewOrder(notification: RawNotificationData): Boolean
    fun parseOrder(screen: RawScreenSnapshot, profile: RiderProfileEntity): OrderRecordEntity?
    fun accept(): ActionDispatchResult
    fun decline(): ActionDispatchResult
    fun markPickedUp(): ActionDispatchResult
    fun markDelivered(): ActionDispatchResult
    fun openCall(): ActionDispatchResult
    fun openChat(): ActionDispatchResult
    fun sendChat(text: String): ActionDispatchResult
    fun readChatReplies(): String?
    fun goOnline(): ActionDispatchResult = ConnectorRuntimeBridge.dispatchActionToDeliveryApp(RiderAppAction.GO_ONLINE)
    fun goOffline(): ActionDispatchResult = ConnectorRuntimeBridge.dispatchActionToDeliveryApp(RiderAppAction.GO_OFFLINE)
}

abstract class RuleDrivenDeliveryAdapter(
    override val rules: AdapterRuleSet
) : DeliveryAppAdapter {

    override val appId: String get() = rules.appId
    override val displayName: String get() = rules.displayName

    private val inrRegex = Regex("(?:₹|Rs\\.?|INR)\\s*(\\d+(?:\\.\\d{1,2})?)", RegexOption.IGNORE_CASE)

    override fun detectNewOrder(notification: RawNotificationData): Boolean {
        if (rules.needsInspectorLog) return false
        if (rules.packageName != "*" && !rules.matchesPackage(notification.packageName)) {
            return false
        }
        val combined = "${notification.title} ${notification.body}".lowercase()
        val hasPattern = rules.notificationPatterns.any { pattern ->
            pattern.isNotBlank() && combined.contains(pattern.lowercase())
        }
        return hasPattern && inrRegex.containsMatchIn(combined)
    }

    override fun parseOrder(screen: RawScreenSnapshot, profile: RiderProfileEntity): OrderRecordEntity? {
        if (rules.needsInspectorLog) return null
        val analysis = DeliveryScreenIntelligence.analyzeScreen(screen)
        if (!analysis.isRealOrderOffer) return null
        return DeliveryScreenIntelligence.toOrderRecord(
            analysis = analysis,
            packageName = screen.packageName,
            profile = profile,
            fallbackAppLabel = displayName
        )
    }

    override fun accept(): ActionDispatchResult = dispatchRuleAction("accept", RiderAppAction.ACCEPT)
    override fun decline(): ActionDispatchResult = dispatchRuleAction("decline", RiderAppAction.DECLINE)
    override fun markPickedUp(): ActionDispatchResult = dispatchRuleAction("picked_up", RiderAppAction.PICKED_UP)
    override fun markDelivered(): ActionDispatchResult = dispatchRuleAction("delivered", RiderAppAction.DELIVERED)
    override fun openCall(): ActionDispatchResult = dispatchRuleAction("call_customer", RiderAppAction.CALL_CUSTOMER)
    override fun openChat(): ActionDispatchResult = dispatchRuleAction("chat_customer", RiderAppAction.CHAT_CUSTOMER)
    override fun goOnline(): ActionDispatchResult = dispatchRuleAction("go_online", RiderAppAction.GO_ONLINE)
    override fun goOffline(): ActionDispatchResult = dispatchRuleAction("go_offline", RiderAppAction.GO_OFFLINE)

    override fun sendChat(text: String): ActionDispatchResult {
        if (rules.needsInspectorLog) {
            return notConnectedResult("send chat")
        }
        val rule = rules.actions["send_chat"]
        return ConnectorRuntimeBridge.dispatchTextAndClick(
            text = text,
            candidateLabels = rule?.labels.orEmpty().ifEmpty { listOf("send", "reply") },
            candidateViewIds = rule?.viewIds.orEmpty()
        )
    }

    override fun readChatReplies(): String? {
        if (rules.needsInspectorLog) return null
        return ConnectorRuntimeBridge.readLatestChatSnippet()
    }

    private fun dispatchRuleAction(ruleKey: String, fallbackAction: RiderAppAction): ActionDispatchResult {
        if (rules.needsInspectorLog) {
            return notConnectedResult(fallbackAction.displayLabel)
        }
        val rule = rules.actions[ruleKey]
        val dynamicHint = ConnectorRuntimeBridge.latestDetectedActionHint(fallbackAction)
        val mergedLabels = buildList {
            if (!dynamicHint.isNullOrBlank()) add(dynamicHint)
            addAll(rule?.labels.orEmpty())
            addAll(fallbackAction.buttonKeywords)
        }.distinct()
        return ConnectorRuntimeBridge.dispatchActionWithRules(
            action = fallbackAction,
            candidateLabels = mergedLabels,
            candidateViewIds = rule?.viewIds.orEmpty(),
            targetPackageName = rules.packageName.takeIf { it.isNotBlank() && it != "*" }
        )
    }

    protected fun notConnectedResult(actionName: String): ActionDispatchResult {
        return ActionDispatchResult(
            dispatchedViaAccessibility = false,
            buttonNotFound = true,
            message = "$displayName is not connected yet — needs Inspector log before Rider Bol can press $actionName. Please tap it manually or record an Inspector log."
        )
    }
}
