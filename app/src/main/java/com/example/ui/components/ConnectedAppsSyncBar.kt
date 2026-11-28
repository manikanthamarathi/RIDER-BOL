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
 * Zomato/Blinkit-grade Connected Delivery Apps Sync Bar showing live telemetry status
 * for the rider's monitored delivery & cab platforms right at the top of the Ride HUD.
 */
@Composable
fun ConnectedAppsSyncBar(
    profile: RiderProfileEntity,
    connectorLive: Boolean,
    onOpenConnectorTab: () -> Unit,
    modifier: Modifier = Modifier
) {
    val selectedPackages = remember(profile.selectedPackagesCsv) {
        RiderRepository.parseSelectedPackages(profile.selectedPackagesCsv)
    }
    val customApps = remember(profile.customAppsSerialized) {
        RiderRepository.parseCustomApps(profile.customAppsSerialized)
    }
    val allApps = remember(customApps) {
        RiderAppsCatalog.builtInApps + customApps
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("connected_apps_sync_bar"),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "CONNECTED DELIVERY APPS SYNC",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = if (connectorLive) "LIVE SYNC" else "TAP TO CONNECT",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = if (connectorLive) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            allApps.forEach { app ->
                val isTicked = app.packageName.isNotBlank() && app.packageName in selectedPackages
                val isLive = isTicked && connectorLive
                val badgeAccent = when {
                    isLive -> MaterialTheme.colorScheme.secondary
                    isTicked -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.outline
                }
                Surface(
                    onClick = onOpenConnectorTab,
                    shape = RoundedCornerShape(50),
                    color = if (isTicked) badgeAccent.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(
                        width = if (isTicked) 1.2.dp else 1.dp,
                        color = badgeAccent.copy(alpha = if (isTicked) 0.65f else 0.35f)
                    ),
                    modifier = Modifier.heightIn(min = 38.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(badgeAccent)
                        )
                        Text(
                            text = app.name,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (isTicked) FontWeight.Bold else FontWeight.Medium,
                            color = if (isTicked) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}
