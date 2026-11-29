package com.example.connector

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import com.example.core.RiderAppsCatalog
import com.example.data.OrderRecordEntity
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

enum class RiderAppAction(val buttonKeywords: List<String>, val displayLabel: String) {
    ACCEPT(listOf("accept", "confirm order", "take order", "slide to accept"), "Accept Order"),
    DECLINE(listOf("decline", "reject", "skip", "deny", "pass"), "Decline Order"),
    PICKED_UP(listOf("picked up", "pickup complete", "order picked", "start delivery"), "Picked Up"),
    DELIVERED(listOf("delivered", "complete delivery", "mark delivered", "drop complete"), "Delivered"),
    CALL_CUSTOMER(listOf("call customer", "call", "dial"), "Call via App Button"),
    CHAT_CUSTOMER(listOf("chat", "message customer", "message"), "Chat via App Button")
}

data class ActionDispatchResult(
    val dispatchedViaAccessibility: Boolean,
    val buttonNotFound: Boolean = false,
    val message: String
)

data class IncomingCustomerChatEvent(
    val packageName: String,
    val appLabel: String,
    val sanitizedMessage: String,
    val timestamp: Long = System.currentTimeMillis()
)

/**
 * Shared runtime state between Compose UI, NotificationListenerService, and AccessibilityService.
 * Strictly scopes all reading and tapping to packages explicitly ticked by the rider.
 */
object ConnectorRuntimeBridge {
    private val _isInspectorRecording = MutableStateFlow(true)
    val isInspectorRecording: StateFlow<Boolean> = _isInspectorRecording.asStateFlow()

    private val _monitoredPackages = MutableStateFlow(RiderAppsCatalog.defaultSelectedPackages)
    val monitoredPackages: StateFlow<Set<String>> = _monitoredPackages.asStateFlow()

    private val _lastAccessibilityEventSummary = MutableStateFlow("Idle — only ticked delivery apps are observed")
    val lastAccessibilityEventSummary: StateFlow<String> = _lastAccessibilityEventSummary.asStateFlow()

    private val _activeDeliveryAppLabel = MutableStateFlow<String?>(null)
    val activeDeliveryAppLabel: StateFlow<String?> = _activeDeliveryAppLabel.asStateFlow()

    private val _activeDeliveryAppPackage = MutableStateFlow<String?>(null)
    val activeDeliveryAppPackage: StateFlow<String?> = _activeDeliveryAppPackage.asStateFlow()

    private val _parsedOrderEvents = MutableSharedFlow<OrderRecordEntity>(extraBufferCapacity = 8)
    val parsedOrderEvents: SharedFlow<OrderRecordEntity> = _parsedOrderEvents.asSharedFlow()

    private val _incomingCustomerChatEvents = MutableSharedFlow<IncomingCustomerChatEvent>(extraBufferCapacity = 8)
    val incomingCustomerChatEvents: SharedFlow<IncomingCustomerChatEvent> = _incomingCustomerChatEvents.asSharedFlow()

    @Volatile
    var accessibilityRuleExecutor: ((RiderAppAction, List<String>, List<String>) -> ActionDispatchResult)? = null

    @Volatile
    var accessibilityChatSender: ((String, List<String>, List<String>) -> ActionDispatchResult)? = null

    @Volatile
    var accessibilityChatReader: (() -> String?)? = null

    fun setInspectorRecording(enabled: Boolean) {
        _isInspectorRecording.value = enabled
    }

    fun updateMonitoredPackages(packages: Set<String>) {
        _monitoredPackages.value = packages.filter { it.isNotBlank() }.toSet()
    }

    fun updateLastSummary(summary: String) {
        _lastAccessibilityEventSummary.value = summary
    }

    fun setActiveDeliveryApp(appLabel: String?, packageName: String? = null) {
        _activeDeliveryAppLabel.value = appLabel
        _activeDeliveryAppPackage.value = if (appLabel.isNullOrBlank()) null else packageName?.takeIf { it.isNotBlank() }
    }

    fun emitParsedOrder(order: OrderRecordEntity) {
        _parsedOrderEvents.tryEmit(order)
    }

    fun emitIncomingCustomerChat(event: IncomingCustomerChatEvent) {
        _incomingCustomerChatEvents.tryEmit(event)
    }

    fun dispatchActionToDeliveryApp(action: RiderAppAction): ActionDispatchResult {
        return dispatchActionWithRules(action, action.buttonKeywords, emptyList())
    }

    fun dispatchActionWithRules(
        action: RiderAppAction,
        candidateLabels: List<String>,
        candidateViewIds: List<String>,
        targetPackageName: String? = null
    ): ActionDispatchResult {
        // Tier 1: Try triggering the delivery notification's own Accept/Decline PendingIntent first
        val tier1 = Tier1NotificationActionHelper.triggerAction(targetPackageName, action)
        if (tier1.triggered) {
            return ActionDispatchResult(
                dispatchedViaAccessibility = true,
                buttonNotFound = false,
                message = tier1.message
            )
        }

        // Tier 2: Safe user-initiated Accessibility UI click fallback
        val executor = accessibilityRuleExecutor
        return if (executor != null) {
            executor.invoke(action, candidateLabels.ifEmpty { action.buttonKeywords }, candidateViewIds)
        } else {
            ActionDispatchResult(
                dispatchedViaAccessibility = false,
                buttonNotFound = true,
                message = "No notification button & Accessibility connector is off — please tap ${action.displayLabel} manually in your delivery app."
            )
        }
    }

    fun dispatchTextAndClick(
        text: String,
        candidateLabels: List<String>,
        candidateViewIds: List<String>
    ): ActionDispatchResult {
        val sender = accessibilityChatSender
        return if (sender != null) {
            sender.invoke(text, candidateLabels, candidateViewIds)
        } else {
            ActionDispatchResult(
                dispatchedViaAccessibility = false,
                buttonNotFound = true,
                message = "Accessibility connector is off — please paste/send \"$text\" in the delivery app chat."
            )
        }
    }

    fun readLatestChatSnippet(): String? = accessibilityChatReader?.invoke()
}

object ConnectorStatusHelper {
    fun isNotificationListenerEnabled(context: Context): Boolean {
        val enabledPackages = NotificationManagerCompat.getEnabledListenerPackages(context)
        return enabledPackages.contains(context.packageName)
    }

    fun isAccessibilityServiceEnabled(context: Context): Boolean {
        val expectedComponent = ComponentName(context, RiderAccessibilityService::class.java)
            .flattenToString()
        val enabledServices = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        return enabledServices.split(':').any { entry ->
            entry.equals(expectedComponent, ignoreCase = true) ||
                entry.contains(RiderAccessibilityService::class.java.simpleName, ignoreCase = true)
        }
    }

    fun openNotificationListenerSettings(context: Context) {
        val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    fun openAccessibilitySettings(context: Context) {
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    fun isOverlayPermissionGranted(context: Context): Boolean {
        return Settings.canDrawOverlays(context)
    }

    fun openOverlayPermissionSettings(context: Context) {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:${context.packageName}")
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}
