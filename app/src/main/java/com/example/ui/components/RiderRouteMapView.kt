package com.example.ui.components

import android.graphics.Color as AndroidColor
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.routing.GeoPointData
import com.example.routing.MapProviderConfig
import com.example.routing.RouteSummary
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.model.BitmapDescriptorFactory
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.maps.android.compose.GoogleMap
import com.google.maps.android.compose.MapUiSettings
import com.google.maps.android.compose.Marker
import com.google.maps.android.compose.MarkerState
import com.google.maps.android.compose.Polyline
import com.google.maps.android.compose.rememberCameraPositionState
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker as OsmMarker
import org.osmdroid.views.overlay.Polyline as OsmPolyline
import java.io.File

/**
 * Dual-engine route map displaying:
 * - Home location pin
 * - Rider's current position pin
 * - Active order Pickup & Drop pins
 * - Route polyline with distance, ETA, and explicit "Estimated Traffic" badge
 *
 * Uses **Google Maps Compose** when a valid `MAPS_API_KEY` is configured via AI Studio Secrets.
 * Automatically falls back to **OpenStreetMap (osmdroid)** when no Google Maps key is supplied,
 * requiring zero storage permissions (caches tiles under `context.cacheDir`).
 */
@Composable
fun RiderRouteMapView(
    homePoint: GeoPointData,
    riderPosition: GeoPointData,
    pickupPoint: GeoPointData?,
    dropPoint: GeoPointData?,
    routeSummary: RouteSummary?,
    modifier: Modifier = Modifier
) {
    val useGoogleMaps = remember { MapProviderConfig.hasValidGoogleMapsKey() }
    var recenterTrigger by remember { mutableIntStateOf(0) }
    val primaryArgb = MaterialTheme.colorScheme.primary.toArgb()

    val focusPoint = pickupPoint?.takeIf { it.isValid }
        ?: riderPosition.takeIf { it.isValid }
        ?: homePoint

    Surface(
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.outlineVariant),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = modifier
            .fillMaxWidth()
            .height(310.dp)
            .testTag("rider_route_map_container")
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(20.dp))
        ) {
            if (useGoogleMaps) {
                GoogleMapsRouteCanvas(
                    homePoint = homePoint,
                    riderPosition = riderPosition,
                    pickupPoint = pickupPoint,
                    dropPoint = dropPoint,
                    routeSummary = routeSummary,
                    focusPoint = focusPoint,
                    recenterTrigger = recenterTrigger,
                    routeColor = MaterialTheme.colorScheme.primary
                )
            } else {
                OsmRouteCanvas(
                    homePoint = homePoint,
                    riderPosition = riderPosition,
                    pickupPoint = pickupPoint,
                    dropPoint = dropPoint,
                    routeSummary = routeSummary,
                    focusPoint = focusPoint,
                    recenterTrigger = recenterTrigger,
                    routeColorArgb = primaryArgb
                )
            }

            // Top-left Map Engine + Traffic Estimation Overlay Pills
            Column(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                HudStatusPill(
                    text = if (useGoogleMaps) "Google Maps" else "OpenStreetMap (Free Fallback)",
                    containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                    contentColor = MaterialTheme.colorScheme.onSurface
                )
                routeSummary?.let { summary ->
                    HudStatusPill(
                        text = "${String.format("%.1f", summary.distanceKm)} km · ${summary.estimatedMinutes} min · ${summary.trafficDisplayLabel}",
                        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.94f),
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }

            // Bottom-left Pin Legend Strip
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(10.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("🏠 Home", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                    Text("🏍️ You", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                    if (pickupPoint != null) {
                        Text("📦 Pickup", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                    }
                    if (dropPoint != null) {
                        Text("🏁 Drop", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            // Bottom-right Recenter Map FAB
            SmallFloatingActionButton(
                onClick = { recenterTrigger++ },
                containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.95f),
                contentColor = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(10.dp)
                    .testTag("map_recenter_button")
            ) {
                Icon(Icons.Default.MyLocation, contentDescription = "Recenter map on active route")
            }
        }
    }
}

@Composable
private fun GoogleMapsRouteCanvas(
    homePoint: GeoPointData,
    riderPosition: GeoPointData,
    pickupPoint: GeoPointData?,
    dropPoint: GeoPointData?,
    routeSummary: RouteSummary?,
    focusPoint: GeoPointData,
    recenterTrigger: Int,
    routeColor: Color
) {
    val cameraPositionState = rememberCameraPositionState {
        position = CameraPosition.fromLatLngZoom(LatLng(focusPoint.lat, focusPoint.lon), 13.2f)
    }

    LaunchedEffect(focusPoint.lat, focusPoint.lon, recenterTrigger) {
        if (focusPoint.isValid) {
            cameraPositionState.move(
                CameraUpdateFactory.newLatLngZoom(LatLng(focusPoint.lat, focusPoint.lon), 13.2f)
            )
        }
    }

    GoogleMap(
        modifier = Modifier.fillMaxSize(),
        cameraPositionState = cameraPositionState,
        uiSettings = MapUiSettings(
            zoomControlsEnabled = false,
            myLocationButtonEnabled = false,
            compassEnabled = true
        )
    ) {
        if (homePoint.isValid) {
            val state = remember(homePoint.lat, homePoint.lon) {
                MarkerState(position = LatLng(homePoint.lat, homePoint.lon))
            }
            Marker(
                state = state,
                title = homePoint.label.ifBlank { "Home" },
                snippet = "Saved Home Location",
                icon = BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_AZURE)
            )
        }
        if (riderPosition.isValid) {
            val state = remember(riderPosition.lat, riderPosition.lon) {
                MarkerState(position = LatLng(riderPosition.lat, riderPosition.lon))
            }
            Marker(
                state = state,
                title = "Rider Position",
                snippet = riderPosition.label.ifBlank { "Current location" },
                icon = BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_ORANGE)
            )
        }
        if (pickupPoint != null && pickupPoint.isValid) {
            val state = remember(pickupPoint.lat, pickupPoint.lon) {
                MarkerState(position = LatLng(pickupPoint.lat, pickupPoint.lon))
            }
            Marker(
                state = state,
                title = pickupPoint.label.ifBlank { "Pickup" },
                snippet = "Order Pickup Point",
                icon = BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_GREEN)
            )
        }
        if (dropPoint != null && dropPoint.isValid) {
            val state = remember(dropPoint.lat, dropPoint.lon) {
                MarkerState(position = LatLng(dropPoint.lat, dropPoint.lon))
            }
            Marker(
                state = state,
                title = dropPoint.label.ifBlank { "Drop" },
                snippet = "Order Drop Area",
                icon = BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_RED)
            )
        }

        val polylinePoints = routeSummary?.points
            ?.filter { it.isValid }
            ?.map { LatLng(it.lat, it.lon) }
            .orEmpty()

        if (polylinePoints.size >= 2) {
            Polyline(
                points = polylinePoints,
                color = routeColor,
                width = 12f
            )
        }
    }
}

@Composable
private fun OsmRouteCanvas(
    homePoint: GeoPointData,
    riderPosition: GeoPointData,
    pickupPoint: GeoPointData?,
    dropPoint: GeoPointData?,
    routeSummary: RouteSummary?,
    focusPoint: GeoPointData,
    recenterTrigger: Int,
    routeColorArgb: Int
) {
    val context = LocalContext.current

    remember(context) {
        val cfg = Configuration.getInstance()
        cfg.userAgentValue = context.packageName
        cfg.osmdroidBasePath = File(context.cacheDir, "osmdroid")
        cfg.osmdroidTileCache = File(context.cacheDir, "osmdroid/tiles")
        true
    }

    val mapView = remember {
        MapView(context).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            controller.setZoom(13.2)
            controller.setCenter(GeoPoint(focusPoint.lat, focusPoint.lon))
        }
    }

    DisposableEffect(mapView) {
        mapView.onResume()
        onDispose {
            mapView.onPause()
            mapView.onDetach()
        }
    }

    AndroidView(
        factory = { mapView },
        update = { view ->
            view.overlays.clear()

            // Route polyline
            val routeGeoPoints = routeSummary?.points
                ?.filter { it.isValid }
                ?.map { GeoPoint(it.lat, it.lon) }
                .orEmpty()

            if (routeGeoPoints.size >= 2) {
                val polyline = OsmPolyline(view).apply {
                    setPoints(routeGeoPoints)
                    outlinePaint.color = if (routeColorArgb != 0) routeColorArgb else AndroidColor.parseColor("#FF7A1A")
                    outlinePaint.strokeWidth = 10f
                }
                view.overlays.add(polyline)
            }

            fun addPin(pt: GeoPointData?, title: String, sub: String) {
                if (pt == null || !pt.isValid) return
                val marker = OsmMarker(view).apply {
                    position = GeoPoint(pt.lat, pt.lon)
                    setAnchor(OsmMarker.ANCHOR_CENTER, OsmMarker.ANCHOR_BOTTOM)
                    this.title = title
                    this.subDescription = sub
                }
                view.overlays.add(marker)
            }

            addPin(homePoint, "🏠 ${homePoint.label.ifBlank { "Home" }}", "Saved Home location")
            addPin(riderPosition, "🏍️ Current Position", riderPosition.label)
            addPin(pickupPoint, "📦 ${pickupPoint?.label ?: "Pickup"}", "Active Pickup")
            addPin(dropPoint, "🏁 ${dropPoint?.label ?: "Drop"}", "Active Drop Area")

            if (focusPoint.isValid) {
                view.controller.setCenter(GeoPoint(focusPoint.lat, focusPoint.lon))
            }
            if (recenterTrigger > 0 && focusPoint.isValid) {
                view.controller.animateTo(GeoPoint(focusPoint.lat, focusPoint.lon))
            }
            view.invalidate()
        },
        modifier = Modifier.fillMaxSize()
    )
}
