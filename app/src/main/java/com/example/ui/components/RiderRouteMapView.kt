package com.example.ui.components

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.view.MotionEvent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Remove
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
import androidx.compose.runtime.mutableStateOf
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.routing.GeoPointData
import com.example.routing.MapProviderConfig
import com.example.routing.RouteSummary
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.model.BitmapDescriptorFactory
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.LatLngBounds
import com.google.maps.android.compose.GoogleMap
import com.google.maps.android.compose.MapUiSettings
import com.google.maps.android.compose.Marker
import com.google.maps.android.compose.MarkerState
import com.google.maps.android.compose.Polyline
import com.google.maps.android.compose.rememberCameraPositionState
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.tileprovider.tilesource.XYTileSource
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker as OsmMarker
import org.osmdroid.views.overlay.Polyline as OsmPolyline
import java.io.File

private enum class MapTileLayer(val label: String) {
    VOYAGER("Street Map"),
    OSM_STANDARD("OSM Classic"),
    GOOGLE("Google Maps")
}

private val CARTO_VOYAGER_TILE_SOURCE: OnlineTileSourceBase = XYTileSource(
    "CartoVoyager",
    0,
    19,
    256,
    ".png",
    arrayOf(
        "https://a.basemaps.cartocdn.com/rastertiles/voyager/",
        "https://b.basemaps.cartocdn.com/rastertiles/voyager/",
        "https://c.basemaps.cartocdn.com/rastertiles/voyager/",
        "https://d.basemaps.cartocdn.com/rastertiles/voyager/"
    ),
    "© OpenStreetMap contributors © CARTO"
)

/**
 * Reliable, crash-safe dual-engine route map displaying:
 * - Home location pin (Blue)
 * - Rider's current position pin (Orange)
 * - Active order Store / Pickup pin (Green)
 * - Active order Customer Drop pin (Red)
 * - Smooth route polyline with distance, ETA, and explicit "Estimated Traffic" badge
 *
 * Uses **CartoDB Voyager** HTTPS street tiles (via osmdroid, zero storage permissions,
 * immune to tile.openstreetmap.org HTTP 403 User-Agent blocks) by default, with a
 * 1-tap layer switcher to OSM Classic or Google Maps (when a valid `MAPS_API_KEY` +
 * Play Services are present). Properly handles Compose LazyColumn touch events,
 * lifecycle pause/resume, and safe bounding-box auto-fit.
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
    val context = LocalContext.current
    val canUseGoogleMaps = remember(context) {
        MapProviderConfig.hasValidGoogleMapsKey() &&
            runCatching {
                GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context) == ConnectionResult.SUCCESS
            }.getOrDefault(false)
    }

    var activeLayer by remember(canUseGoogleMaps) {
        mutableStateOf(if (canUseGoogleMaps) MapTileLayer.GOOGLE else MapTileLayer.VOYAGER)
    }
    var recenterTrigger by remember { mutableIntStateOf(0) }
    var zoomDeltaTrigger by remember { mutableIntStateOf(0) }
    var lastZoomDirection by remember { mutableIntStateOf(0) }
    val primaryArgb = MaterialTheme.colorScheme.primary.toArgb()

    val focusPoint = pickupPoint?.takeIf { it.isValid }
        ?: riderPosition.takeIf { it.isValid }
        ?: homePoint.takeIf { it.isValid }
        ?: GeoPointData(12.9716, 77.5946, "Bengaluru")

    val allValidPins = remember(homePoint, riderPosition, pickupPoint, dropPoint) {
        listOfNotNull(
            homePoint.takeIf { it.isValid },
            riderPosition.takeIf { it.isValid },
            pickupPoint?.takeIf { it.isValid },
            dropPoint?.takeIf { it.isValid }
        )
    }

    Surface(
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.outlineVariant),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = modifier
            .fillMaxWidth()
            .height(330.dp)
            .testTag("rider_route_map_container")
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(20.dp))
        ) {
            if (activeLayer == MapTileLayer.GOOGLE && canUseGoogleMaps) {
                GoogleMapsRouteCanvas(
                    homePoint = homePoint,
                    riderPosition = riderPosition,
                    pickupPoint = pickupPoint,
                    dropPoint = dropPoint,
                    routeSummary = routeSummary,
                    focusPoint = focusPoint,
                    allPins = allValidPins,
                    recenterTrigger = recenterTrigger,
                    zoomDeltaTrigger = zoomDeltaTrigger,
                    lastZoomDirection = lastZoomDirection,
                    routeColor = MaterialTheme.colorScheme.primary
                )
            } else {
                OsmRouteCanvas(
                    tileLayer = activeLayer,
                    homePoint = homePoint,
                    riderPosition = riderPosition,
                    pickupPoint = pickupPoint,
                    dropPoint = dropPoint,
                    routeSummary = routeSummary,
                    focusPoint = focusPoint,
                    allPins = allValidPins,
                    recenterTrigger = recenterTrigger,
                    zoomDeltaTrigger = zoomDeltaTrigger,
                    lastZoomDirection = lastZoomDirection,
                    routeColorArgb = primaryArgb
                )
            }

            // Top-left Map Engine Switcher + Route Distance/ETA/Traffic Overlay Pills
            Column(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .clickable {
                            activeLayer = when (activeLayer) {
                                MapTileLayer.VOYAGER -> MapTileLayer.OSM_STANDARD
                                MapTileLayer.OSM_STANDARD -> if (canUseGoogleMaps) MapTileLayer.GOOGLE else MapTileLayer.VOYAGER
                                MapTileLayer.GOOGLE -> MapTileLayer.VOYAGER
                            }
                        }
                        .testTag("map_layer_switcher")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Layers,
                            contentDescription = "Switch map layer",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = activeLayer.label,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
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
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(10.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LegendDot("Home", Color(0xFF1A73E8))
                    LegendDot("You", Color(0xFFEA580C))
                    if (pickupPoint?.isValid == true) {
                        LegendDot("Store", Color(0xFF0C831F))
                    }
                    if (dropPoint?.isValid == true) {
                        LegendDot("Drop", Color(0xFFD93025))
                    }
                }
            }

            // Bottom-right Zoom (+ / -) and Recenter controls (glove-friendly)
            Column(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                horizontalAlignment = Alignment.End
            ) {
                SmallFloatingActionButton(
                    onClick = {
                        lastZoomDirection = 1
                        zoomDeltaTrigger++
                    },
                    shape = CircleShape,
                    containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.95f),
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .size(40.dp)
                        .testTag("map_zoom_in_button")
                ) {
                    Icon(Icons.Default.Add, contentDescription = "Zoom in", modifier = Modifier.size(18.dp))
                }
                SmallFloatingActionButton(
                    onClick = {
                        lastZoomDirection = -1
                        zoomDeltaTrigger++
                    },
                    shape = CircleShape,
                    containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.95f),
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .size(40.dp)
                        .testTag("map_zoom_out_button")
                ) {
                    Icon(Icons.Default.Remove, contentDescription = "Zoom out", modifier = Modifier.size(18.dp))
                }
                SmallFloatingActionButton(
                    onClick = { recenterTrigger++ },
                    containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                    contentColor = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.testTag("map_recenter_button")
                ) {
                    Icon(Icons.Default.MyLocation, contentDescription = "Recenter map on active route")
                }
            }
        }
    }
}

@Composable
private fun LegendDot(label: String, dotColor: Color) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            shape = CircleShape,
            color = dotColor,
            modifier = Modifier.size(8.dp)
        ) {}
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface
        )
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
    allPins: List<GeoPointData>,
    recenterTrigger: Int,
    zoomDeltaTrigger: Int,
    lastZoomDirection: Int,
    routeColor: Color
) {
    val cameraPositionState = rememberCameraPositionState {
        position = CameraPosition.fromLatLngZoom(LatLng(focusPoint.lat, focusPoint.lon), 13.5f)
    }

    val routeKey = remember(allPins, routeSummary) {
        val pinPart = allPins.joinToString("|") { "${String.format("%.4f", it.lat)},${String.format("%.4f", it.lon)}" }
        val routeSize = routeSummary?.points?.size ?: 0
        "$pinPart#$routeSize"
    }

    LaunchedEffect(routeKey, recenterTrigger) {
        val allLatLngs = buildList {
            allPins.forEach { add(LatLng(it.lat, it.lon)) }
            routeSummary?.points?.filter { it.isValid }?.forEach { add(LatLng(it.lat, it.lon)) }
        }
        if (allLatLngs.size >= 2) {
            runCatching {
                val boundsBuilder = LatLngBounds.builder()
                allLatLngs.forEach { boundsBuilder.include(it) }
                cameraPositionState.move(CameraUpdateFactory.newLatLngBounds(boundsBuilder.build(), 96))
            }.onFailure {
                cameraPositionState.move(
                    CameraUpdateFactory.newLatLngZoom(LatLng(focusPoint.lat, focusPoint.lon), 13.5f)
                )
            }
        } else if (focusPoint.isValid) {
            cameraPositionState.move(
                CameraUpdateFactory.newLatLngZoom(LatLng(focusPoint.lat, focusPoint.lon), 14.0f)
            )
        }
    }

    LaunchedEffect(zoomDeltaTrigger) {
        if (zoomDeltaTrigger > 0 && lastZoomDirection != 0) {
            val update = if (lastZoomDirection > 0) CameraUpdateFactory.zoomIn() else CameraUpdateFactory.zoomOut()
            runCatching { cameraPositionState.move(update) }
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
                title = pickupPoint.label.ifBlank { "Store / Pickup" },
                snippet = "Order Store Pickup",
                icon = BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_GREEN)
            )
        }
        if (dropPoint != null && dropPoint.isValid) {
            val state = remember(dropPoint.lat, dropPoint.lon) {
                MarkerState(position = LatLng(dropPoint.lat, dropPoint.lon))
            }
            Marker(
                state = state,
                title = dropPoint.label.ifBlank { "Customer Drop" },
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

@SuppressLint("ClickableViewAccessibility")
@Composable
private fun OsmRouteCanvas(
    tileLayer: MapTileLayer,
    homePoint: GeoPointData,
    riderPosition: GeoPointData,
    pickupPoint: GeoPointData?,
    dropPoint: GeoPointData?,
    routeSummary: RouteSummary?,
    focusPoint: GeoPointData,
    allPins: List<GeoPointData>,
    recenterTrigger: Int,
    zoomDeltaTrigger: Int,
    lastZoomDirection: Int,
    routeColorArgb: Int
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    // Properly configure osmdroid cache directories and compliant User-Agent BEFORE creating MapView
    remember(context) {
        ensureOsmConfiguration(context)
        true
    }

    val pinDrawables = remember(context) {
        mapOf(
            "home" to buildPinDrawable(context, AndroidColor.parseColor("#1A73E8"), "H"),
            "rider" to buildPinDrawable(context, AndroidColor.parseColor("#EA580C"), "R"),
            "pickup" to buildPinDrawable(context, AndroidColor.parseColor("#0C831F"), "S"),
            "drop" to buildPinDrawable(context, AndroidColor.parseColor("#D93025"), "D")
        )
    }

    var mapViewRef by remember { mutableStateOf<MapView?>(null) }
    var lastFittedKey by remember { mutableStateOf("") }
    var lastHandledRecenter by remember { mutableIntStateOf(0) }
    var lastHandledZoom by remember { mutableIntStateOf(0) }

    DisposableEffect(lifecycleOwner, mapViewRef) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> mapViewRef?.onResume()
                Lifecycle.Event.ON_PAUSE -> mapViewRef?.onPause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val routeSignature = remember(allPins, routeSummary) {
        val pinSig = allPins.joinToString("|") {
            "${String.format("%.4f", it.lat)},${String.format("%.4f", it.lon)}"
        }
        "$pinSig#${routeSummary?.points?.size ?: 0}"
    }

    AndroidView(
        factory = { ctx ->
            ensureOsmConfiguration(ctx)
            MapView(ctx).apply {
                setTileSource(
                    if (tileLayer == MapTileLayer.OSM_STANDARD) TileSourceFactory.MAPNIK
                    else CARTO_VOYAGER_TILE_SOURCE
                )
                setUseDataConnection(true)
                setMultiTouchControls(true)
                isTilesScaledToDpi = true
                minZoomLevel = 4.0
                maxZoomLevel = 19.0
                zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
                controller.setZoom(14.0)
                if (focusPoint.isValid) {
                    controller.setCenter(GeoPoint(focusPoint.lat, focusPoint.lon))
                }
                // Prevent LazyColumn parent from hijacking vertical map pan gestures
                setOnTouchListener { view, event ->
                    when (event.actionMasked) {
                        MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                            view.parent?.requestDisallowInterceptTouchEvent(true)
                        }
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                            view.parent?.requestDisallowInterceptTouchEvent(false)
                        }
                    }
                    false
                }
                onResume()
                mapViewRef = this
            }
        },
        update = { view ->
            val desiredSource = if (tileLayer == MapTileLayer.OSM_STANDARD) {
                TileSourceFactory.MAPNIK
            } else {
                CARTO_VOYAGER_TILE_SOURCE
            }
            if (view.tileProvider.tileSource.name() != desiredSource.name()) {
                view.setTileSource(desiredSource)
            }

            view.overlays.clear()

            val routeGeoPoints = routeSummary?.points
                ?.filter { it.isValid }
                ?.map { GeoPoint(it.lat, it.lon) }
                .orEmpty()

            if (routeGeoPoints.size >= 2) {
                // White contrast border underneath route line
                val casing = OsmPolyline(view).apply {
                    setPoints(routeGeoPoints)
                    outlinePaint.color = AndroidColor.WHITE
                    outlinePaint.strokeWidth = 14f
                    outlinePaint.strokeCap = Paint.Cap.ROUND
                    outlinePaint.strokeJoin = Paint.Join.ROUND
                }
                val polyline = OsmPolyline(view).apply {
                    setPoints(routeGeoPoints)
                    outlinePaint.color = if (routeColorArgb != 0) routeColorArgb else AndroidColor.parseColor("#0C831F")
                    outlinePaint.strokeWidth = 9f
                    outlinePaint.strokeCap = Paint.Cap.ROUND
                    outlinePaint.strokeJoin = Paint.Join.ROUND
                }
                view.overlays.add(casing)
                view.overlays.add(polyline)
            }

            fun addPin(pt: GeoPointData?, title: String, sub: String, iconKey: String) {
                if (pt == null || !pt.isValid) return
                val marker = OsmMarker(view).apply {
                    position = GeoPoint(pt.lat, pt.lon)
                    setAnchor(OsmMarker.ANCHOR_CENTER, OsmMarker.ANCHOR_BOTTOM)
                    this.title = title
                    this.subDescription = sub
                    pinDrawables[iconKey]?.let { icon = it }
                }
                view.overlays.add(marker)
            }

            addPin(homePoint, homePoint.label.ifBlank { "Home" }, "Saved Home Location", "home")
            addPin(riderPosition, "Your Location", riderPosition.label.ifBlank { "Current GPS" }, "rider")
            addPin(pickupPoint, pickupPoint?.label ?: "Store Pickup", "Pickup / Store Address", "pickup")
            addPin(dropPoint, dropPoint?.label ?: "Customer Drop", "Customer Drop Area", "drop")

            // Zoom +/- buttons
            if (zoomDeltaTrigger != lastHandledZoom) {
                lastHandledZoom = zoomDeltaTrigger
                if (lastZoomDirection > 0) view.controller.zoomIn()
                else if (lastZoomDirection < 0) view.controller.zoomOut()
            }

            // Fit camera only when route/pins change or user taps Recenter (never lock panning!)
            val needsRecenter = recenterTrigger != lastHandledRecenter
            val needsInitialOrRouteFit = routeSignature != lastFittedKey
            if (needsRecenter || needsInitialOrRouteFit) {
                lastHandledRecenter = recenterTrigger
                lastFittedKey = routeSignature

                val fitPoints = buildList {
                    if (routeGeoPoints.isNotEmpty()) {
                        addAll(routeGeoPoints)
                    } else {
                        allPins.forEach { add(GeoPoint(it.lat, it.lon)) }
                    }
                }
                fitOsmCameraSafely(
                    mapView = view,
                    points = fitPoints,
                    fallbackFocus = focusPoint,
                    animate = needsRecenter
                )
            }

            view.invalidate()
        },
        onRelease = { view ->
            if (mapViewRef === view) mapViewRef = null
            view.onPause()
            view.onDetach()
        },
        modifier = Modifier.fillMaxSize()
    )
}

private fun ensureOsmConfiguration(context: Context) {
    val cfg = Configuration.getInstance()
    val baseDir = File(context.cacheDir, "osmdroid").apply { mkdirs() }
    val tileDir = File(baseDir, "tiles").apply { mkdirs() }
    cfg.osmdroidBasePath = baseDir
    cfg.osmdroidTileCache = tileDir
    // Compliant non-generic User-Agent prevents HTTP 403 tile rejections
    cfg.userAgentValue = "RiderBolAndroid/1.0 (https://riderbol.app)"
    cfg.tileDownloadThreads = 4
    cfg.tileFileSystemCacheMaxBytes = 48L * 1024L * 1024L
}

private fun fitOsmCameraSafely(
    mapView: MapView,
    points: List<GeoPoint>,
    fallbackFocus: GeoPointData,
    animate: Boolean
) {
    val distinct = points.distinctBy { "${String.format("%.4f", it.latitude)},${String.format("%.4f", it.longitude)}" }
    val applyFit = {
        if (distinct.size >= 2) {
            runCatching {
                val box = BoundingBox.fromGeoPointsSafe(distinct)
                val latSpan = (box.latNorth - box.latSouth).coerceAtLeast(0.004)
                val lonSpan = (box.lonEast - box.lonWest).coerceAtLeast(0.004)
                val padded = BoundingBox(
                    (box.latNorth + latSpan * 0.22).coerceAtMost(85.0),
                    (box.lonEast + lonSpan * 0.22).coerceAtMost(180.0),
                    (box.latSouth - latSpan * 0.22).coerceAtLeast(-85.0),
                    (box.lonWest - lonSpan * 0.22).coerceAtLeast(-180.0)
                )
                mapView.zoomToBoundingBox(padded, animate, 64)
            }.onFailure {
                val center = GeoPoint(fallbackFocus.lat, fallbackFocus.lon)
                if (animate) mapView.controller.animateTo(center, 14.2, 450L)
                else {
                    mapView.controller.setZoom(14.2)
                    mapView.controller.setCenter(center)
                }
            }
        } else if (fallbackFocus.isValid) {
            val center = GeoPoint(fallbackFocus.lat, fallbackFocus.lon)
            if (animate) mapView.controller.animateTo(center, 14.5, 450L)
            else {
                mapView.controller.setZoom(14.5)
                mapView.controller.setCenter(center)
            }
        }
    }

    if (mapView.width > 0 && mapView.height > 0) {
        applyFit()
    } else {
        mapView.addOnFirstLayoutListener { _, _, _, _, _ ->
            mapView.post { applyFit() }
        }
    }
}

private fun buildPinDrawable(context: Context, fillColor: Int, badgeLetter: String): Drawable {
    val density = context.resources.displayMetrics.density
    val widthPx = (32 * density).toInt().coerceAtLeast(32)
    val heightPx = (42 * density).toInt().coerceAtLeast(42)
    val bitmap = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)

    val cx = widthPx / 2f
    val cy = widthPx / 2f
    val radius = widthPx * 0.42f

    // Pin teardrop tail
    val pinPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = fillColor
        style = Paint.Style.FILL
    }
    val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = AndroidColor.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 2.4f * density
    }

    val tailPath = Path().apply {
        moveTo(cx - radius * 0.72f, cy + radius * 0.45f)
        lineTo(cx, heightPx - 2f * density)
        lineTo(cx + radius * 0.72f, cy + radius * 0.45f)
        close()
    }
    canvas.drawPath(tailPath, pinPaint)
    canvas.drawCircle(cx, cy, radius, pinPaint)
    canvas.drawCircle(cx, cy, radius - density * 1.1f, strokePaint)

    val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = AndroidColor.WHITE
        textSize = 12f * density
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }
    val baseline = cy - (textPaint.descent() + textPaint.ascent()) / 2f
    canvas.drawText(badgeLetter, cx, baseline, textPaint)

    return BitmapDrawable(context.resources, bitmap)
}
