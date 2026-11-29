package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsBike
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ElectricRickshaw
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.LocalGasStation
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.TwoWheeler
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.core.FuelType
import com.example.core.IndianCityFuelTable
import com.example.core.RiderLanguage
import com.example.core.VehicleMode
import com.example.data.RiderProfileEntity
import com.example.ui.components.HudSectionHeader
import com.example.ui.components.HudStatusPill
import com.example.ui.components.StaggeredHudReveal

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProfileScreen(
    profile: RiderProfileEntity,
    cityDetectionNote: String,
    missingTtsLanguage: RiderLanguage?,
    onSaveProfile: (RiderProfileEntity) -> Unit,
    onAutoDetectCity: () -> Unit,
    onPreviewLanguage: (RiderLanguage) -> Unit,
    onInstallTtsVoice: () -> Unit,
    onToggleTheme: () -> Unit,
    onReplayIntro: () -> Unit,
    onSignOut: () -> Unit
) {
    val context = LocalContext.current

    var name by remember(profile.updatedAt) { mutableStateOf(profile.name) }
    var assistantName by remember(profile.updatedAt) { mutableStateOf(profile.assistantName.ifBlank { "Rider Bol" }) }
    var wakeWordEnabled by remember(profile.updatedAt) { mutableStateOf(profile.wakeWordEnabled) }
    var selectedLang by remember(profile.updatedAt) { mutableStateOf(RiderLanguage.fromCode(profile.languageCode)) }
    var vehicleMode by remember(profile.updatedAt) { mutableStateOf(VehicleMode.fromName(profile.vehicleMode)) }
    var fuelType by remember(profile.updatedAt) { mutableStateOf(vehicleMode.coerceFuel(FuelType.fromName(profile.fuelType))) }
    var mileageText by remember(profile.updatedAt) { mutableStateOf(profile.mileageKmPerUnit.toString()) }
    var tankText by remember(profile.updatedAt) { mutableStateOf(profile.tankCapacityUnits.toString()) }
    var cityName by remember(profile.updatedAt) { mutableStateOf(profile.cityName) }
    var fuelPriceText by remember(profile.updatedAt) { mutableStateOf(String.format("%.2f", profile.fuelPricePerUnit)) }
    var autoAcceptEnabled by remember(profile.updatedAt) { mutableStateOf(profile.autoAcceptEnabled) }
    var minNetPayText by remember(profile.updatedAt) { mutableStateOf(profile.autoAcceptMinNetPayInr.toInt().toString()) }
    var maxKmText by remember(profile.updatedAt) { mutableStateOf(profile.autoAcceptMaxKm.toString()) }
    var sosName by remember(profile.updatedAt) { mutableStateOf(profile.sosContactName) }
    var sosPhone by remember(profile.updatedAt) { mutableStateOf(profile.sosContactPhone) }
    var validationError by remember { mutableStateOf<String?>(null) }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) onAutoDetectCity()
    }

    fun requestCityAutoDetect() {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) onAutoDetectCity() else locationPermissionLauncher.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Rider Identity & Theme Summary Hero Card
        item {
            StaggeredHudReveal(index = 0) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
                    shape = RoundedCornerShape(22.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(52.dp)
                                    .clip(CircleShape)
                                    .background(
                                        Brush.linearGradient(
                                            listOf(
                                                MaterialTheme.colorScheme.primary,
                                                MaterialTheme.colorScheme.secondary
                                            )
                                        )
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = name.trim().firstOrNull()?.uppercase() ?: "R",
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White
                                )
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(
                                    text = name.ifBlank { "Rider Profile" },
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${vehicleMode.label} · ${fuelType.label} · $cityName",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "Saved privately on this phone",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        FilledTonalButton(
                            onClick = onToggleTheme,
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp),
                            modifier = Modifier
                                .heightIn(min = 56.dp)
                                .testTag("toggle_theme_button")
                        ) {
                            Icon(
                                imageVector = if (profile.darkThemeEnabled) Icons.Default.LightMode else Icons.Default.DarkMode,
                                contentDescription = if (profile.darkThemeEnabled) "Switch to light theme" else "Switch to dark theme",
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(if (profile.darkThemeEnabled) "Light" else "Dark", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
        }

        // Section 1: Rider Identity & 12 Languages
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
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        HudSectionHeader(
                            stepNumber = "1",
                            title = "Name, Wake Word & Language",
                            subtitle = "Say \"${assistantName.ifBlank { "Rider Bol" }}\" hands-free · 12 languages",
                            trailing = {
                                IconButton(
                                    onClick = { onPreviewLanguage(selectedLang) },
                                    modifier = Modifier
                                        .sizeIn(minWidth = 56.dp, minHeight = 56.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primaryContainer)
                                        .testTag("profile_preview_voice_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                                        contentDescription = "Test spoken greeting in ${selectedLang.englishName}",
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedTextField(
                                value = assistantName,
                                onValueChange = { assistantName = it.take(18) },
                                label = { Text("Assistant Wake Name") },
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("profile_assistant_name_input")
                            )
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("Wake Word", style = MaterialTheme.typography.labelSmall)
                                Switch(
                                    checked = wakeWordEnabled,
                                    onCheckedChange = { wakeWordEnabled = it },
                                    modifier = Modifier.testTag("profile_wake_word_switch")
                                )
                            }
                        }

                        OutlinedTextField(
                            value = name,
                            onValueChange = {
                                name = it
                                validationError = null
                            },
                            label = { Text("Rider Name (required)") },
                            leadingIcon = { Icon(Icons.Default.Person, contentDescription = null) },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            isError = validationError?.contains("Name", ignoreCase = true) == true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("profile_name_input")
                        )

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            RiderLanguage.entries.forEach { lang ->
                                FilterChip(
                                    selected = lang == selectedLang,
                                    onClick = {
                                        selectedLang = lang
                                        onPreviewLanguage(lang)
                                    },
                                    label = { Text("${lang.nativeName} (${lang.englishName.substringBefore(" ")})") },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = MaterialTheme.colorScheme.primary,
                                        selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                                    ),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("profile_lang_${lang.code}")
                                )
                            }
                        }

                        AnimatedVisibility(
                            visible = missingTtsLanguage != null,
                            enter = fadeIn() + expandVertically(),
                            exit = fadeOut() + shrinkVertically()
                        ) {
                            missingTtsLanguage?.let { missing ->
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = "${missing.englishName} voice pack is not installed yet. Spoken preview was skipped.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                        FilledTonalButton(
                                            onClick = onInstallTtsVoice,
                                            shape = RoundedCornerShape(12.dp),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .heightIn(min = 56.dp)
                                                .testTag("profile_install_tts_button")
                                        ) {
                                            Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("Install ${missing.englishName} Voice Data")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Section 2: Vehicle Mode & Allowed Fuels Rules
        item {
            StaggeredHudReveal(index = 2) {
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
                            stepNumber = "2",
                            title = "Vehicle & Fuel Rules",
                            subtitle = "Automatically filters valid fuels & mileage bounds"
                        )

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            VehicleMode.entries.forEach { mode ->
                                val icon = when (mode) {
                                    VehicleMode.BIKE, VehicleMode.SCOOTER -> Icons.Default.TwoWheeler
                                    VehicleMode.AUTO -> Icons.Default.ElectricRickshaw
                                    VehicleMode.CAR -> Icons.Default.DirectionsCar
                                    VehicleMode.CYCLE -> Icons.AutoMirrored.Filled.DirectionsBike
                                }
                                FilterChip(
                                    selected = mode == vehicleMode,
                                    onClick = {
                                        vehicleMode = mode
                                        val nextFuel = mode.coerceFuel(fuelType)
                                        fuelType = nextFuel
                                        mileageText = mode.defaultMileageFor(nextFuel).toString()
                                        tankText = mode.defaultTankFor(nextFuel).toString()
                                        val cityRate = IndianCityFuelTable.findByCityName(cityName).priceFor(nextFuel)
                                        fuelPriceText = String.format("%.2f", cityRate)
                                        validationError = null
                                    },
                                    leadingIcon = { Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                    label = { Text(mode.label) },
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("vehicle_mode_${mode.name.lowercase()}")
                                )
                            }
                        }

                        Text(
                            text = "ALLOWED FUELS FOR ${vehicleMode.label.uppercase()}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = FontWeight.Bold
                        )

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            vehicleMode.allowedFuels.forEach { fuel ->
                                FilterChip(
                                    selected = fuel == fuelType,
                                    onClick = {
                                        fuelType = fuel
                                        mileageText = vehicleMode.defaultMileageFor(fuel).toString()
                                        tankText = vehicleMode.defaultTankFor(fuel).toString()
                                        val cityRate = IndianCityFuelTable.findByCityName(cityName).priceFor(fuel)
                                        fuelPriceText = String.format("%.2f", cityRate)
                                        validationError = null
                                    },
                                    leadingIcon = { Icon(Icons.Default.LocalGasStation, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                    label = { Text(fuel.label) },
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("fuel_type_${fuel.name.lowercase()}")
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedTextField(
                                value = mileageText,
                                onValueChange = {
                                    mileageText = it
                                    validationError = null
                                },
                                label = { Text("Mileage (${fuelType.mileageUnit})") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("mileage_input")
                            )
                            OutlinedTextField(
                                value = tankText,
                                onValueChange = {
                                    tankText = it
                                    validationError = null
                                },
                                label = { Text("Tank (${fuelType.unitLabel})") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("tank_input")
                            )
                        }

                        Text(
                            text = "Valid for ${fuelType.label}: ${fuelType.minMileage.toInt()}–${fuelType.maxMileage.toInt()} ${fuelType.mileageUnit} • Tank ${fuelType.minTank}–${fuelType.maxTank} ${fuelType.unitLabel}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // Section 3: City Fuel Price Auto-Detection & Manual Override
        item {
            StaggeredHudReveal(index = 3) {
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
                            stepNumber = "3",
                            title = "City & Fuel Price",
                            subtitle = cityDetectionNote,
                            trailing = {
                                FilledTonalButton(
                                    onClick = { requestCityAutoDetect() },
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .heightIn(min = 56.dp)
                                        .testTag("auto_detect_city_button")
                                ) {
                                    Icon(Icons.Default.MyLocation, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Detect")
                                }
                            }
                        )

                        HudStatusPill(
                            text = "Approximate price, as of ${IndianCityFuelTable.APPROXIMATE_PRICE_AS_OF}",
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                        )

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            IndianCityFuelTable.cities.forEach { city ->
                                FilterChip(
                                    selected = city.city.equals(cityName, ignoreCase = true),
                                    onClick = {
                                        cityName = city.city
                                        fuelPriceText = String.format("%.2f", city.priceFor(fuelType))
                                    },
                                    label = { Text(city.city, style = MaterialTheme.typography.labelMedium) }
                                )
                            }
                        }

                        OutlinedTextField(
                            value = fuelPriceText,
                            onValueChange = {
                                fuelPriceText = it
                                validationError = null
                            },
                            label = { Text("${fuelType.label} Price (₹/${fuelType.unitLabel}) — manual override") },
                            supportingText = {
                                Text("Table shows approximate price, as of ${IndianCityFuelTable.APPROXIMATE_PRICE_AS_OF}. Edit anytime if pump rates change.")
                            },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("fuel_price_input")
                        )
                    }
                }
            }
        }

        // Section 4: Auto-Accept Rule & SOS Emergency Contact
        item {
            StaggeredHudReveal(index = 4) {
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
                            stepNumber = "4",
                            title = "Auto-Accept & SOS",
                            subtitle = "Auto-Accept is OFF by default · 10s Undo by voice when ON",
                            trailing = {
                                Switch(
                                    checked = autoAcceptEnabled,
                                    onCheckedChange = { autoAcceptEnabled = it },
                                    modifier = Modifier.testTag("auto_accept_switch")
                                )
                            }
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedTextField(
                                value = minNetPayText,
                                onValueChange = { minNetPayText = it },
                                label = { Text("Min Net Pay (₹)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = maxKmText,
                                onValueChange = { maxKmText = it },
                                label = { Text("Max Distance (km)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.weight(1f)
                            )
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Shield,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp)
                            )
                            Text("SOS Emergency Contact", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedTextField(
                                value = sosName,
                                onValueChange = { sosName = it },
                                label = { Text("Contact Name") },
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = sosPhone,
                                onValueChange = { sosPhone = it },
                                label = { Text("Phone (112)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }

        item {
            AnimatedVisibility(visible = validationError != null) {
                validationError?.let { err ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = err,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            }
        }

        // Save Primary Button
        item {
            Button(
                onClick = {
                    if (name.trim().length < 2) {
                        validationError = "Rider Name is required (at least 2 letters)."
                        return@Button
                    }
                    val parsedMileage = mileageText.toDoubleOrNull()
                    if (parsedMileage == null || parsedMileage < fuelType.minMileage || parsedMileage > fuelType.maxMileage) {
                        validationError = "Enter mileage between ${fuelType.minMileage.toInt()} and ${fuelType.maxMileage.toInt()} ${fuelType.mileageUnit} for ${fuelType.label}."
                        return@Button
                    }
                    val parsedTank = tankText.toDoubleOrNull()
                    if (parsedTank == null || parsedTank < fuelType.minTank || parsedTank > fuelType.maxTank) {
                        validationError = "Enter tank/battery capacity between ${fuelType.minTank} and ${fuelType.maxTank} ${fuelType.unitLabel} for ${fuelType.label}."
                        return@Button
                    }
                    val parsedPrice = if (fuelType == FuelType.NONE) 0.0 else fuelPriceText.toDoubleOrNull()
                    if (fuelType != FuelType.NONE && (parsedPrice == null || parsedPrice <= 0.0 || parsedPrice > 500.0)) {
                        validationError = "Enter a valid fuel price between ₹1 and ₹500."
                        return@Button
                    }
                    validationError = null
                    val coercedFuel = vehicleMode.coerceFuel(fuelType)
                    onSaveProfile(
                        profile.copy(
                            name = name.trim(),
                            assistantName = assistantName.trim().ifBlank { "Rider Bol" },
                            wakeWordEnabled = wakeWordEnabled,
                            languageCode = selectedLang.code,
                            vehicleMode = vehicleMode.name,
                            fuelType = coercedFuel.name,
                            mileageKmPerUnit = coercedFuel.clampMileage(parsedMileage),
                            tankCapacityUnits = coercedFuel.clampTank(parsedTank),
                            cityName = cityName,
                            fuelPricePerUnit = parsedPrice ?: 0.0,
                            autoAcceptEnabled = autoAcceptEnabled,
                            autoAcceptMinNetPayInr = minNetPayText.toDoubleOrNull() ?: 45.0,
                            autoAcceptMaxKm = maxKmText.toDoubleOrNull() ?: 6.0,
                            sosContactName = sosName.ifBlank { "Emergency 112" },
                            sosContactPhone = sosPhone.ifBlank { "112" }
                        )
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(58.dp)
                    .testTag("save_profile_button"),
                shape = RoundedCornerShape(16.dp)
            ) {
                Icon(Icons.Default.Save, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Save Profile & Rules", style = MaterialTheme.typography.titleMedium)
            }
        }

        // Secondary Session Buttons
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onReplayIntro,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 56.dp)
                        .testTag("replay_intro_button")
                ) {
                    Text("Replay Intro")
                }
                OutlinedButton(
                    onClick = onSignOut,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 56.dp)
                        .testTag("sign_out_button")
                ) {
                    Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Sign Out")
                }
            }
        }

        item { Spacer(modifier = Modifier.height(20.dp)) }
    }
}
