package com.example.ui.screens

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessibilityNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PrivacyTip
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.example.connector.ConnectorStatusHelper
import com.example.core.InstalledLauncherApp
import com.example.core.RiderAppsCatalog
import com.example.data.InspectorLogEntity
import com.example.data.RiderProfileEntity
import com.example.data.RiderRepository
import com.example.ui.ConnectorPermissionState
import com.example.ui.components.HudSectionHeader
import com.example.ui.components.HudStatusPill
import com.example.ui.components.HudStepTracker
import com.example.ui.components.StaggeredHudReveal
import com.example.ui.theme.JetBrainsMonoFamily
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class SettingsConsentTarget {
    NOTIFICATION_ACCESS,
    ACCESSIBILITY_SERVICE
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ConnectorScreen(
    profile: RiderProfileEntity,
    connectorState: ConnectorPermissionState,
    isRecording: Boolean,
    lastAccessibilitySummary: String,
    inspectorLogs: List<InspectorLogEntity>,
    installedApps: List<InstalledLauncherApp>,
    onLoadInstalledApps: () -> Unit,
    onRefreshPermissions: () -> Unit,
    onAcceptAutomationConsent: () -> Unit,
    onToggleRecording: (Boolean) -> Unit,
    onToggleAppPackage: (String) -> Unit,
    onAddCustomApp: (name: String, packageName: String, category: String) -> Unit,
    onClearLogs: () -> Unit,
    onShareLogs: () -> Unit,
    onExportRulesDraft: () -> Unit
) {
    val context = LocalContext.current
    var showAddAppDialog by remember { mutableStateOf(false) }
    var pendingConsentTarget by remember { mutableStateOf<SettingsConsentTarget?>(null) }
    var logFilter by remember { mutableStateOf("ALL") }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        onRefreshPermissions()
    }

    val selectedPackages = remember(profile.selectedPackagesCsv) {
        RiderRepository.parseSelectedPackages(profile.selectedPackagesCsv)
    }
    val customApps = remember(profile.customAppsSerialized) {
        RiderRepository.parseCustomApps(profile.customAppsSerialized)
    }
    val allApps = remember(customApps) { RiderAppsCatalog.builtInApps + customApps }

    val filteredLogs = remember(inspectorLogs, logFilter) {
        when (logFilter) {
            "NOTIFICATION" -> inspectorLogs.filter { it.sourceType == "NOTIFICATION" }
            "ACCESSIBILITY" -> inspectorLogs.filter { it.sourceType == "ACCESSIBILITY" }
            else -> inspectorLogs
        }
    }
    val timeFormatter = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }

    val step1Done = connectorState.notificationListenerEnabled || connectorState.accessibilityEnabled
    val step2Done = selectedPackages.isNotEmpty()
    val completedSteps = when {
        step1Done && step2Done && inspectorLogs.isNotEmpty() -> 3
        step1Done && step2Done -> 2
        step1Done -> 1
        else -> 0
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Header + 3-Step Visual Progress Tracker
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Connector & Inspector", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                        Text(
                            text = "Only ticked apps are observed — banking & UPI stay untouched.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (isRecording) {
                        Spacer(Modifier.width(8.dp))
                        HudStatusPill(
                            text = "REC",
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.error,
                            pulseDot = true
                        )
                    }
                }

                HudStepTracker(
                    steps = listOf("Access", "Pick Apps", "Record Logs"),
                    currentStepIndex = completedSteps.coerceAtMost(2),
                    completedCount = completedSteps
                )
            }
        }

        // Plain-language Delivery App Reader Consent Gate (shown first until accepted)
        if (!profile.automationConsentAccepted) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                    border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary),
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("automation_consent_card")
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text(
                                text = "Consent Required Before Reading Delivery Apps",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                        Text(
                            text = "• Delivery App Reader needs Android Notification Access and Accessibility Service to read incoming orders aloud and press buttons only inside the delivery apps you tick.\n• All other apps (banking, UPI, SMS, personal chats) are strictly ignored.\n• Important: Delivery platforms (Zomato, Swiggy, Zepto, Swish, Rapido) may restrict automation under their partner terms. You enable this feature at your own choice.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Button(
                            onClick = onAcceptAutomationConsent,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 56.dp)
                                .testTag("accept_automation_consent_button")
                        ) {
                            Text("I Understand & Give Consent")
                        }
                    }
                }
            }
        }

        // Privacy Assurance Strip
        item {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.tertiaryContainer
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.PrivacyTip, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
                    Text(
                        text = "All logs stay on your device. Phone numbers, OTPs, customer names, and addresses are auto-masked before saving, sharing, or exporting.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onTertiaryContainer
                    )
                }
            }
        }

        // Step 1: System Access
        item {
            StaggeredHudReveal(index = 0) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    shape = RoundedCornerShape(20.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        HudSectionHeader(
                            stepNumber = "1",
                            title = "System Access",
                            subtitle = "Plain-language consent shown before opening Android Settings",
                            accent = if (step1Done) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary
                        )

                        PermissionActionRow(
                            icon = Icons.Default.NotificationsActive,
                            title = "Notification Access",
                            subtitle = "Reads order alerts from ticked apps only",
                            enabled = connectorState.notificationListenerEnabled,
                            buttonTag = "open_notification_access_button",
                            onOpenSettings = { pendingConsentTarget = SettingsConsentTarget.NOTIFICATION_ACCESS }
                        )

                        PermissionActionRow(
                            icon = Icons.Default.AccessibilityNew,
                            title = "Accessibility Service",
                            subtitle = lastAccessibilitySummary,
                            enabled = connectorState.accessibilityEnabled,
                            buttonTag = "open_accessibility_settings_button",
                            onOpenSettings = { pendingConsentTarget = SettingsConsentTarget.ACCESSIBILITY_SERVICE }
                        )
                    }
                }
            }
        }

        // Step 2: Monitored Rider Apps
        item {
            StaggeredHudReveal(index = 1) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.animateContentSize(spring(dampingRatio = 0.85f))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        HudSectionHeader(
                            stepNumber = "2",
                            title = "Monitored Rider Apps",
                            subtitle = "Link installed partner apps to record real screens",
                            accent = if (step2Done) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary,
                            trailing = {
                                FilledTonalButton(
                                    onClick = {
                                        onLoadInstalledApps()
                                        showAddAppDialog = true
                                    },
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .heightIn(min = 56.dp)
                                        .testTag("add_custom_app_button")
                                ) {
                                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Add App")
                                }
                            }
                        )

                        allApps.forEach { app ->
                            val hasPackage = app.packageName.isNotBlank()
                            val checked = hasPackage && app.packageName in selectedPackages
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = if (checked) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surface,
                                border = BorderStroke(
                                    1.dp,
                                    if (checked) MaterialTheme.colorScheme.secondary.copy(alpha = 0.5f)
                                    else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                                ),
                                onClick = {
                                    if (hasPackage) onToggleAppPackage(app.packageName)
                                    else {
                                        onLoadInstalledApps()
                                        showAddAppDialog = true
                                    }
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 56.dp)
                                    .testTag("app_toggle_${app.id}")
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Checkbox(
                                            checked = checked,
                                            enabled = hasPackage,
                                            onCheckedChange = { if (hasPackage) onToggleAppPackage(app.packageName) }
                                        )
                                        Column {
                                            Text(
                                                text = app.name,
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = if (hasPackage) app.packageName else app.category,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    HudStatusPill(
                                        text = if (hasPackage) (if (checked) "Watching" else "Linked") else "Needs Log",
                                        containerColor = when {
                                            checked -> MaterialTheme.colorScheme.secondaryContainer
                                            hasPackage -> MaterialTheme.colorScheme.surfaceContainerHighest
                                            else -> MaterialTheme.colorScheme.primaryContainer
                                        },
                                        contentColor = when {
                                            checked -> MaterialTheme.colorScheme.onSecondaryContainer
                                            hasPackage -> MaterialTheme.colorScheme.onSurfaceVariant
                                            else -> MaterialTheme.colorScheme.onPrimaryContainer
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Step 3: Live Inspector Recorder & Rules Draft Export
        item {
            StaggeredHudReveal(index = 2) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    border = BorderStroke(
                        if (isRecording) 1.5.dp else 1.dp,
                        if (isRecording) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outlineVariant
                    ),
                    shape = RoundedCornerShape(20.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        HudSectionHeader(
                            stepNumber = "3",
                            title = "Live Inspector Recorder",
                            subtitle = "${inspectorLogs.size} sanitized events stored on device",
                            accent = if (isRecording) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                            trailing = {
                                Switch(
                                    checked = isRecording,
                                    onCheckedChange = onToggleRecording,
                                    modifier = Modifier.testTag("inspector_recording_switch")
                                )
                            }
                        )

                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("ALL" to "All", "NOTIFICATION" to "Notifications", "ACCESSIBILITY" to "Screens")
                                .forEach { (key, label) ->
                                    FilterChip(
                                        selected = logFilter == key,
                                        onClick = { logFilter = key },
                                        label = { Text(label) },
                                        modifier = Modifier.testTag("inspector_filter_$key")
                                    )
                                }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = onShareLogs,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .weight(1.3f)
                                    .height(56.dp)
                                    .testTag("share_inspector_log_button")
                            ) {
                                Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Share Log")
                            }
                            OutlinedButton(
                                onClick = onClearLogs,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(56.dp)
                                    .testTag("clear_inspector_log_button")
                            ) {
                                Icon(Icons.Default.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Clear")
                            }
                        }

                        FilledTonalButton(
                            onClick = onExportRulesDraft,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(56.dp)
                                .testTag("export_rules_draft_button")
                        ) {
                            Icon(Icons.Default.Code, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Export Adapter Rules Draft (JSON)")
                        }
                    }
                }
            }
        }

        if (filteredLogs.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Default.Terminal, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("No Inspector Events Yet", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text(
                            text = "Complete Steps 1–3 above, then open a real delivery order screen. Sanitized notifications, view trees, and button labels will appear here.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            items(filteredLogs.take(50), key = { it.id }) { log ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "[${log.sourceType}] ${log.appLabel}",
                                style = MaterialTheme.typography.labelLarge,
                                color = if (log.sourceType == "NOTIFICATION") MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary
                            )
                            Text(
                                text = timeFormatter.format(Date(log.timestamp)),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (log.title.isNotBlank()) {
                            Text(text = RiderRepository.sanitizePersonalInfo(log.title), style = MaterialTheme.typography.titleSmall)
                        }
                        if (log.bodyText.isNotBlank()) {
                            Text(
                                text = RiderRepository.sanitizePersonalInfo(log.bodyText),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (log.actionLabels.isNotBlank()) {
                            Text(
                                text = "Buttons: ${RiderRepository.sanitizePersonalInfo(log.actionLabels)}",
                                fontFamily = JetBrainsMonoFamily,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(16.dp)) }
    }

    // Plain-Language Explicit Consent Disclosure before Android Settings
    pendingConsentTarget?.let { target ->
        val isA11y = target == SettingsConsentTarget.ACCESSIBILITY_SERVICE
        AlertDialog(
            onDismissRequest = { pendingConsentTarget = null },
            icon = {
                Icon(
                    imageVector = Icons.Default.Warning,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
            },
            title = {
                Text(if (isA11y) "Accessibility Service Disclosure" else "Notification Access Disclosure")
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = if (isA11y) {
                            "Rider Bol uses Android's Accessibility Service ONLY inside the delivery apps you tick, to read order details aloud and press Accept, Decline, Picked Up, Delivered, Call, or Chat buttons hands-free. Banking, UPI, SMS, and all other apps are strictly ignored."
                        } else {
                            "Rider Bol uses Android's Notification Listener ONLY for the delivery apps you tick, so incoming order notifications can be read aloud hands-free. All other notifications are ignored."
                        },
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        text = "Important Platform Notice: Delivery platforms (such as Zomato, Swiggy, Zepto, Swish, Rapido, Ola, and Uber) may restrict screen-reading or automation in their terms of service. You enable and use this feature entirely at your own discretion, and all logs stay on your device unless you choose to share them.",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingConsentTarget = null
                        onAcceptAutomationConsent()
                        if (isA11y) ConnectorStatusHelper.openAccessibilitySettings(context)
                        else ConnectorStatusHelper.openNotificationListenerSettings(context)
                    },
                    modifier = Modifier
                        .heightIn(min = 56.dp)
                        .testTag("consent_confirm_settings_button")
                ) {
                    Text("I Understand & Open Settings")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingConsentTarget = null },
                    modifier = Modifier.heightIn(min = 56.dp)
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showAddAppDialog) {
        AddCustomOrInstalledAppDialog(
            installedApps = installedApps,
            onDismiss = { showAddAppDialog = false },
            onAdd = { name, pkg, cat ->
                onAddCustomApp(name, pkg, cat)
                showAddAppDialog = false
            }
        )
    }
}

@Composable
private fun PermissionActionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    enabled: Boolean,
    buttonTag: String,
    onOpenSettings: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = if (enabled) Icons.Default.CheckCircle else icon,
                    contentDescription = if (enabled) "Connected" else "Not enabled",
                    tint = if (enabled) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary
                )
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(text = title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        HudStatusPill(
                            text = if (enabled) "ON" else "OFF",
                            containerColor = if (enabled) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                            contentColor = if (enabled) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                            pulseDot = enabled
                        )
                    }
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            FilledTonalButton(
                onClick = onOpenSettings,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .heightIn(min = 56.dp)
                    .testTag(buttonTag)
            ) {
                Text(if (enabled) "Manage" else "Enable")
            }
        }
    }
}

@Composable
private fun AddCustomOrInstalledAppDialog(
    installedApps: List<InstalledLauncherApp>,
    onDismiss: () -> Unit,
    onAdd: (name: String, packageName: String, category: String) -> Unit
) {
    var pickFromInstalled by remember { mutableStateOf(true) }
    var searchQuery by remember { mutableStateOf("") }
    var appName by remember { mutableStateOf("") }
    var packageName by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("Delivery / Mobility") }

    val filteredInstalled = remember(installedApps, searchQuery) {
        if (searchQuery.isBlank()) installedApps.take(25)
        else installedApps.filter {
            it.label.contains(searchQuery, ignoreCase = true) ||
                it.packageName.contains(searchQuery, ignoreCase = true)
        }.take(25)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Rider App") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = pickFromInstalled,
                        onClick = { pickFromInstalled = true },
                        label = { Text("Installed Apps") }
                    )
                    FilterChip(
                        selected = !pickFromInstalled,
                        onClick = { pickFromInstalled = false },
                        label = { Text("Manual Package") }
                    )
                }

                if (pickFromInstalled) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        label = { Text("Filter installed apps") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(210.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (filteredInstalled.isEmpty()) {
                            item {
                                Text(
                                    text = "No matching apps found. Switch to Manual Package to enter any package ID directly.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        } else {
                            items(filteredInstalled, key = { it.packageName }) { app ->
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    onClick = { onAdd(app.label, app.packageName, "Installed Rider App") },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(10.dp)) {
                                        Text(app.label, style = MaterialTheme.typography.titleSmall)
                                        Text(
                                            text = app.packageName,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else {
                    OutlinedTextField(
                        value = appName,
                        onValueChange = { appName = it },
                        label = { Text("App Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = packageName,
                        onValueChange = { packageName = it },
                        label = { Text("Package Name (e.g. com.example.rider)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = category,
                        onValueChange = { category = it },
                        label = { Text("Category") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            if (!pickFromInstalled) {
                Button(
                    onClick = { onAdd(appName, packageName, category) },
                    enabled = appName.isNotBlank() && packageName.contains(".")
                ) {
                    Text("Add App")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}
