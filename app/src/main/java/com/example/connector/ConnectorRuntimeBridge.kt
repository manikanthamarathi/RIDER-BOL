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
    ACCEPT(
        listOf(
            "slide to accept", "swipe to accept", "accept order", "accept delivery",
            "accept trip", "accept task", "accept ride", "confirm order", "take order", "accept"
        ),
        "Accept Order"
    ),
    DECLINE(listOf("decline", "reject", "skip", "deny", "pass"), "Decline Order"),
    PICKED_UP(
        listOf("slide to pickup", "swipe to pickup", "picked up", "pickup complete", "order picked", "confirm pickup", "start delivery"),
        "Picked Up"
    ),
    DELIVERED(
        listOf("slide to deliver", "swipe to deliver", "delivered", "complete delivery", "mark delivered", "drop complete"),
        "Delivered"
    ),
    CALL_CUSTOMER(listOf("call customer", "call", "dial"), "Call via App Button"),
    CHAT_CUSTOMER(listOf("chat", "message customer", "message"), "Chat via App Button"),
    GO_ONLINE(
        listOf(
            "slide to go online", "swipe to go online", "go online", "start duty",
            "start shift", "start gig", "resume duty", "turn online", "online"
        ),
        "Go Online"
    ),
    GO_OFFLINE(
        listOf(
            "slide to go offline", "swipe to go offline", "go offline", "end shift",
            "stop duty", "end duty", "offline"
        ),
        "Go Offline"
    )
}

data class ActionDispatchResult(
    val dispatchedViaAccessibility: Boolean,
    val buttonNotFound: Boolean = false,
    val message: String,
    val deferredToDeliveryApp: Boolean = false
)

data class IncomingCustomerChatEvent(
    val packageName: String,
    val appLabel: String,
    val sanitizedMessage: String,
    val timestamp: Long = System.currentTimeMillis()
)

data class PendingDeliveryAppAction(
    val targetPackageName: String?,
    val action: RiderAppAction,
    val candidateLabels: List<String>,
    val candidateViewIds: List<String>,
    val preferSlideGesture: Boolean,
    val expiresAtMillis: Long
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

    private val _liveScreenContext = MutableStateFlow<LiveDeliveryScreenContext?>(null)
    val liveScreenContext: StateFlow<LiveDeliveryScreenContext?> = _liveScreenContext.asStateFlow()

    private val _parsedOrderEvents = MutableSharedFlow<OrderRecordEntity>(extraBufferCapacity = 8)
    val parsedOrderEvents: SharedFlow<OrderRecordEntity> = _parsedOrderEvents.asSharedFlow()

    private val _incomingCustomerChatEvents = MutableSharedFlow<IncomingCustomerChatEvent>(extraBufferCapacity = 8)
    val incomingCustomerChatEvents: SharedFlow<IncomingCustomerChatEvent> = _incomingCustomerChatEvents.asSharedFlow()

    private val _deferredActionResults = MutableSharedFlow<ActionDispatchResult>(extraBufferCapacity = 4)
    val deferredActionResults: SharedFlow<ActionDispatchResult> = _deferredActionResults.asSharedFlow()

    @Volatile
    private var lastDetectedAcceptHint: String? = null

    @Volatile
    private var lastDetectedDeclineHint: String? = null

    @Volatile
    private var lastDetectedGoOnlineHint: String? = null

    @Volatile
    private var lastDetectedGoOfflineHint: String? = null

    @Volatile
    var lastDetectedIsSlideToAccept: Boolean = false
        private set

    @Volatile
    var lastDetectedIsSlideToOnline: Boolean = false
        private set

    @Volatile
    private var pendingDeliveryAction: PendingDeliveryAppAction? = null

    @Volatile
    var accessibilityRuleExecutor: ((RiderAppAction, List<String>, List<String>, Boolean) -> ActionDispatchResult)? = null

    @Volatile
    var accessibilityChatSender: ((String, List<String>, List<String>) -> ActionDispatchResult)? = null

    @Volatile
    var accessibilityChatReader: (() -> String?)? = null

    @Volatile
    var liveScreenReader: (() -> LiveDeliveryScreenContext?)? = null

    fun setInspectorRecording(enabled: Boolean) {
        _isInspectorRecording.value = enabled
    }

    fun updateMonitoredPackages(packages: Set<String>) {
        _monitoredPackages.value = packages.filter { it.isNotBlank() }.toSet()
    }

    fun updateLastSummary(summary: String) {
        _lastAccessibilityEventSummary.value = summary
    }

    fun updateLiveScreenContext(context: LiveDeliveryScreenContext?) {
        _liveScreenContext.value = context
        if (context != null) {
            if (!context.goOnlineButtonLabel.isNullOrBlank()) {
                lastDetectedGoOnlineHint = context.goOnlineButtonLabel
                lastDetectedIsSlideToOnline = context.isOnlineToggleSlide
            }
            if (!context.goOfflineButtonLabel.isNullOrBlank()) {
                lastDetectedGoOfflineHint = context.goOfflineButtonLabel
            }
        }
    }

    /**
     * Triggers an immediate fresh scan of the current foreground delivery app screen if the
     * Accessibility service is connected, falling back to the latest cached screen context.
     */
    fun scanCurrentDeliveryScreenNow(): LiveDeliveryScreenContext? {
        val fresh = runCatching { liveScreenReader?.invoke() }.getOrNull()
        if (fresh != null) {
            updateLiveScreenContext(fresh)
            return fresh
        }
        return _liveScreenContext.value
    }

    fun setActiveDeliveryApp(appLabel: String?, packageName: String? = null) {
        _activeDeliveryAppLabel.value = appLabel
        _activeDeliveryAppPackage.value = if (appLabel.isNullOrBlank()) null else packageName?.takeIf { it.isNotBlank() }
    }

    fun updateDetectedScreenActionHints(
        acceptLabel: String?,
        declineLabel: String?,
        isSlideToAccept: Boolean
    ) {
        if (!acceptLabel.isNullOrBlank()) lastDetectedAcceptHint = acceptLabel
        if (!declineLabel.isNullOrBlank()) lastDetectedDeclineHint = declineLabel
        lastDetectedIsSlideToAccept = isSlideToAccept
    }

    fun latestDetectedActionHint(action: RiderAppAction): String? = when (action) {
        RiderAppAction.ACCEPT -> lastDetectedAcceptHint
        RiderAppAction.DECLINE -> lastDetectedDeclineHint
        RiderAppAction.GO_ONLINE -> lastDetectedGoOnlineHint
        RiderAppAction.GO_OFFLINE -> lastDetectedGoOfflineHint
        else -> null
    }

    fun queuePendingDeliveryAppAction(
        targetPackageName: String?,
        action: RiderAppAction,
        candidateLabels: List<String>,
        candidateViewIds: List<String>,
        preferSlideGesture: Boolean = lastDetectedIsSlideToAccept,
        ttlMillis: Long = 6_500L
    ) {
        pendingDeliveryAction = PendingDeliveryAppAction(
            targetPackageName = targetPackageName,
            action = action,
            candidateLabels = candidateLabels,
            candidateViewIds = candidateViewIds,
            preferSlideGesture = preferSlideGesture,
            expiresAtMillis = System.currentTimeMillis() + ttlMillis
        )
    }

    fun consumePendingActionForPackage(packageName: String): PendingDeliveryAppAction? {
        val pending = pendingDeliveryAction ?: return null
        if (System.currentTimeMillis() > pending.expiresAtMillis) {
            pendingDeliveryAction = null
            return null
        }
        if (!pending.targetPackageName.isNullOrBlank() &&
            !pending.targetPackageName.equals(packageName, ignoreCase = true)
        ) {
            return null
        }
        pendingDeliveryAction = null
        return pending
    }

    fun emitDeferredActionResult(result: ActionDispatchResult) {
        _deferredActionResults.tryEmit(result)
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

        // Tier 2: Safe user-initiated Accessibility UI click / slide-to-accept gesture
        val executor = accessibilityRuleExecutor
        val mergedLabels = buildList {
            latestDetectedActionHint(action)?.let { add(it) }
            addAll(candidateLabels)
            addAll(action.buttonKeywords)
        }.distinct()
        val preferSlide = (action == RiderAppAction.ACCEPT && lastDetectedIsSlideToAccept) ||
            (action == RiderAppAction.GO_ONLINE && lastDetectedIsSlideToOnline) ||
            mergedLabels.firstOrNull()?.let {
                it.contains("slide", ignoreCase = true) || it.contains("swipe", ignoreCase = true)
            } == true

        return if (executor != null) {
            executor.invoke(action, mergedLabels, candidateViewIds, preferSlide)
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
