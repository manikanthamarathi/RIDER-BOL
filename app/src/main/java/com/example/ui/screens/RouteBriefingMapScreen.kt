package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.EditLocationAlt
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LocalGasStation
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Traffic
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.briefing.BriefingTriggerSource
import com.example.briefing.LeavingHomeBriefingEngine
import com.example.briefing.LeavingHomeBriefingSnapshot
import com.example.core.IndianCityFuelTable
import com.example.core.RiderLanguage
import com.example.core.VehicleEconomics
import com.example.data.OrderRecordEntity
import com.example.data.RiderProfileEntity
import com.example.routing.AlternateRouteOption
import com.example.routing.GeoPointData
import com.example.routing.RouteSummary
import com.example.telemetry.BatteryTelemetry
import com.example.telemetry.WeatherSnapshot
import com.example.ui.components.AlternateRoutesCard
import com.example.ui.components.HudSectionHeader
import com.example.ui.components.HudStatusPill
import com.example.ui.components.RiderRouteMapView
import com.example.ui.components.StaggeredHudReveal
import kotlin.math.roundToInt

@Composable
fun RouteBriefingMapScreen(
    profile: RiderProfileEntity,
    activeOrder: OrderRecordEntity?,
    battery: BatteryTelemetry,
    weather: WeatherSnapshot?,
    riderPosition: GeoPointData,
    routeSummary: RouteSummary?,
    isRouteLoading: Boolean,
    lastBriefing: LeavingHomeBriefingSnapshot?,
    onRefreshRoute: () -> Unit,
    onStartDayBriefing: (BriefingTriggerSource) -> Unit,
    onSaveCurrentAsHome: () -> Unit,
    onSaveManualHome: (label: String, lat: Double, lon: Double) -> Unit,
    onSetHomeGeofenceEnabled: (enabled: Boolean, consentAccepted: Boolean) -> Unit,
    onLoadSampleOrder: () -> Unit,
    onLaunchTurnByTurn: () -> Unit,
    alternateRoutes: List<AlternateRouteOption> = emptyList(),
    isAlternateRoutesLoading: Boolean = false,
    onRequestAlternateRoutes: () -> Unit = {},
    onSelectAlternateRoute: (AlternateRouteOption) -> Unit = {}
) {
    val context = LocalContext.current
    val language = RiderLanguage.fromCode(profile.languageCode)
    val homePoint = remember(profile.homeLat, profile.homeLon, profile.homeLabel, profile.cityName) {
        LeavingHomeBriefingEngine.resolveHomePoint(profile)
    }
    val pickupPoint = remember(activeOrder, profile.homeLat, profile.homeLon, profile.cityName) {
        LeavingHomeBriefingEngine.resolveFirstPickupPoint(activeOrder, profile)
    }
    val dropPoint = remember(activeOrder) {
        LeavingHomeBriefingEngine.resolveDropPoint(activeOrder)
    }

    var showEditHomeDialog by remember { mutableStateOf(false) }
    var showGeofenceConsentDialog by remember { mutableStateOf(false) }
    var pendingSaveHomeViaGps by remember { mutableStateOf(false) }

    val bgLocationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            onSetHomeGeofenceEnabled(true, true)
        } else {
            onSetHomeGeofenceEnabled(false, true)
        }
    }

    val fgLocationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val fineGranted = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (pendingSaveHomeViaGps) {
            pendingSaveHomeViaGps = false
            onSaveCurrentAsHome()
            return@rememberLauncherForActivityResult
        }
        if (fineGranted) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_BACKGROUND_LOCATION) != PackageManager.PERMISSION_GRANTED
            ) {
                bgLocationLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
            } else {
                onSetHomeGeofenceEnabled(true, true)
            }
        }
    }

    LaunchedEffect(homePoint.lat, homePoint.lon, activeOrder?.id) {
        onRefreshRoute()
    }

    val rangeKm = VehicleEconomics.calculateRemainingRangeKm(
        tankCapacityUnits = profile.tankCapacityUnits,
        currentFuelPercent = profile.currentFuelPercent,
        mileageKmPerUnit = profile.mileageKmPerUnit
    ).roundToInt()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Header
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Daily Route Briefing",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Say \"I'm leaving\" or tap Start Day · ${language.nativeName}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Spacer(Modifier.width(8.dp))
                FilledTonalButton(
                    onClick = onRefreshRoute,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .heightIn(min = 56.dp)
                        .testTag("refresh_route_button")
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = "Refresh route", modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (isRouteLoading) "…" else "Route")
                }
            }
        }

        // 1. Live Route Map Card (Google Maps Compose if key configured, else OpenStreetMap osmdroid)
        item {
            StaggeredHudReveal(index = 0) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    RiderRouteMapView(
                        homePoint = homePoint,
                        riderPosition = riderPosition,
                        pickupPoint = pickupPoint,
                        dropPoint = dropPoint,
                        routeSummary = routeSummary
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { onStartDayBriefing(BriefingTriggerSource.START_DAY_BUTTON) },
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .weight(1.4f)
                                .height(58.dp)
                                .testTag("start_day_briefing_button")
                        ) {
                            Icon(Icons.Default.VolumeUp, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Start Day Briefing", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        FilledTonalButton(
                            onClick = if (activeOrder != null) onLaunchTurnByTurn else onRefreshRoute,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(58.dp)
                                .testTag("route_action_secondary_button")
                        ) {
                            Icon(
                                imageVector = if (activeOrder != null) Icons.Default.Navigation else Icons.Default.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(if (activeOrder != null) "Navigate" else "Refresh Map", maxLines = 1)
                        }
                    }
                }
            }
        }

        // 1b. Alternate Route Suggestions ("Is there any other route?")
        item {
            StaggeredHudReveal(index = 1) {
                AlternateRoutesCard(
                    routes = alternateRoutes,
                    isLoading = isAlternateRoutesLoading,
                    onRequestAlternateRoutes = onRequestAlternateRoutes,
                    onSelectRouteAndNavigate = onSelectAlternateRoute
                )
            }
        }

        // 2. Spoken Briefing Telemetry Summary Card
        item {
            StaggeredHudReveal(index = 1) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        HudSectionHeader(
                            stepNumber = "1",
                            title = "Leaving Home Readiness",
                            subtitle = "Spoken aloud in ${language.nativeName} when you leave",
                            accent = MaterialTheme.colorScheme.primary
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            BriefingMetricTile(
                                icon = Icons.Default.BatteryChargingFull,
                                label = "Battery",
                                value = "${battery.levelPercent}%",
                                detail = if (battery.isCharging) "Charging" else "On battery",
                                accent = if (battery.isLowBattery) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.weight(1f)
                            )
                            BriefingMetricTile(
                                icon = Icons.Default.Cloud,
                                label = "Open-Meteo",
                                value = if (weather?.isLive == true) "${weather.temperatureC.roundToInt()}°C" else "Offline",
                                detail = weather?.conditionLabel ?: "Tap refresh",
                                accent = MaterialTheme.colorScheme.tertiary,
                                modifier = Modifier.weight(1f)
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            BriefingMetricTile(
                                icon = Icons.Default.LocalGasStation,
                                label = "Fuel Range",
                                value = "$rangeKm km",
                                detail = "${profile.currentFuelPercent}% left",
                                accent = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.weight(1f)
                            )
                            BriefingMetricTile(
                                icon = Icons.Default.Traffic,
                                label = "Route Traffic",
                                value = routeSummary?.trafficLevel ?: "Moderate",
                                detail = "Estimated · ${routeSummary?.estimatedMinutes ?: 15}m",
                                accent = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.weight(1f)
                            )
                        }

                        AnimatedVisibility(visible = lastBriefing != null) {
                            lastBriefing?.let { brief ->
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.4f)),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("last_leaving_home_brief_card")
                                ) {
                                    Column(
                                        modifier = Modifier.padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = "Triggered via ${brief.triggerSource.label}",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.secondary
                                        )
                                        Text(
                                            text = brief.spokenScript,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 3. Saved Home Location & Optional Exit Geofence Card
        item {
            StaggeredHudReveal(index = 2) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        HudSectionHeader(
                            stepNumber = "2",
                            title = "Saved Home & Exit Trigger",
                            subtitle = if (profile.homeLat != 0.0) {
                                "${profile.homeLabel.ifBlank { "Home" }} (${String.format("%.4f", profile.homeLat)}, ${String.format("%.4f", profile.homeLon)})"
                            } else {
                                "Using ${profile.cityName} center until you save Home"
                            },
                            accent = MaterialTheme.colorScheme.secondary
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilledTonalButton(
                                onClick = {
                                    val hasLoc = ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.ACCESS_FINE_LOCATION
                                    ) == PackageManager.PERMISSION_GRANTED ||
                                        ContextCompat.checkSelfPermission(
                                            context,
                                            Manifest.permission.ACCESS_COARSE_LOCATION
                                        ) == PackageManager.PERMISSION_GRANTED
                                    if (hasLoc) {
                                        onSaveCurrentAsHome()
                                    } else {
                                        pendingSaveHomeViaGps = true
                                        fgLocationLauncher.launch(
                                            arrayOf(
                                                Manifest.permission.ACCESS_FINE_LOCATION,
                                                Manifest.permission.ACCESS_COARSE_LOCATION
                                            )
                                        )
                                    }
                                },
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .weight(1.2f)
                                    .heightIn(min = 56.dp)
                                    .testTag("save_current_home_button")
                            ) {
                                Icon(Icons.Default.MyLocation, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Use Current GPS", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            OutlinedButton(
                                onClick = { showEditHomeDialog = true },
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 56.dp)
                                    .testTag("edit_home_button")
                            ) {
                                Icon(Icons.Default.EditLocationAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Edit Home", maxLines = 1)
                            }
                        }

                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            Icons.Default.Home,
                                            contentDescription = null,
                                            tint = if (profile.homeGeofenceEnabled) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Text(
                                            text = "Auto-Brief on Leaving Home",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                    Text(
                                        text = if (profile.homeGeofenceEnabled) {
                                            "Active · 200 m geofence exit triggers today's voice briefing"
                                        } else {
                                            "Optional · Requires explicit background location consent"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                Switch(
                                    checked = profile.homeGeofenceEnabled,
                                    onCheckedChange = { enable ->
                                        if (!enable) {
                                            onSetHomeGeofenceEnabled(false, profile.geofenceConsentAccepted)
                                        } else {
                                            showGeofenceConsentDialog = true
                                        }
                                    },
                                    modifier = Modifier.testTag("home_geofence_switch")
                                )
                            }
                        }
                    }
                }
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }

    if (showEditHomeDialog) {
        EditHomeLocationDialog(
            initialLabel = profile.homeLabel.ifBlank { "${profile.cityName} Home" },
            initialLat = if (profile.homeLat != 0.0) profile.homeLat else IndianCityFuelTable.findByCityName(profile.cityName).lat,
            initialLon = if (profile.homeLon != 0.0) profile.homeLon else IndianCityFuelTable.findByCityName(profile.cityName).lon,
            onDismiss = { showEditHomeDialog = false },
            onSave = { label, lat, lon ->
                onSaveManualHome(label, lat, lon)
                showEditHomeDialog = false
            }
        )
    }

    if (showGeofenceConsentDialog) {
        AlertDialog(
            onDismissRequest = { showGeofenceConsentDialog = false },
            icon = { Icon(Icons.Default.Home, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
            title = { Text("Optional Home Exit Geofence") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Rider Bol can automatically trigger today's Leaving Home voice briefing when you travel 200 m away from your saved Home coordinates.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        text = "This optional feature needs Background Location permission so Android can detect leaving Home even while the screen is off. Your Home coordinates stay only on this device and are never uploaded. You can always use the \"Start Day Briefing\" button or say \"I'm leaving\" without granting background location.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showGeofenceConsentDialog = false
                        val hasFine = ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.ACCESS_FINE_LOCATION
                        ) == PackageManager.PERMISSION_GRANTED
                        val hasBg = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
                            ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.ACCESS_BACKGROUND_LOCATION
                            ) == PackageManager.PERMISSION_GRANTED
                        when {
                            !hasFine -> fgLocationLauncher.launch(
                                arrayOf(
                                    Manifest.permission.ACCESS_FINE_LOCATION,
                                    Manifest.permission.ACCESS_COARSE_LOCATION
                                )
                            )
                            !hasBg && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> {
                                bgLocationLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                            }
                            else -> onSetHomeGeofenceEnabled(true, true)
                        }
                    },
                    modifier = Modifier
                        .heightIn(min = 56.dp)
                        .testTag("geofence_consent_confirm_button")
                ) {
                    Text("I Consent & Enable")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showGeofenceConsentDialog = false },
                    modifier = Modifier.heightIn(min = 56.dp)
                ) {
                    Text("Not Now")
                }
            }
        )
    }
}

@Composable
private fun BriefingMetricTile(
    icon: ImageVector,
    label: String,
    value: String,
    detail: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(16.dp))
                Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = detail,
                style = MaterialTheme.typography.labelSmall,
                color = accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun EditHomeLocationDialog(
    initialLabel: String,
    initialLat: Double,
    initialLon: Double,
    onDismiss: () -> Unit,
    onSave: (label: String, lat: Double, lon: Double) -> Unit
) {
    var label by remember { mutableStateOf(initialLabel) }
    var latText by remember { mutableStateOf(String.format("%.5f", initialLat)) }
    var lonText by remember { mutableStateOf(String.format("%.5f", initialLon)) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Save Home Location") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Stored only on your device for the Leaving Home route briefing.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text("Home Area Name (e.g. Koramangala)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = latText,
                        onValueChange = { latText = it },
                        label = { Text("Latitude") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = lonText,
                        onValueChange = { lonText = it },
                        label = { Text("Longitude") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val lat = latText.toDoubleOrNull() ?: initialLat
                    val lon = lonText.toDoubleOrNull() ?: initialLon
                    onSave(label.trim().ifBlank { "Home" }, lat, lon)
                },
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("Save Home")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
