package com.example.connector

import android.app.Notification
import android.app.PendingIntent
import android.util.Log
import java.util.concurrent.ConcurrentHashMap

private const val TAG = "Tier1NotifAction"
private const val ACTION_TTL_MS = 180_000L

data class CachedNotificationAction(
    val label: String,
    val pendingIntent: PendingIntent?,
    val postedAtMs: Long = System.currentTimeMillis()
)

data class Tier1ActionResult(
    val triggered: Boolean,
    val matchedLabel: String? = null,
    val message: String
)

/**
 * Tier 1 Notification Action Helper:
 * Captures actionable `Notification.Action` buttons from monitored delivery apps in
 * [RiderNotificationListenerService] and triggers them directly on explicit rider
 * voice confirmation ("Haan" / "Accept" or "Nahi" / "Decline") without requiring
 * Accessibility UI traversal.
 */
object Tier1NotificationActionHelper {

    private val actionsByPackage = ConcurrentHashMap<String, List<CachedNotificationAction>>()

    private val acceptKeywords = listOf("accept", "confirm", "take", "ok", "haan", "yes", "start")
    private val declineKeywords = listOf("decline", "reject", "skip", "cancel", "deny", "nahi", "pass")

    fun recordNotificationActions(
        packageName: String,
        actions: Array<Notification.Action>?,
        nowMs: Long = System.currentTimeMillis()
    ) {
        if (packageName.isBlank() || actions.isNullOrEmpty()) return
        val cached = actions.mapNotNull { act ->
            val label = act.title?.toString()?.trim().orEmpty()
            if (label.isBlank()) null
            else CachedNotificationAction(
                label = label,
                pendingIntent = act.actionIntent,
                postedAtMs = nowMs
            )
        }
        if (cached.isNotEmpty()) {
            actionsByPackage[packageName] = cached
        }
    }

    internal fun recordTestActions(packageName: String, actions: List<CachedNotificationAction>) {
        actionsByPackage[packageName] = actions
    }

    fun clearForPackage(packageName: String) {
        actionsByPackage.remove(packageName)
    }

    fun clearAll() {
        actionsByPackage.clear()
    }

    fun findMatchingAction(
        packageName: String?,
        action: RiderAppAction,
        nowMs: Long = System.currentTimeMillis()
    ): CachedNotificationAction? {
        val keywords = when (action) {
            RiderAppAction.ACCEPT -> acceptKeywords
            RiderAppAction.DECLINE -> declineKeywords
            RiderAppAction.PICKED_UP -> listOf("picked", "pickup")
            RiderAppAction.DELIVERED -> listOf("deliver", "complete")
            RiderAppAction.CALL_CUSTOMER -> listOf("call", "dial")
            RiderAppAction.CHAT_CUSTOMER -> listOf("chat", "reply", "message")
            RiderAppAction.GO_ONLINE -> listOf("go online", "online", "start duty", "start shift")
            RiderAppAction.GO_OFFLINE -> listOf("go offline", "offline", "stop duty", "end shift")
        }

        val candidates: List<CachedNotificationAction> = if (!packageName.isNullOrBlank()) {
            actionsByPackage[packageName].orEmpty()
        } else {
            actionsByPackage.values.flatten().sortedByDescending { it.postedAtMs }
        }.filter { nowMs - it.postedAtMs <= ACTION_TTL_MS }

        return candidates.firstOrNull { cached ->
            val lower = cached.label.lowercase()
            keywords.any { kw -> lower.contains(kw) }
        }
    }

    fun triggerAction(
        packageName: String?,
        action: RiderAppAction,
        nowMs: Long = System.currentTimeMillis()
    ): Tier1ActionResult {
        val match = findMatchingAction(packageName, action, nowMs)
            ?: return Tier1ActionResult(
                triggered = false,
                message = "No active notification action button found for ${action.displayLabel}."
            )

        val pi = match.pendingIntent
            ?: return Tier1ActionResult(
                triggered = false,
                matchedLabel = match.label,
                message = "Notification button '${match.label}' has no executable PendingIntent."
            )

        return try {
            pi.send()
            if (!packageName.isNullOrBlank()) {
                actionsByPackage.remove(packageName)
            }
            Tier1ActionResult(
                triggered = true,
                matchedLabel = match.label,
                message = "Triggered '${match.label}' directly via notification (Tier 1)."
            )
        } catch (e: PendingIntent.CanceledException) {
            Log.w(TAG, "Notification PendingIntent expired for ${match.label}", e)
            Tier1ActionResult(
                triggered = false,
                matchedLabel = match.label,
                message = "Notification button '${match.label}' expired — falling back to screen control."
            )
        } catch (e: Exception) {
            Log.e(TAG, "Failed to fire Tier 1 notification action '${match.label}'", e)
            Tier1ActionResult(
                triggered = false,
                matchedLabel = match.label,
                message = "Could not fire notification button '${match.label}'."
            )
        }
    }
}
