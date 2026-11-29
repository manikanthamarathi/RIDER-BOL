package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.RiderAppsCatalog
import com.example.data.RiderProfileEntity
import com.example.data.RiderRepository

/**
 * Clean Blinkit/Zomato-style "Your Delivery Apps" quick launch bar on the Home screen.
 * Tapping any connected app opens it directly with Rider Bol's floating pill bar on top.
 */
@Composable
fun ConnectedAppsSyncBar(
    profile: RiderProfileEntity,
    connectorLive: Boolean,
    onOpenConnectorTab: () -> Unit,
    onLaunchConnectedApp: (packageName: String, appLabel: String) -> Unit = { _, _ -> },
    activeAppPackage: String? = null,
    modifier: Modifier = Modifier
) {
    val selectedPackages = remember(profile.selectedPackagesCsv) {
        RiderRepository.parseSelectedPackages(profile.selectedPackagesCsv)
    }
    val customApps = remember(profile.customAppsSerialized) {
        RiderRepository.parseCustomApps(profile.customAppsSerialized)
    }
    val connectedApps = remember(customApps, selectedPackages) {
        (customApps + RiderAppsCatalog.builtInApps)
            .filter { it.packageName.isNotBlank() && it.packageName in selectedPackages }
            .distinctBy { it.packageName.lowercase() }
    }
    val unlinkedApps = remember(connectedApps) {
        val connectedNames = connectedApps.map { it.name.lowercase() }.toSet()
        RiderAppsCatalog.builtInApps.filter { builtIn ->
            connectedNames.none { it.contains(builtIn.name.lowercase().substringBefore(" ")) }
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("connected_apps_sync_bar"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (connectedApps.isNotEmpty()) {
                    "Your Delivery Apps (${connectedApps.size})"
                } else {
                    "Connect Your Delivery Apps"
                },
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                text = if (connectedApps.isNotEmpty()) {
                    if (connectorLive) "Tap app to open" else "Manage"
                } else {
                    "Add apps"
                },
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // 1. Live Connected Apps first — shows actual app icon + 1-tap opens app with Floating Bar
            connectedApps.forEach { app ->
                val accent = MaterialTheme.colorScheme.primary
                val isSelectedActive = !activeAppPackage.isNullOrBlank() &&
                    activeAppPackage.equals(app.packageName, ignoreCase = true)
                Surface(
                    onClick = { onLaunchConnectedApp(app.packageName, app.name) },
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    border = BorderStroke(
                        width = if (isSelectedActive) 1.8.dp else 1.dp,
                        color = if (isSelectedActive) accent else accent.copy(alpha = 0.45f)
                    ),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("connected_app_launch_${app.id}")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        DeliveryAppIconBadge(
                            appName = app.name,
                            packageName = app.packageName,
                            size = 24.dp
                        )
                        Text(
                            text = app.name,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                            contentDescription = "Open ${app.name}",
                            tint = accent,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
            }

            // 2. Primary "+ Add App" pill
            Surface(
                onClick = onOpenConnectorTab,
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("sync_bar_connect_app_pill")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = "Add delivery app",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "Add App",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            // 3. Popular platform hints with their brand icon
            unlinkedApps.forEach { app ->
                Surface(
                    onClick = onOpenConnectorTab,
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        DeliveryAppIconBadge(
                            appName = app.name,
                            packageName = app.packageName,
                            size = 22.dp
                        )
                        Text(
                            text = app.name,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}
