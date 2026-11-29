package com.example.connector

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import com.example.connector.adapters.AdapterRegistry
import com.example.connector.adapters.RawNotificationData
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

private const val TAG = "RiderNotifListener"

class RiderNotificationListenerService : NotificationListenerService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val adapterRegistry by lazy { AdapterRegistry(applicationContext) }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val notification = sbn?.notification ?: return
        val packageName = sbn.packageName ?: return

        // Strictly ignore notifications from unticked apps (banking, UPI, SMS, etc.).
        val monitored = ConnectorRuntimeBridge.monitoredPackages.value
        if (packageName !in monitored) return

        val extras = notification.extras
        val title = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val bigText = extras?.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()
        val body = if (bigText.length > text.length) bigText else text
        val actionList = notification.actions?.mapNotNull { it.title?.toString() }.orEmpty()
        val actions = actionList.joinToString(" | ")

        if (title.isBlank() && body.isBlank()) return

        // Capture Tier 1 Notification PendingIntents so voice "Haan"/"Nahi" can fire them without Accessibility
        Tier1NotificationActionHelper.recordNotificationActions(packageName, notification.actions)

        serviceScope.launch {
            try {
                val repo = RiderRepository(RiderDatabase.getInstance(applicationContext))
                val profile = repo.ensureDefaultProfile()
                val customApps = RiderRepository.parseCustomApps(profile.customAppsSerialized)
                val appLabel = RiderAppsCatalog.labelForPackage(packageName, customApps)

                if (ConnectorRuntimeBridge.isInspectorRecording.value) {
                    repo.insertInspectorLog(
                        InspectorLogEntity(
                            sourceType = "NOTIFICATION",
                            packageName = packageName,
                            appLabel = appLabel,
                            title = title,
                            bodyText = body,
                            actionLabels = actions,
                            viewHierarchy = "Notification channel: ${notification.channelId.orEmpty()}"
                        )
                    )
                }

                val adapter = adapterRegistry.resolveForPackage(packageName, isSimulatedSample = false)
                val rawNotif = RawNotificationData(
                    packageName = packageName,
                    title = title,
                    body = body,
                    actionLabels = actionList
                )
                val parsedOrder = if (adapter.detectNewOrder(rawNotif)) {
                    val snapshot = RawScreenSnapshot(
                        packageName = packageName,
                        screenClassName = "Notification",
                        visibleTexts = listOf(title, body).filter { it.isNotBlank() },
                        clickableLabels = actionList
                    )
                    adapter.parseOrder(snapshot, profile)
                } else {
                    IndianOfferParser.parseOffer(
                        packageName = packageName,
                        title = title,
                        lines = listOf(title, body).filter { it.isNotBlank() }
                    )?.let { offer ->
                        IndianOfferParser.toOrderRecord(offer, profile, fallbackAppLabel = appLabel)
                    }
                }

                if (parsedOrder != null) {
                    val insertedId = repo.insertOrder(parsedOrder)
                    ConnectorRuntimeBridge.emitParsedOrder(parsedOrder.copy(id = insertedId))
                } else if (looksLikeCustomerChat(title, body, notification.channelId.orEmpty())) {
                    val sanitizedBody = RiderRepository.sanitizePersonalInfo(body.ifBlank { title })
                    if (sanitizedBody.isNotBlank()) {
                        ConnectorRuntimeBridge.emitIncomingCustomerChat(
                            IncomingCustomerChatEvent(
                                packageName = packageName,
                                appLabel = appLabel,
                                sanitizedMessage = sanitizedBody
                            )
                        )
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error handling notification from $packageName", e)
            }
        }
    }

    private fun looksLikeCustomerChat(title: String, body: String, channelId: String): Boolean {
        val combined = "$title $body $channelId".lowercase()
        val chatSignals = listOf(
            "chat", "message", "customer", "reply", "sent you", "instruction",
            "gate", "door", "ring bell", "leave at", "call me", "landmark"
        )
        return chatSignals.any { combined.contains(it) }
    }

    override fun onDestroy() {
        super.onDestroy()
        serviceScope.cancel()
    }
}
