package com.example.connector.adapters

import com.example.connector.ActionDispatchResult
import com.example.connector.ConnectorRuntimeBridge
import com.example.connector.RiderAppAction
import com.example.core.VehicleEconomics
import com.example.data.OrderRecordEntity
import com.example.data.OrderStatus
import com.example.data.RiderProfileEntity
import org.json.JSONObject
import kotlin.math.roundToInt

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
    val notes: String,
    val notificationPatterns: List<String>,
    val screenClassNames: List<String>,
    val actions: Map<String, ActionRule>
) {
    val needsInspectorLog: Boolean
        get() = !verified || status.equals("needs_inspector_log", ignoreCase = true)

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
}

abstract class RuleDrivenDeliveryAdapter(
    override val rules: AdapterRuleSet
) : DeliveryAppAdapter {

    override val appId: String get() = rules.appId
    override val displayName: String get() = rules.displayName

    private val inrRegex = Regex("(?:₹|Rs\\.?|INR)\\s*(\\d+(?:\\.\\d{1,2})?)", RegexOption.IGNORE_CASE)
    private val kmRegex = Regex("(\\d+(?:\\.\\d{1,2})?)\\s*km", RegexOption.IGNORE_CASE)
    private val minRegex = Regex("(\\d+)\\s*(?:min|mins|minutes)", RegexOption.IGNORE_CASE)

    override fun detectNewOrder(notification: RawNotificationData): Boolean {
        if (rules.needsInspectorLog) return false
        if (rules.packageName.isNotBlank() && rules.packageName != "*" &&
            !rules.packageName.equals(notification.packageName, ignoreCase = true)
        ) {
            return false
        }
        val combined = "${notification.title} ${notification.body}".lowercase()
        return rules.notificationPatterns.any { pattern ->
            pattern.isNotBlank() && combined.contains(pattern.lowercase())
        } && inrRegex.containsMatchIn(combined)
    }

    override fun parseOrder(screen: RawScreenSnapshot, profile: RiderProfileEntity): OrderRecordEntity? {
        if (rules.needsInspectorLog) return null
        val sanitizedTexts = screen.visibleTexts
            .map { com.example.data.RiderRepository.sanitizePersonalInfo(it).trim() }
            .filter { it.isNotEmpty() }
        val combined = sanitizedTexts.joinToString(" ")
        val grossPay = inrRegex.find(combined)?.groupValues?.getOrNull(1)?.toDoubleOrNull() ?: return null
        val distanceKm = kmRegex.find(combined)?.groupValues?.getOrNull(1)?.toDoubleOrNull() ?: 3.5
        val minutes = minRegex.find(combined)?.groupValues?.getOrNull(1)?.toIntOrNull()
            ?: (distanceKm * 4.5).roundToInt().coerceAtLeast(10)
        val fuelCost = VehicleEconomics.calculateFuelCostInr(
            distanceKm = distanceKm,
            mileageKmPerUnit = profile.mileageKmPerUnit,
            fuelPricePerUnit = profile.fuelPricePerUnit
        )
        val netPay = VehicleEconomics.calculateNetPayInr(
            grossPayInr = grossPay,
            distanceKm = distanceKm,
            mileageKmPerUnit = profile.mileageKmPerUnit,
            fuelPricePerUnit = profile.fuelPricePerUnit
        )

        val pickupLine = sanitizedTexts.firstOrNull {
            it.startsWith("Pickup", ignoreCase = true) || it.startsWith("From", ignoreCase = true)
        }?.substringAfter(':')?.trim()?.takeIf { it.isNotBlank() }

        val dropLine = sanitizedTexts.firstOrNull {
            it.startsWith("Drop", ignoreCase = true) || it.startsWith("To:", ignoreCase = true)
        }?.substringAfter(':')?.trim()?.takeIf { it.isNotBlank() }

        val restaurant = sanitizedTexts.firstOrNull { line ->
            line.length in 3..46 &&
                !line.startsWith("Pickup", ignoreCase = true) &&
                !line.startsWith("Drop", ignoreCase = true) &&
                !inrRegex.containsMatchIn(line)
        } ?: pickupLine ?: "$displayName Pickup"

        return OrderRecordEntity(
            platformName = displayName,
            packageName = screen.packageName,
            restaurantName = restaurant,
            pickupArea = pickupLine ?: "Pickup on $displayName",
            dropArea = dropLine ?: "Drop area (masked)",
            distanceKm = distanceKm,
            estimatedMinutes = minutes,
            trafficLevel = if (minutes / distanceKm.coerceAtLeast(0.5) > 5.0) "Heavy (estimated)" else "Moderate (estimated)",
            restaurantsOnRoute = "Captured via verified rule set",
            grossPayInr = grossPay,
            fuelCostInr = fuelCost,
            netPayInr = netPay,
            competingRidersCount = 2,
            status = OrderStatus.INCOMING.name,
            isSimulatedSample = false
        )
    }

    override fun accept(): ActionDispatchResult = dispatchRuleAction("accept", RiderAppAction.ACCEPT)
    override fun decline(): ActionDispatchResult = dispatchRuleAction("decline", RiderAppAction.DECLINE)
    override fun markPickedUp(): ActionDispatchResult = dispatchRuleAction("picked_up", RiderAppAction.PICKED_UP)
    override fun markDelivered(): ActionDispatchResult = dispatchRuleAction("delivered", RiderAppAction.DELIVERED)
    override fun openCall(): ActionDispatchResult = dispatchRuleAction("call_customer", RiderAppAction.CALL_CUSTOMER)
    override fun openChat(): ActionDispatchResult = dispatchRuleAction("chat_customer", RiderAppAction.CHAT_CUSTOMER)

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
        return ConnectorRuntimeBridge.dispatchActionWithRules(
            action = fallbackAction,
            candidateLabels = rule?.labels.orEmpty(),
            candidateViewIds = rule?.viewIds.orEmpty()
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
