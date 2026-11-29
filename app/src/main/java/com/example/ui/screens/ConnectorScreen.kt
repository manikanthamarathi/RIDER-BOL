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
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.AccessibilityNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Layers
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import com.example.ui.components.DeliveryAppIconBadge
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
    ACCESSIBILITY_SERVICE,
    OVERLAY_PERMISSION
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
    onLaunchConnectedApp: (packageName: String, appLabel: String) -> Unit = { _, _ -> },
    onClearLogs: () -> Unit,
    onShareLogs: () -> Unit,
    onExportRulesDraft: () -> Unit,
    onSimulateOrderForRulesTest: () -> Unit = {}
) {
    val context = LocalContext.current
    var showAddAppDialog by remember { mutableStateOf(false) }
    var addDialogInitialQuery by remember { mutableStateOf("") }
    var pendingConsentTarget by remember { mutableStateOf<SettingsConsentTarget?>(null) }
    var logFilter by remember { mutableStateOf("ALL") }

    LaunchedEffect(Unit) {
        onLoadInstalledApps()
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        onRefreshPermissions()
    }

    val selectedPackages = remember(profile.selectedPackagesCsv) {
        RiderRepository.parseSelectedPackages(profile.selectedPackagesCsv)
    }
    val customApps = remember(profile.customAppsSerialized) {
        RiderRepository.parseCustomApps(profile.customAppsSerialized)
    }
    val linkedPackagesLower = remember(customApps, selectedPackages) {
        (customApps.map { it.packageName.lowercase() } + selectedPackages.map { it.lowercase() }).toSet()
    }
    val detectedPartnerApps = remember(installedApps, linkedPackagesLower) {
        val partnerKeywords = listOf(
            "zomato", "swiggy", "zepto", "swish", "rapido", "blinkit",
            "porter", "uber", "ola", "dunzo", "shadowfax", "bigbasket",
            "amazon", "flipkart", "magicpin", "borzo", "lalamove", "delivery", "partner", "driver"
        )
        installedApps.filter { app ->
            app.packageName.lowercase() !in linkedPackagesLower &&
                partnerKeywords.any { kw ->
                    app.label.contains(kw, ignoreCase = true) || app.packageName.contains(kw, ignoreCase = true)
                }
        }.take(10)
    }
    val linkedApps = remember(customApps) {
        (customApps + RiderAppsCatalog.builtInApps).filter { it.packageName.isNotBlank() }
    }
    val unlinkedBuiltInTemplates = remember(linkedApps) {
        val linkedNames = linkedApps.map { it.name.lowercase() }
        RiderAppsCatalog.builtInApps.filter { builtIn ->
            builtIn.packageName.isBlank() &&
                linkedNames.none { it.contains(builtIn.name.lowercase().substringBefore(" ")) }
        }
    }

    val filteredLogs = remember(inspectorLogs, logFilter) {
        when (logFilter) {
            "NOTIFICATION" -> inspectorLogs.filter { it.sourceType == "NOTIFICATION" }
            "ACCESSIBILITY" -> inspectorLogs.filter { it.sourceType == "ACCESSIBILITY" }
            else -> inspectorLogs
        }
    }
    val timeFormatter = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }

    val step1Done = connectorState.notificationListenerEnabled && connectorState.accessibilityEnabled && connectorState.overlayEnabled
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
                        Text("Your Delivery Apps", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                        Text(
                            text = "Pick the apps you deliver with. Banking & personal apps are never touched.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (isRecording) {
                        Spacer(Modifier.width(8.dp))
                        HudStatusPill(
                            text = "LIVE",
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            pulseDot = true
                        )
                    }
                }

                HudStepTracker(
                    steps = listOf("Permissions", "Pick Apps", "Test"),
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
                            title = "Allow Permissions",
                            subtitle = "Needed so Rider Bol can read orders and float above your apps",
                            accent = MaterialTheme.colorScheme.primary
                        )

                        PermissionActionRow(
                            icon = Icons.Default.NotificationsActive,
                            title = "Order Notifications",
                            subtitle = "Reads order alerts from your selected apps only",
                            enabled = connectorState.notificationListenerEnabled,
                            buttonTag = "open_notification_access_button",
                            onOpenSettings = { pendingConsentTarget = SettingsConsentTarget.NOTIFICATION_ACCESS }
                        )

                        PermissionActionRow(
                            icon = Icons.Default.AccessibilityNew,
                            title = "Screen Reader",
                            subtitle = "Reads pickup, drop & pay aloud hands-free",
                            enabled = connectorState.accessibilityEnabled,
                            buttonTag = "open_accessibility_settings_button",
                            onOpenSettings = { pendingConsentTarget = SettingsConsentTarget.ACCESSIBILITY_SERVICE }
                        )

                        PermissionActionRow(
                            icon = Icons.Default.Layers,
                            title = "Floating Bar Over Apps",
                            subtitle = "Shows a clean voice bar above Zomato, Swiggy, Blinkit, Zepto & Rapido",
                            enabled = connectorState.overlayEnabled,
                            buttonTag = "open_overlay_permission_button",
                            onOpenSettings = { pendingConsentTarget = SettingsConsentTarget.OVERLAY_PERMISSION }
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
                    shape = RoundedCornerShape(20.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        HudSectionHeader(
                            stepNumber = "2",
                            title = "Connect Your Delivery Apps",
                            subtitle = "Pick any installed app — Rider Bol floats above it automatically",
                            accent = if (step2Done) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary,
                            trailing = {
                                FilledTonalButton(
                                    onClick = {
                                        onLoadInstalledApps()
                                        addDialogInitialQuery = ""
                                        showAddAppDialog = true
                                    },
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .heightIn(min = 52.dp)
                                        .testTag("add_custom_app_button")
                                ) {
                                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Any App")
                                }
                            }
                        )

                        // Auto-detected partner apps installed on this phone — 1-tap connect
                        if (detectedPartnerApps.isNotEmpty()) {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = "DETECTED ON YOUR PHONE · TAP TO CONNECT",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        detectedPartnerApps.forEach { app ->
                                            FilledTonalButton(
                                                onClick = {
                                                    onAddCustomApp(app.label, app.packageName, "Delivery / Mobility")
                                                },
                                                shape = RoundedCornerShape(12.dp),
                                                modifier = Modifier
                                                    .heightIn(min = 48.dp)
                                                    .testTag("quick_connect_${app.packageName}")
                                            ) {
                                                DeliveryAppIconBadge(
                                                    appName = app.label,
                                                    packageName = app.packageName,
                                                    size = 22.dp
                                                )
                                                Spacer(Modifier.width(6.dp))
                                                Text(app.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Connected Apps with Checkbox + 1-Tap "Open HUD" launcher
                        if (linkedApps.isNotEmpty()) {
                            Text(
                                text = "YOUR CONNECTED APPS (${linkedApps.size})",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.secondary
                            )
                            linkedApps.forEach { app ->
                                val checked = app.packageName in selectedPackages
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = if (checked) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surface,
                                    border = BorderStroke(
                                        1.2.dp,
                                        if (checked) MaterialTheme.colorScheme.secondary.copy(alpha = 0.6f)
                                        else MaterialTheme.colorScheme.outlineVariant
                                    ),
                                    onClick = { onToggleAppPackage(app.packageName) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 60.dp)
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
                                                onCheckedChange = { onToggleAppPackage(app.packageName) }
                                            )
                                            DeliveryAppIconBadge(
                                                appName = app.name,
                                                packageName = app.packageName,
                                                size = 34.dp
                                            )
                                            Spacer(Modifier.width(10.dp))
                                            Column {
                                                Text(
                                                    text = app.name,
                                                    style = MaterialTheme.typography.titleSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = app.packageName,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                        Spacer(Modifier.width(8.dp))
                                        Button(
                                            onClick = { onLaunchConnectedApp(app.packageName, app.name) },
                                            shape = RoundedCornerShape(12.dp),
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                            modifier = Modifier
                                                .heightIn(min = 48.dp)
                                                .testTag("open_hud_${app.id}")
                                        ) {
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                                contentDescription = "Open ${app.name}",
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(Modifier.width(4.dp))
                                            Text("Open", style = MaterialTheme.typography.labelLarge)
                                        }
                                    }
                                }
                            }
                            if (unlinkedBuiltInTemplates.isNotEmpty()) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            }
                        }

                        // Popular platforms quick-link list (pre-filters installed apps on tap)
                        if (unlinkedBuiltInTemplates.isNotEmpty()) {
                            Text(
                                text = "LINK POPULAR PLATFORMS FROM YOUR PHONE",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            unlinkedBuiltInTemplates.forEach { app ->
                                val keyword = app.name.substringBefore(" ").trim()
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.surface,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
                                    onClick = {
                                        onLoadInstalledApps()
                                        addDialogInitialQuery = keyword
                                        showAddAppDialog = true
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 56.dp)
                                        .testTag("app_toggle_${app.id}")
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 14.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Row(
                                            modifier = Modifier.weight(1f),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            DeliveryAppIconBadge(
                                                appName = app.name,
                                                packageName = app.packageName,
                                                size = 32.dp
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
                                                    text = "${app.category} · Tap to pick installed app",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                        Spacer(Modifier.width(8.dp))
                                        HudStatusPill(
                                            text = "Link App",
                                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                    }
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

                        TextButton(
                            onClick = onSimulateOrderForRulesTest,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("connector_verify_voice_flow_button")
                        ) {
                            Text("Run Local Voice Brief & Adapter Self-Test")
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
        val dialogTitle = when (target) {
            SettingsConsentTarget.ACCESSIBILITY_SERVICE -> "Accessibility Service Disclosure"
            SettingsConsentTarget.NOTIFICATION_ACCESS -> "Notification Access Disclosure"
            SettingsConsentTarget.OVERLAY_PERMISSION -> "Floating Bar Over Delivery Apps"
        }
        val dialogBody = when (target) {
            SettingsConsentTarget.ACCESSIBILITY_SERVICE ->
                "Rider Bol uses Android's Accessibility Service ONLY inside the delivery apps you tick, to read order details aloud and press Accept, Decline, Picked Up, Delivered, Call, or Chat buttons hands-free. Banking, UPI, SMS, and all other apps are strictly ignored."
            SettingsConsentTarget.NOTIFICATION_ACCESS ->
                "Rider Bol uses Android's Notification Listener ONLY for the delivery apps you tick, so incoming order notifications can be read aloud hands-free. All other notifications are ignored."
            SettingsConsentTarget.OVERLAY_PERMISSION ->
                "Allowing Display Over Other Apps lets Rider Bol automatically show a sleek hands-free voice bar above your connected delivery apps (Zomato, Swiggy, Zepto, Rapido, etc.) the moment you open them — so you can speak commands or translate customers without switching apps."
        }
        AlertDialog(
            onDismissRequest = { pendingConsentTarget = null },
            icon = {
                Icon(
                    imageVector = Icons.Default.Warning,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
            },
            title = { Text(dialogTitle) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = dialogBody,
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
                        when (target) {
                            SettingsConsentTarget.ACCESSIBILITY_SERVICE ->
                                ConnectorStatusHelper.openAccessibilitySettings(context)
                            SettingsConsentTarget.NOTIFICATION_ACCESS ->
                                ConnectorStatusHelper.openNotificationListenerSettings(context)
                            SettingsConsentTarget.OVERLAY_PERMISSION ->
                                ConnectorStatusHelper.openOverlayPermissionSettings(context)
                        }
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
            initialQuery = addDialogInitialQuery,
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
                            containerColor = if (enabled) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                            contentColor = if (enabled) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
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
    initialQuery: String = "",
    onDismiss: () -> Unit,
    onAdd: (name: String, packageName: String, category: String) -> Unit
) {
    var pickFromInstalled by remember { mutableStateOf(true) }
    var searchQuery by remember(initialQuery) { mutableStateOf(initialQuery) }
    var appName by remember(initialQuery) { mutableStateOf(initialQuery) }
    var packageName by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("Delivery / Mobility") }

    val filteredInstalled = remember(installedApps, searchQuery) {
        if (searchQuery.isBlank()) installedApps.take(40)
        else installedApps.filter {
            it.label.contains(searchQuery, ignoreCase = true) ||
                it.packageName.contains(searchQuery, ignoreCase = true)
        }.take(40)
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
                                    Row(
                                        modifier = Modifier.padding(10.dp),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        DeliveryAppIconBadge(
                                            appName = app.label,
                                            packageName = app.packageName,
                                            size = 32.dp
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = app.label,
                                                style = MaterialTheme.typography.titleSmall,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = app.packageName,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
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
