package com.example.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.briefing.BriefingTriggerSource
import com.example.briefing.HomeGeofenceManager
import com.example.briefing.LeavingHomeBriefingEngine
import com.example.briefing.LeavingHomeBriefingSnapshot
import com.example.briefing.LeavingHomeTriggerBus
import com.example.connector.ActionDispatchResult
import com.example.connector.ConnectorRuntimeBridge
import com.example.connector.ConnectorStatusHelper
import com.example.connector.RiderAppAction
import com.example.connector.adapters.AdapterRegistry
import com.example.connector.adapters.DeliveryAppAdapter
import com.example.core.CompetitionAssessment
import com.example.core.CompetitionScorer
import com.example.core.FuelType
import com.example.core.IndianCityFuelTable
import com.example.core.InstalledLauncherApp
import com.example.core.NavigationRouteHelper
import com.example.core.RiderAppOption
import com.example.core.RiderAppsCatalog
import com.example.copilot.ClassifiedCustomerMessage
import com.example.copilot.CustomerMessageClassifier
import com.example.copilot.RiderSituationPlan
import com.example.copilot.SituationPlanner
import com.example.core.RiderLanguage
import com.example.core.VehicleEconomics
import com.example.core.VehicleHealthEngine
import com.example.core.VehicleHealthSnapshot
import com.example.data.DailyEarningsSummary
import com.example.data.InspectorLogEntity
import com.example.data.OrderRecordEntity
import com.example.data.OrderStatus
import com.example.data.RiderDatabase
import com.example.data.RiderProfileEntity
import com.example.data.RiderRepository
import com.example.routing.GeoPointData
import com.example.routing.GoogleRoutesProvider
import com.example.routing.OsrmRouteProvider
import com.example.routing.RouteProvider
import com.example.routing.RouteSummary
import com.example.telemetry.BatteryTelemetry
import com.example.telemetry.DeviceTelemetryProvider
import com.example.telemetry.WeatherSnapshot
import com.example.ui.components.VoiceSetupStep
import com.example.ui.components.WisprVoiceOverlayState
import com.example.voice.AiResponseState
import com.example.voice.ContinuousVoiceEvent
import com.example.voice.ContinuousVoiceMode
import com.example.voice.IntentPhraseBank
import com.example.voice.RiderAiService
import com.example.voice.RiderIntent
import com.example.voice.RiderIntentRouter
import com.example.voice.VoiceEngine
import com.example.voice.VoiceForegroundService
import com.example.voice.VoiceState
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

data class ConnectorPermissionState(
    val notificationListenerEnabled: Boolean = false,
    val accessibilityEnabled: Boolean = false
)

data class TranslationExchangeState(
    val lastRiderOriginal: String = "",
    val lastCustomerTranslated: String = "",
    val lastCustomerOriginal: String = "",
    val lastRiderTranslatedBack: String = "",
    val isTranslating: Boolean = false,
    val errorMessage: String? = null
)

data class CockpitBannerMessage(
    val text: String,
    val isAlert: Boolean = false
)

sealed interface PendingVoiceConfirmation {
    val spokenPrompt: String
    val buttonLabel: String

    data class OrderActionConfirm(
        val appAction: RiderAppAction,
        val targetStatus: OrderStatus,
        override val spokenPrompt: String,
        override val buttonLabel: String
    ) : PendingVoiceConfirmation

    data class SendChatConfirm(
        val translatedCustomerText: String,
        override val spokenPrompt: String,
        override val buttonLabel: String
    ) : PendingVoiceConfirmation
}

data class AutoAcceptUndoWindow(
    val orderId: Long,
    val orderTitle: String,
    val secondsRemaining: Int
)

enum class VoiceControlMode {
    GENERAL,
    AI_SUPPORT
}

data class VoiceCommandFeedback(
    val spokenText: String,
    val actionSummary: String,
    val mode: VoiceControlMode = VoiceControlMode.GENERAL
)

class RiderBolViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val repository = RiderRepository(RiderDatabase.getInstance(appContext))
    private val telemetryProvider = DeviceTelemetryProvider(appContext)
    private val aiService = RiderAiService()
    private val voiceEngine = VoiceEngine(appContext)
    private val intentRouter = RiderIntentRouter.fromAssets(appContext)
    private val routeProvider: RouteProvider = GoogleRoutesProvider(OsrmRouteProvider())
    private val geofenceManager = HomeGeofenceManager(appContext)
    val adapterRegistry = AdapterRegistry(appContext)

    val profile: StateFlow<RiderProfileEntity> = repository.profileFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), RiderProfileEntity())

    val activeOrder: StateFlow<OrderRecordEntity?> = repository.activeOrderFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val allOrders: StateFlow<List<OrderRecordEntity>> = repository.allOrdersFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val todayEarnings: StateFlow<DailyEarningsSummary> = repository.observeTodayEarnings()
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5000),
            DailyEarningsSummary(0, 0, 0.0, 0.0, 0.0, 0.0, 0)
        )

    val inspectorLogs: StateFlow<List<InspectorLogEntity>> = repository.inspectorLogsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val voiceState: StateFlow<VoiceState> = voiceEngine.voiceState
    val voiceRmsDb: StateFlow<Float> = combine(
        voiceEngine.rmsDb,
        VoiceForegroundService.continuousRmsDb
    ) { singleRms, continuousRms ->
        maxOf(singleRms, continuousRms)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0f)

    val partialTranscript: StateFlow<String> = combine(
        voiceEngine.partialTranscript,
        VoiceForegroundService.continuousPartial,
        voiceEngine.voiceState
    ) { singlePartial, continuousPartial, state ->
        if (state == VoiceState.LISTENING && singlePartial.isNotBlank()) singlePartial
        else continuousPartial.ifBlank { singlePartial }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "")

    val voiceError: StateFlow<String?> = voiceEngine.voiceError
    val missingTtsLanguage: StateFlow<RiderLanguage?> = voiceEngine.missingTtsLanguage
    val offlineSpeechPackHint: StateFlow<String?> = voiceEngine.offlineSpeechPackHint
    val isVoiceForegroundActive: StateFlow<Boolean> = VoiceForegroundService.isRunning
    val continuousVoiceMode: StateFlow<ContinuousVoiceMode> = VoiceForegroundService.continuousMode

    val vehicleHealth: StateFlow<VehicleHealthSnapshot> = profile
        .map { VehicleHealthEngine.evaluate(it) }
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5000),
            VehicleHealthEngine.evaluate(RiderProfileEntity())
        )

    val isInspectorRecording: StateFlow<Boolean> = ConnectorRuntimeBridge.isInspectorRecording
    val lastAccessibilitySummary: StateFlow<String> = ConnectorRuntimeBridge.lastAccessibilityEventSummary

    private val _aiState = MutableStateFlow<AiResponseState>(AiResponseState.Idle)
    val aiState: StateFlow<AiResponseState> = _aiState.asStateFlow()

    private val _eodAiState = MutableStateFlow<AiResponseState>(AiResponseState.Idle)
    val eodAiState: StateFlow<AiResponseState> = _eodAiState.asStateFlow()

    private val _competitionAssessment = MutableStateFlow<CompetitionAssessment?>(null)
    val competitionAssessment: StateFlow<CompetitionAssessment?> = _competitionAssessment.asStateFlow()

    private val _translationState = MutableStateFlow(TranslationExchangeState())
    val translationState: StateFlow<TranslationExchangeState> = _translationState.asStateFlow()

    private val _connectorPermissions = MutableStateFlow(ConnectorPermissionState())
    val connectorPermissions: StateFlow<ConnectorPermissionState> = _connectorPermissions.asStateFlow()

    private val _batteryTelemetry = MutableStateFlow(telemetryProvider.readBatteryTelemetry())
    val batteryTelemetry: StateFlow<BatteryTelemetry> = _batteryTelemetry.asStateFlow()

    private val _weatherSnapshot = MutableStateFlow<WeatherSnapshot?>(null)
    val weatherSnapshot: StateFlow<WeatherSnapshot?> = _weatherSnapshot.asStateFlow()

    val situationPlan: StateFlow<RiderSituationPlan> = combine(
        profile,
        activeOrder,
        _batteryTelemetry,
        _weatherSnapshot,
        vehicleHealth
    ) { p, order, battery, weather, health ->
        SituationPlanner.evaluate(p, order, battery, weather, health)
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        SituationPlanner.evaluate(
            RiderProfileEntity(),
            null,
            telemetryProvider.readBatteryTelemetry(),
            null,
            VehicleHealthEngine.evaluate(RiderProfileEntity())
        )
    )

    private val _lastClassifiedChat = MutableStateFlow<ClassifiedCustomerMessage?>(null)
    val lastClassifiedChat: StateFlow<ClassifiedCustomerMessage?> = _lastClassifiedChat.asStateFlow()

    private val _cityDetectionNote = MutableStateFlow("Approximate table (${IndianCityFuelTable.APPROXIMATE_PRICE_AS_OF})")
    val cityDetectionNote: StateFlow<String> = _cityDetectionNote.asStateFlow()

    private val _statusBanner = MutableStateFlow<CockpitBannerMessage?>(null)
    val statusBanner: StateFlow<CockpitBannerMessage?> = _statusBanner.asStateFlow()

    private val _pendingConfirmation = MutableStateFlow<PendingVoiceConfirmation?>(null)
    val pendingConfirmation: StateFlow<PendingVoiceConfirmation?> = _pendingConfirmation.asStateFlow()

    private val _autoAcceptUndo = MutableStateFlow<AutoAcceptUndoWindow?>(null)
    val autoAcceptUndo: StateFlow<AutoAcceptUndoWindow?> = _autoAcceptUndo.asStateFlow()

    private val _sosDialogVisible = MutableStateFlow(false)
    val sosDialogVisible: StateFlow<Boolean> = _sosDialogVisible.asStateFlow()

    private val _installedApps = MutableStateFlow<List<InstalledLauncherApp>>(emptyList())
    val installedApps: StateFlow<List<InstalledLauncherApp>> = _installedApps.asStateFlow()

    private val _voiceControlMode = MutableStateFlow(VoiceControlMode.GENERAL)
    val voiceControlMode: StateFlow<VoiceControlMode> = _voiceControlMode.asStateFlow()

    private val _lastVoiceCommand = MutableStateFlow<VoiceCommandFeedback?>(null)
    val lastVoiceCommand: StateFlow<VoiceCommandFeedback?> = _lastVoiceCommand.asStateFlow()

    private val _riderPosition = MutableStateFlow(GeoPointData(12.9716, 77.5946, "Bengaluru"))
    val riderPosition: StateFlow<GeoPointData> = _riderPosition.asStateFlow()

    private val _routeSummary = MutableStateFlow<RouteSummary?>(null)
    val routeSummary: StateFlow<RouteSummary?> = _routeSummary.asStateFlow()

    private val _isRouteLoading = MutableStateFlow(false)
    val isRouteLoading: StateFlow<Boolean> = _isRouteLoading.asStateFlow()

    private val _lastLeavingHomeBriefing = MutableStateFlow<LeavingHomeBriefingSnapshot?>(null)
    val lastLeavingHomeBriefing: StateFlow<LeavingHomeBriefingSnapshot?> = _lastLeavingHomeBriefing.asStateFlow()

    private val _wisprOverlayState = MutableStateFlow(WisprVoiceOverlayState())
    val wisprOverlayState: StateFlow<WisprVoiceOverlayState> = _wisprOverlayState.asStateFlow()

    fun getVoicePhraseBank(language: RiderLanguage): IntentPhraseBank? =
        intentRouter.getPhraseBank(language)

    private var undoTimerJob: Job? = null

    init {
        viewModelScope.launch {
            val saved = repository.ensureDefaultProfile()
            voiceEngine.setLanguage(RiderLanguage.fromCode(saved.languageCode))
            ConnectorRuntimeBridge.updateMonitoredPackages(
                RiderRepository.parseSelectedPackages(saved.selectedPackagesCsv)
            )
            refreshConnectorPermissions()
            refreshPreRideTelemetry()
            refreshRouteMap()
        }
        viewModelScope.launch {
            profile.collect { p ->
                voiceEngine.setLanguage(RiderLanguage.fromCode(p.languageCode))
                ConnectorRuntimeBridge.updateMonitoredPackages(
                    RiderRepository.parseSelectedPackages(p.selectedPackagesCsv)
                )
            }
        }
        viewModelScope.launch {
            activeOrder.collect { order ->
                if (order != null) {
                    _competitionAssessment.value = computeDeterministicCompetition(order, profile.value)
                } else {
                    _competitionAssessment.value = null
                }
            }
        }
        // Part 1: Auto-brief newly parsed live delivery orders and ask "Accept? Say yes or no".
        viewModelScope.launch {
            ConnectorRuntimeBridge.parsedOrderEvents.collect { parsedOrder ->
                handleIncomingParsedOrder(parsedOrder)
            }
        }
        // Part 2: Auto-trigger Leaving Home Briefing when Home Exit Geofence fires.
        viewModelScope.launch {
            LeavingHomeTriggerBus.geofenceExitEvents.collect {
                startLeavingHomeBriefing(BriefingTriggerSource.HOME_GEOFENCE_EXIT)
            }
        }
        // Part 3: Pause continuous background SpeechRecognizer while TTS speaks or single-shot mic runs.
        viewModelScope.launch {
            voiceEngine.voiceState.collect { state ->
                VoiceForegroundService.setTtsSpeakingGate(appContext, state == VoiceState.SPEAKING)
                VoiceForegroundService.setManualMicGate(appContext, state == VoiceState.LISTENING)
            }
        }
        // Part 4: Keep Foreground Service notification & Accept/Decline gate synced with profile + pending order.
        viewModelScope.launch {
            combine(profile, _pendingConfirmation, activeOrder) { p, pending, order ->
                Triple(p, pending, order)
            }.collect { (p, pending, order) ->
                val summary = if (order != null) {
                    "${order.platformName}: ${order.restaurantName} · ₹${order.netPayInr.roundToInt()} net (${String.format("%.1f", order.distanceKm)} km)"
                } else {
                    ""
                }
                val awaitingOrderConfirm = pending is PendingVoiceConfirmation.OrderActionConfirm ||
                    (order != null && OrderStatus.fromName(order.status) == OrderStatus.INCOMING)
                VoiceForegroundService.updateRuntimeState(
                    context = appContext,
                    language = RiderLanguage.fromCode(p.languageCode),
                    assistantName = p.assistantName,
                    wakeWordEnabled = p.wakeWordEnabled,
                    awaitingConfirmation = awaitingOrderConfirm,
                    orderSummary = summary
                )
            }
        }
        // Part 5: Handle zero-touch wake-word detections, continuous commands, and persistent notification actions.
        viewModelScope.launch {
            VoiceForegroundService.events.collect { event ->
                when (event) {
                    is ContinuousVoiceEvent.WakeWordDetected -> {
                        vibrateShort()
                        val lang = RiderLanguage.fromCode(profile.value.languageCode)
                        _lastVoiceCommand.value = VoiceCommandFeedback(
                            spokenText = "Hey ${event.assistantName}",
                            actionSummary = "Wake Word Active",
                            mode = VoiceControlMode.GENERAL
                        )
                        postBanner("${event.assistantName} is awake — speak your command now!")
                        voiceEngine.speak("Yes, I'm listening.", lang)
                    }
                    is ContinuousVoiceEvent.SpokenCommandReady -> {
                        vibrateShort()
                        handleSpokenCommand(event.commandText)
                    }
                    is ContinuousVoiceEvent.NotificationOrderAction -> {
                        when (event.action) {
                            RiderAppAction.ACCEPT -> {
                                _pendingConfirmation.value = null
                                executeOrderActionConfirmed(RiderAppAction.ACCEPT, OrderStatus.ACCEPTED)
                            }
                            RiderAppAction.DECLINE -> {
                                _pendingConfirmation.value = null
                                executeOrderActionConfirmed(RiderAppAction.DECLINE, OrderStatus.DECLINED)
                            }
                            else -> Unit
                        }
                    }
                }
            }
        }
        // Part 6: Auto-translate & speak incoming customer chat notifications from ticked delivery apps.
        viewModelScope.launch {
            ConnectorRuntimeBridge.incomingCustomerChatEvents.collect { chatEvent ->
                postBanner("Customer chat from ${chatEvent.appLabel} — translating aloud…")
                translateCustomerReplyAloud(chatEvent.sanitizedMessage)
            }
        }
    }

    fun loadInstalledAppsList() {
        viewModelScope.launch {
            _installedApps.value = RiderAppsCatalog.queryInstalledLauncherApps(appContext)
        }
    }

    fun refreshConnectorPermissions() {
        _connectorPermissions.value = ConnectorPermissionState(
            notificationListenerEnabled = ConnectorStatusHelper.isNotificationListenerEnabled(appContext),
            accessibilityEnabled = ConnectorStatusHelper.isAccessibilityServiceEnabled(appContext)
        )
    }

    fun refreshPreRideTelemetry() {
        _batteryTelemetry.value = telemetryProvider.readBatteryTelemetry()
        viewModelScope.launch {
            val currentProfile = profile.value
            val home = LeavingHomeBriefingEngine.resolveHomePoint(currentProfile)
            val weather = telemetryProvider.fetchLiveWeather(home.lat, home.lon)
            _weatherSnapshot.value = weather
        }
    }

    fun refreshRouteMap() {
        viewModelScope.launch {
            _isRouteLoading.value = true
            val p = profile.value
            val order = activeOrder.value
            val home = LeavingHomeBriefingEngine.resolveHomePoint(p)
            val currentPos = telemetryProvider.getCurrentCoordinates(
                fallbackLat = home.lat,
                fallbackLon = home.lon,
                fallbackLabel = "Current (${p.cityName})"
            )
            _riderPosition.value = currentPos

            val pickup = LeavingHomeBriefingEngine.resolveFirstPickupPoint(order, p)
            val drop = LeavingHomeBriefingEngine.resolveDropPoint(order)
            val waypoints = buildList {
                add(currentPos)
                add(pickup)
                if (drop != null) add(drop)
            }
            val result = routeProvider.fetchRoute(waypoints)
            result.onSuccess { summary ->
                _routeSummary.value = summary
            }
            _isRouteLoading.value = false
        }
    }

    fun startLeavingHomeBriefing(triggerSource: BriefingTriggerSource = BriefingTriggerSource.START_DAY_BUTTON) {
        viewModelScope.launch {
            vibrateShort()
            val battery = telemetryProvider.readBatteryTelemetry()
            _batteryTelemetry.value = battery

            val p = profile.value
            val order = activeOrder.value
            val home = LeavingHomeBriefingEngine.resolveHomePoint(p)
            val currentPos = telemetryProvider.getCurrentCoordinates(home.lat, home.lon, "Current (${p.cityName})")
            _riderPosition.value = currentPos

            val weather = telemetryProvider.fetchLiveWeather(home.lat, home.lon)
            _weatherSnapshot.value = weather

            val pickup = LeavingHomeBriefingEngine.resolveFirstPickupPoint(order, p)
            val drop = LeavingHomeBriefingEngine.resolveDropPoint(order)
            val waypoints = buildList {
                add(currentPos)
                add(pickup)
                if (drop != null) add(drop)
            }
            val route = routeProvider.fetchRoute(waypoints).getOrNull()
            if (route != null) _routeSummary.value = route

            val briefing = LeavingHomeBriefingEngine.buildBriefing(
                triggerSource = triggerSource,
                profile = p,
                battery = battery,
                weather = weather,
                activeOrder = order,
                routeSummary = route
            )
            _lastLeavingHomeBriefing.value = briefing
            postBanner("Daily Route Briefing (${triggerSource.label}) — ${briefing.trafficDisplayLabel}")
            voiceEngine.speak(briefing.spokenScript, briefing.language)
        }
    }

    fun saveCurrentLocationAsHome() {
        viewModelScope.launch {
            val p = profile.value
            val cityAnchor = IndianCityFuelTable.findByCityName(p.cityName)
            val current = telemetryProvider.getCurrentCoordinates(
                fallbackLat = cityAnchor.lat,
                fallbackLon = cityAnchor.lon,
                fallbackLabel = "${p.cityName} Home"
            )
            val updated = p.copy(
                homeLabel = if (current.label == "Live GPS") "${p.cityName} Home (GPS)" else "${p.cityName} Home",
                homeLat = current.lat,
                homeLon = current.lon
            )
            repository.saveProfile(updated)
            postBanner("Saved Home location at ${String.format("%.4f", current.lat)}, ${String.format("%.4f", current.lon)}")
            if (updated.homeGeofenceEnabled) {
                geofenceManager.registerHomeExitGeofence(updated.homeLat, updated.homeLon) { _, msg ->
                    postBanner(msg)
                }
            }
            refreshRouteMap()
        }
    }

    fun saveManualHomeLocation(label: String, lat: Double, lon: Double) {
        viewModelScope.launch {
            val p = profile.value
            val updated = p.copy(
                homeLabel = label.trim().ifBlank { "${p.cityName} Home" },
                homeLat = lat,
                homeLon = lon
            )
            repository.saveProfile(updated)
            postBanner("Saved Home: ${updated.homeLabel}")
            if (updated.homeGeofenceEnabled) {
                geofenceManager.registerHomeExitGeofence(updated.homeLat, updated.homeLon) { _, msg ->
                    postBanner(msg)
                }
            }
            refreshRouteMap()
        }
    }

    fun setHomeGeofenceEnabled(enabled: Boolean, consentAccepted: Boolean) {
        viewModelScope.launch {
            val p = profile.value
            val home = LeavingHomeBriefingEngine.resolveHomePoint(p)
            if (!enabled) {
                geofenceManager.removeHomeGeofence()
                repository.saveProfile(
                    p.copy(
                        homeGeofenceEnabled = false,
                        geofenceConsentAccepted = consentAccepted || p.geofenceConsentAccepted
                    )
                )
                postBanner("Home exit geofence disabled. Use Start Day or say \"I'm leaving\" anytime.")
                return@launch
            }

            geofenceManager.registerHomeExitGeofence(home.lat, home.lon) { success, message ->
                viewModelScope.launch {
                    repository.saveProfile(
                        p.copy(
                            homeLabel = p.homeLabel.ifBlank { home.label },
                            homeLat = home.lat,
                            homeLon = home.lon,
                            homeGeofenceEnabled = success,
                            geofenceConsentAccepted = true
                        )
                    )
                    postBanner(message, isAlert = !success)
                }
            }
        }
    }

    fun acceptAutomationConsent() {
        viewModelScope.launch {
            repository.saveProfile(profile.value.copy(automationConsentAccepted = true))
            postBanner("Delivery App Reader consent saved on device.")
        }
    }

    private fun handleIncomingParsedOrder(order: OrderRecordEntity) {
        val lang = RiderLanguage.fromCode(profile.value.languageCode)
        vibrateShort()
        val shortBrief = "New ${order.platformName} order from ${order.restaurantName}. " +
            "${String.format("%.1f", order.distanceKm)} km, about ${order.estimatedMinutes} minutes. " +
            "Pay ₹${order.grossPayInr.roundToInt()}, fuel ₹${order.fuelCostInr.roundToInt()}, " +
            "net pay ₹${order.netPayInr.roundToInt()} after fuel. Accept? Say yes or no."
        _pendingConfirmation.value = PendingVoiceConfirmation.OrderActionConfirm(
            appAction = RiderAppAction.ACCEPT,
            targetStatus = OrderStatus.ACCEPTED,
            spokenPrompt = shortBrief,
            buttonLabel = "Confirm Accept"
        )
        postBanner("New order parsed from ${order.platformName} — net ₹${order.netPayInr.roundToInt()} after fuel.")
        voiceEngine.speak(shortBrief, lang)
        refreshRouteMap()
    }

    fun autoDetectCityAndFuelPrice() {
        viewModelScope.launch {
            val current = profile.value
            val detected = telemetryProvider.detectCityFromLocation(current.cityName)
            val fuelType = FuelType.fromName(current.fuelType)
            val newPrice = detected.cityRates.priceFor(fuelType)
            repository.saveProfile(
                current.copy(
                    cityName = detected.cityRates.city,
                    fuelPricePerUnit = newPrice
                )
            )
            _cityDetectionNote.value = "${detected.sourceNote} • approx. ${IndianCityFuelTable.APPROXIMATE_PRICE_AS_OF}"
            _weatherSnapshot.value = telemetryProvider.fetchLiveWeather(detected.lat, detected.lon)
            postBanner("${detected.cityRates.city}: ${fuelType.label} ₹${String.format("%.2f", newPrice)}/${fuelType.unitLabel} (approx. ${IndianCityFuelTable.APPROXIMATE_PRICE_AS_OF})")
        }
    }

    fun setVoiceForegroundEnabled(enabled: Boolean) {
        val p = profile.value
        val lang = RiderLanguage.fromCode(p.languageCode)
        val order = activeOrder.value
        val awaitingConfirm = _pendingConfirmation.value is PendingVoiceConfirmation.OrderActionConfirm ||
            (order != null && OrderStatus.fromName(order.status) == OrderStatus.INCOMING)
        val summary = if (order != null) {
            "${order.platformName}: ${order.restaurantName} · ₹${order.netPayInr.roundToInt()} net"
        } else ""

        if (enabled) {
            VoiceForegroundService.start(
                context = appContext,
                language = lang,
                assistantName = p.assistantName,
                wakeWordEnabled = p.wakeWordEnabled,
                awaitingConfirmation = awaitingConfirm,
                orderSummary = summary
            )
            postBanner("Hands-free active! Just say \"Hey ${p.assistantName}\" — or say \"Accept\" / \"Decline\" on orders.")
        } else {
            VoiceForegroundService.stop(appContext)
            postBanner("Hands-free continuous voice service stopped.")
        }
    }

    fun updateAssistantWakeSettings(assistantName: String, wakeWordEnabled: Boolean) {
        val cleanName = assistantName.trim().ifBlank { "Diya" }
        viewModelScope.launch {
            val updated = profile.value.copy(
                assistantName = cleanName,
                wakeWordEnabled = wakeWordEnabled
            )
            repository.saveProfile(updated)
            postBanner(
                if (wakeWordEnabled) "Wake word set to \"Hey $cleanName\" — say her name hands-free."
                else "Wake word paused — tap orb or headset key to speak."
            )
        }
    }

    fun previewAssistantGreeting(assistantName: String, language: RiderLanguage) {
        val cleanName = assistantName.trim().ifBlank { "Diya" }
        voiceEngine.speak(
            "Hi! I am $cleanName, your Rider Bol voice co-pilot. Just say Hey $cleanName anytime while riding.",
            language
        )
    }

    fun updateOdometerKm(odometerKm: Double) {
        val validOdo = odometerKm.coerceIn(0.0, 500_000.0)
        viewModelScope.launch {
            val current = profile.value
            repository.saveProfile(
                current.copy(
                    odometerKm = validOdo,
                    lastServiceOdometerKm = current.lastServiceOdometerKm.coerceAtMost(validOdo)
                )
            )
            postBanner("Odometer updated to ${validOdo.roundToInt()} km.")
        }
    }

    fun markVehicleServicedToday() {
        viewModelScope.launch {
            val current = profile.value
            repository.saveProfile(
                current.copy(lastServiceOdometerKm = current.odometerKm)
            )
            speakAndShow("Vehicle service recorded at ${current.odometerKm.roundToInt()} kilometers. Service timer reset.")
        }
    }

    fun speakVehicleHealth() {
        val snapshot = vehicleHealth.value
        speakAndShow(snapshot.spokenAlert)
    }

    fun completeIntro(selectedLanguage: RiderLanguage, assistantName: String = profile.value.assistantName) {
        viewModelScope.launch {
            val current = profile.value
            repository.saveProfile(
                current.copy(
                    hasCompletedIntro = true,
                    languageCode = selectedLanguage.code,
                    assistantName = assistantName.trim().ifBlank { "Diya" }
                )
            )
        }
    }

    fun replayIntro() {
        viewModelScope.launch {
            repository.saveProfile(profile.value.copy(hasCompletedIntro = false))
        }
    }

    fun completePlaceholderLogin(name: String, phone: String) {
        viewModelScope.launch {
            val current = profile.value
            repository.saveProfile(
                current.copy(
                    name = name.trim(),
                    phoneNumber = phone.trim(),
                    isAuthenticated = true,
                    hasCompletedIntro = true
                )
            )
            val lang = RiderLanguage.fromCode(current.languageCode)
            voiceEngine.previewGreetingIfInstalled(lang)
        }
    }

    fun signOutLocal() {
        viewModelScope.launch {
            repository.saveProfile(profile.value.copy(isAuthenticated = false))
        }
    }

    fun saveFullProfile(updated: RiderProfileEntity) {
        viewModelScope.launch {
            repository.saveProfile(updated)
            postBanner("Profile & vehicle rules saved on device")
        }
    }

    fun updateFuelPercent(percent: Int) {
        viewModelScope.launch {
            repository.saveProfile(profile.value.copy(currentFuelPercent = percent.coerceIn(0, 100)))
        }
    }

    fun toggleDarkTheme() {
        viewModelScope.launch {
            repository.saveProfile(profile.value.copy(darkThemeEnabled = !profile.value.darkThemeEnabled))
        }
    }

    fun toggleMonitoredApp(packageName: String) {
        if (packageName.isBlank()) {
            postBanner("Needs Inspector log or link from installed apps before ticking.", isAlert = true)
            return
        }
        viewModelScope.launch {
            val current = profile.value
            val set = RiderRepository.parseSelectedPackages(current.selectedPackagesCsv).toMutableSet()
            if (!set.add(packageName)) {
                set.remove(packageName)
            }
            repository.saveProfile(current.copy(selectedPackagesCsv = set.joinToString(",")))
        }
    }

    fun addCustomApp(appName: String, packageName: String, category: String) {
        val cleanName = appName.trim()
        val cleanPkg = packageName.trim()
        if (cleanName.isBlank() || cleanPkg.isBlank()) return
        viewModelScope.launch {
            val current = profile.value
            val existing = RiderRepository.parseCustomApps(current.customAppsSerialized).toMutableList()
            if (existing.none { it.packageName.equals(cleanPkg, ignoreCase = true) }) {
                existing.add(
                    RiderAppOption(
                        id = "custom_$cleanPkg",
                        name = cleanName,
                        packageName = cleanPkg,
                        category = category.ifBlank { "Custom" },
                        isBuiltIn = false,
                        needsInspectorLog = false
                    )
                )
            }
            val selected = RiderRepository.parseSelectedPackages(current.selectedPackagesCsv).toMutableSet()
            selected.add(cleanPkg)
            repository.saveProfile(
                current.copy(
                    customAppsSerialized = RiderRepository.serializeCustomApps(existing),
                    selectedPackagesCsv = selected.joinToString(",")
                )
            )
            postBanner("Added & ticked $cleanName ($cleanPkg)")
        }
    }

    fun toggleInspectorRecording(enabled: Boolean) {
        ConnectorRuntimeBridge.setInspectorRecording(enabled)
    }

    fun clearInspectorLogs() {
        viewModelScope.launch {
            repository.clearInspectorLogs()
            postBanner("Inspector logs cleared from device")
        }
    }

    fun shareSanitizedInspectorLogs(context: Context) {
        viewModelScope.launch {
            val report = repository.buildSanitizedInspectorExport()
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "Rider Bol Inspector Log (Sanitized)")
                putExtra(Intent.EXTRA_TEXT, report)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(Intent.createChooser(sendIntent, "Share Sanitized Inspector Log"))
        }
    }

    fun exportAdapterRulesDraft(context: Context) {
        viewModelScope.launch {
            val draftJson = repository.buildAdapterRulesDraftJson()
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "application/json"
                putExtra(Intent.EXTRA_SUBJECT, "Rider Bol Adapter Rules Draft (JSON)")
                putExtra(Intent.EXTRA_TEXT, draftJson)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(Intent.createChooser(sendIntent, "Export Adapter Rules Draft"))
            postBanner("Exported sanitized adapter rules draft JSON")
        }
    }

    fun loadSampleTestOrder() {
        viewModelScope.launch {
            val currentProfile = profile.value
            val order = adapterRegistry.test.nextTestOrder(currentProfile)
            val newId = repository.insertOrder(order)
            val savedOrder = order.copy(id = newId)
            vibrateShort()

            // Auto-accept fires ONLY when explicitly enabled and order meets net pay & distance rules.
            val meetsAutoAccept = currentProfile.autoAcceptEnabled &&
                savedOrder.netPayInr >= currentProfile.autoAcceptMinNetPayInr &&
                savedOrder.distanceKm <= currentProfile.autoAcceptMaxKm

            if (meetsAutoAccept) {
                executeOrderActionConfirmed(RiderAppAction.ACCEPT, OrderStatus.ACCEPTED, savedOrder)
                startAutoAcceptUndoCountdown(savedOrder)
                val lang = RiderLanguage.fromCode(currentProfile.languageCode)
                voiceEngine.speak(
                    "Auto-accepted ${savedOrder.restaurantName} for ${savedOrder.netPayInr.roundToInt()} rupees net. Say undo within 10 seconds to cancel.",
                    lang
                )
            } else {
                val lang = RiderLanguage.fromCode(currentProfile.languageCode)
                val shortConfirmPrompt = "New ${savedOrder.platformName} order: ${savedOrder.restaurantName}, " +
                    "${String.format("%.1f", savedOrder.distanceKm)} km, ${savedOrder.estimatedMinutes} min. " +
                    "Pay ₹${savedOrder.grossPayInr.roundToInt()}, fuel ₹${savedOrder.fuelCostInr.roundToInt()}, " +
                    "net ₹${savedOrder.netPayInr.roundToInt()} after fuel. Accept? Say yes or no."
                _pendingConfirmation.value = PendingVoiceConfirmation.OrderActionConfirm(
                    appAction = RiderAppAction.ACCEPT,
                    targetStatus = OrderStatus.ACCEPTED,
                    spokenPrompt = shortConfirmPrompt,
                    buttonLabel = "Confirm Accept"
                )
                postBanner("Test Mode order loaded — voice brief & Accept confirmation ready.")
                requestAiOrderBrief(savedOrder)
                refreshRouteMap()
            }
        }
    }

    private fun startAutoAcceptUndoCountdown(order: OrderRecordEntity) {
        undoTimerJob?.cancel()
        undoTimerJob = viewModelScope.launch {
            for (sec in 10 downTo 1) {
                _autoAcceptUndo.value = AutoAcceptUndoWindow(
                    orderId = order.id,
                    orderTitle = order.restaurantName,
                    secondsRemaining = sec
                )
                delay(1_000L)
            }
            _autoAcceptUndo.value = null
        }
    }

    fun undoAutoAccept() {
        val window = _autoAcceptUndo.value ?: return
        undoTimerJob?.cancel()
        _autoAcceptUndo.value = null
        vibrateShort()
        viewModelScope.launch {
            repository.updateOrderStatus(window.orderId, OrderStatus.INCOMING)
        }
        val lang = RiderLanguage.fromCode(profile.value.languageCode)
        postBanner("Auto-accept undone for ${window.orderTitle}.", isAlert = true)
        voiceEngine.speak("Auto accept undone. Order is back on hold.", lang)
    }

    fun toggleVoiceListening() {
        toggleVoiceListening(VoiceControlMode.GENERAL)
    }

    fun toggleVoiceListening(mode: VoiceControlMode) {
        if (voiceState.value == VoiceState.LISTENING && _voiceControlMode.value == mode) {
            voiceEngine.stopListening()
            _voiceControlMode.value = VoiceControlMode.GENERAL
            return
        }
        if (voiceState.value == VoiceState.LISTENING) {
            voiceEngine.stopListening()
        }
        _voiceControlMode.value = mode
        val lang = RiderLanguage.fromCode(profile.value.languageCode)
        vibrateShort()
        voiceEngine.startListening(lang) { spokenText ->
            handleSpokenCommand(spokenText)
        }
    }

    fun startNavigationForActiveOrder() {
        vibrateShort()
        val target = NavigationRouteHelper.resolveTarget(activeOrder.value, profile.value)
        if (target == null) {
            speakAndShow("No active pickup or drop route yet. Load a Test Order or accept a delivery first.")
            return
        }
        val launched = NavigationRouteHelper.launchTurnByTurnNavigation(appContext, target)
        if (launched) {
            speakAndShow("Starting navigation to ${target.title}.")
        } else {
            val msg = "No maps app installed on this device. Destination: ${target.destinationQuery}"
            postBanner(msg, isAlert = true)
            voiceEngine.speak("No maps app found. Destination is ${target.title}.", RiderLanguage.fromCode(profile.value.languageCode))
        }
    }

    fun stopSpeaking() {
        voiceEngine.stopSpeaking()
    }

    fun previewLanguageVoice(language: RiderLanguage) {
        voiceEngine.previewGreetingIfInstalled(language)
    }

    fun openInstallTtsVoices(context: Context) {
        voiceEngine.openInstallTtsVoiceSettings(context)
    }

    fun clearVoiceError() {
        voiceEngine.clearError()
    }

    fun handleSpokenCommand(rawText: String) {
        val lang = RiderLanguage.fromCode(profile.value.languageCode)
        val activeMode = _voiceControlMode.value
        _voiceControlMode.value = VoiceControlMode.GENERAL

        val hasPending = _pendingConfirmation.value != null
        val intent = intentRouter.parse(rawText, lang, awaitingConfirmation = hasPending)

        // SOS always overrides even when in dedicated AI Support listening mode.
        if (intent == RiderIntent.TriggerSos) {
            _lastVoiceCommand.value = VoiceCommandFeedback(rawText, "SOS Emergency", activeMode)
            _pendingConfirmation.value = null
            triggerSosFlow()
            return
        }

        if (activeMode == VoiceControlMode.AI_SUPPORT) {
            _lastVoiceCommand.value = VoiceCommandFeedback(rawText, "AI Support", VoiceControlMode.AI_SUPPORT)
            askGeminiOrderQuestion(rawText)
            return
        }

        val actionSummary = when (intent) {
            RiderIntent.TriggerSos -> "SOS Emergency"
            RiderIntent.ConfirmYes -> "Confirmed Yes"
            RiderIntent.ConfirmNo -> "Cancelled"
            RiderIntent.UndoAction -> "Undo Auto-Accept"
            RiderIntent.AcceptOrder -> "Accept Order"
            RiderIntent.DeclineOrder -> "Decline Order"
            RiderIntent.MarkPickedUp -> "Marked Picked Up"
            RiderIntent.MarkDelivered -> "Mark Delivered"
            RiderIntent.ReadOrderBrief -> "Reading Order Brief"
            RiderIntent.StartNavigation -> "Starting Navigation"
            RiderIntent.OpenAiSupportMic -> "AI Support Mic"
            RiderIntent.LeavingHomeBriefing -> "Leaving Home Briefing"
            RiderIntent.CallCustomer -> "Calling Customer"
            is RiderIntent.QuickReply -> "Quick Reply"
            is RiderIntent.TranslateChatForCustomer -> "Translating Chat"
            RiderIntent.CheckCompetition -> "Competition Check"
            RiderIntent.PreRidePlan -> "Pre-Ride Status"
            RiderIntent.EarningsSummary -> "Earnings Summary"
            is RiderIntent.AskAiQuestion -> "AI Support Inquiry"
        }
        _lastVoiceCommand.value = VoiceCommandFeedback(rawText, actionSummary, VoiceControlMode.GENERAL)

        when (intent) {
            RiderIntent.TriggerSos -> {
                _pendingConfirmation.value = null
                triggerSosFlow()
            }
            RiderIntent.ConfirmYes -> confirmPendingVoiceAction()
            RiderIntent.ConfirmNo -> {
                val pending = _pendingConfirmation.value
                if (pending is PendingVoiceConfirmation.OrderActionConfirm &&
                    pending.targetStatus == OrderStatus.ACCEPTED
                ) {
                    // Saying "No" to "Accept? Say yes or no" cleanly declines the incoming order!
                    _pendingConfirmation.value = null
                    executeOrderActionConfirmed(RiderAppAction.DECLINE, OrderStatus.DECLINED)
                } else {
                    cancelPendingVoiceAction()
                }
            }
            RiderIntent.UndoAction -> undoAutoAccept()
            RiderIntent.AcceptOrder -> {
                val pending = _pendingConfirmation.value
                if (pending is PendingVoiceConfirmation.OrderActionConfirm &&
                    pending.targetStatus == OrderStatus.ACCEPTED
                ) {
                    confirmPendingVoiceAction()
                } else {
                    requestOrderActionConfirmation(RiderAppAction.ACCEPT, OrderStatus.ACCEPTED)
                }
            }
            RiderIntent.DeclineOrder -> {
                val pending = _pendingConfirmation.value
                if (pending is PendingVoiceConfirmation.OrderActionConfirm &&
                    (pending.targetStatus == OrderStatus.ACCEPTED || pending.targetStatus == OrderStatus.DECLINED)
                ) {
                    _pendingConfirmation.value = null
                    executeOrderActionConfirmed(RiderAppAction.DECLINE, OrderStatus.DECLINED)
                } else {
                    requestOrderActionConfirmation(RiderAppAction.DECLINE, OrderStatus.DECLINED)
                }
            }
            RiderIntent.MarkPickedUp -> executeOrderActionConfirmed(RiderAppAction.PICKED_UP, OrderStatus.PICKED_UP)
            RiderIntent.MarkDelivered -> requestOrderActionConfirmation(RiderAppAction.DELIVERED, OrderStatus.DELIVERED)
            RiderIntent.ReadOrderBrief -> {
                val order = activeOrder.value
                if (order != null) requestAiOrderBrief(order)
                else speakAndShow("No active order right now. Tap Test Order or wait for a live delivery alert.")
            }
            RiderIntent.StartNavigation -> startNavigationForActiveOrder()
            RiderIntent.OpenAiSupportMic -> {
                postBanner("AI Support mic ready — ask your question now.")
                toggleVoiceListening(VoiceControlMode.AI_SUPPORT)
            }
            RiderIntent.LeavingHomeBriefing -> startLeavingHomeBriefing(BriefingTriggerSource.VOICE_COMMAND)
            RiderIntent.CallCustomer -> triggerCustomerCallViaApp()
            is RiderIntent.QuickReply -> prepareQuickReplyWithConfirmation(intent.phraseId)
            is RiderIntent.TranslateChatForCustomer -> translateRiderMessageToCustomer(intent.riderMessage)
            RiderIntent.CheckCompetition -> evaluateOrderCompetition()
            RiderIntent.PreRidePlan -> speakPreRideStatus()
            RiderIntent.EarningsSummary -> requestEndOfDaySummary(speakAloud = true)
            is RiderIntent.AskAiQuestion -> askGeminiOrderQuestion(intent.question)
        }
    }

    /**
     * Always confirms Accept, Decline, and Delivered by voice before executing!
     */
    fun requestOrderActionConfirmation(appAction: RiderAppAction, targetStatus: OrderStatus) {
        val order = activeOrder.value
        if (order == null) {
            speakAndShow("No active order to ${appAction.displayLabel}.")
            return
        }
        vibrateShort()
        val prompt = when (targetStatus) {
            OrderStatus.ACCEPTED -> "Accept ${order.restaurantName} for ₹${order.netPayInr.roundToInt()} net? Say yes or no."
            OrderStatus.DECLINED -> "Decline this ${order.platformName} order? Say yes or no."
            OrderStatus.DELIVERED -> "Mark ${order.restaurantName} as delivered? Say yes or no."
            else -> "Confirm ${appAction.displayLabel}? Say yes or no."
        }
        val label = when (targetStatus) {
            OrderStatus.ACCEPTED -> "Confirm Accept"
            OrderStatus.DECLINED -> "Confirm Decline"
            OrderStatus.DELIVERED -> "Confirm Delivered"
            else -> "Confirm"
        }
        _pendingConfirmation.value = PendingVoiceConfirmation.OrderActionConfirm(
            appAction = appAction,
            targetStatus = targetStatus,
            spokenPrompt = prompt,
            buttonLabel = label
        )
        voiceEngine.speak(prompt, RiderLanguage.fromCode(profile.value.languageCode))
    }

    fun confirmPendingVoiceAction() {
        val pending = _pendingConfirmation.value ?: return
        _pendingConfirmation.value = null
        when (pending) {
            is PendingVoiceConfirmation.OrderActionConfirm -> {
                executeOrderActionConfirmed(pending.appAction, pending.targetStatus)
            }
            is PendingVoiceConfirmation.SendChatConfirm -> {
                dispatchConfirmedCustomerChat(pending.translatedCustomerText)
            }
        }
    }

    fun cancelPendingVoiceAction() {
        if (_pendingConfirmation.value == null) return
        _pendingConfirmation.value = null
        vibrateShort()
        speakAndShow("Cancelled. No action taken.")
    }

    fun executeOrderActionConfirmed(
        appAction: RiderAppAction,
        newStatus: OrderStatus,
        explicitOrder: OrderRecordEntity? = null
    ) {
        val order = explicitOrder ?: activeOrder.value
        vibrateShort()
        val adapter: DeliveryAppAdapter = if (order != null) {
            adapterRegistry.resolveForPackage(order.packageName, order.isSimulatedSample)
        } else {
            adapterRegistry.generic
        }

        val dispatchResult: ActionDispatchResult = when (appAction) {
            RiderAppAction.ACCEPT -> adapter.accept()
            RiderAppAction.DECLINE -> adapter.decline()
            RiderAppAction.PICKED_UP -> adapter.markPickedUp()
            RiderAppAction.DELIVERED -> adapter.markDelivered()
            RiderAppAction.CALL_CUSTOMER -> adapter.openCall()
            RiderAppAction.CHAT_CUSTOMER -> adapter.openChat()
        }

        if (order != null) {
            viewModelScope.launch {
                repository.updateOrderStatus(order.id, newStatus)
                if (newStatus == OrderStatus.DELIVERED && order.distanceKm > 0.0) {
                    val p = profile.value
                    repository.saveProfile(p.copy(odometerKm = p.odometerKm + order.distanceKm))
                }
            }
        }
        val lang = RiderLanguage.fromCode(profile.value.languageCode)
        val spokenConfirmation = if (dispatchResult.buttonNotFound) {
            dispatchResult.message
        } else {
            when (newStatus) {
                OrderStatus.ACCEPTED -> "Order accepted."
                OrderStatus.DECLINED -> "Order declined."
                OrderStatus.PICKED_UP -> "Marked as picked up. Ride safe."
                OrderStatus.DELIVERED -> "Order delivered. Earnings updated."
                OrderStatus.INCOMING -> "Order ready."
            }
        }
        postBanner(dispatchResult.message, isAlert = dispatchResult.buttonNotFound)
        voiceEngine.speak(spokenConfirmation, lang)
    }

    fun triggerCustomerCallViaApp() {
        vibrateShort()
        val order = activeOrder.value
        val adapter = if (order != null) {
            adapterRegistry.resolveForPackage(order.packageName, order.isSimulatedSample)
        } else {
            adapterRegistry.generic
        }
        val dispatch = adapter.openCall()
        val lang = RiderLanguage.fromCode(profile.value.languageCode)
        if (dispatch.buttonNotFound) {
            val alert = "I could not find the delivery app's Call button. Please tap Call in the app when safe — customer number stays masked."
            postBanner(alert, isAlert = true)
            voiceEngine.speak(alert, lang)
        } else {
            postBanner(dispatch.message)
            voiceEngine.speak("Opening masked call through the delivery app.", lang)
        }
    }

    fun prepareQuickReplyWithConfirmation(phraseId: String) {
        val lang = RiderLanguage.fromCode(profile.value.languageCode)
        val phrase = lang.quickReplies.firstOrNull { it.id == phraseId } ?: return
        vibrateShort()
        _translationState.update {
            it.copy(
                lastRiderOriginal = phrase.riderLabel,
                lastCustomerTranslated = phrase.customerMessage,
                errorMessage = null
            )
        }
        val prompt = "Send to customer: ${phrase.customerMessage}. Say yes to send or no to cancel."
        _pendingConfirmation.value = PendingVoiceConfirmation.SendChatConfirm(
            translatedCustomerText = phrase.customerMessage,
            spokenPrompt = prompt,
            buttonLabel = "Send Message"
        )
        voiceEngine.speak(prompt, lang)
    }

    private fun dispatchConfirmedCustomerChat(translatedMessage: String) {
        vibrateShort()
        val order = activeOrder.value
        val adapter = if (order != null) {
            adapterRegistry.resolveForPackage(order.packageName, order.isSimulatedSample)
        } else {
            adapterRegistry.generic
        }
        adapter.openChat()
        val sendResult = adapter.sendChat(translatedMessage)
        val lang = RiderLanguage.fromCode(profile.value.languageCode)
        if (sendResult.buttonNotFound) {
            val msg = "I could not find the delivery app's Chat Send button. Please tap Chat and send: $translatedMessage"
            postBanner(msg, isAlert = true)
            voiceEngine.speak("I could not find the Chat Send button. Please tap it when safe.", lang)
        } else {
            postBanner(sendResult.message)
            voiceEngine.speak("Message sent to customer.", lang)
        }
    }

    fun askGeminiOrderQuestion(question: String) {
        if (question.isBlank()) return
        val lang = RiderLanguage.fromCode(profile.value.languageCode)
        viewModelScope.launch {
            aiService.streamOrderQuestion(
                order = activeOrder.value,
                profile = profile.value,
                question = question,
                language = lang
            ).collect { state ->
                _aiState.value = state
                when (state) {
                    is AiResponseState.Success -> voiceEngine.speak(state.text, lang)
                    is AiResponseState.Error -> state.offlineFallbackText?.let { voiceEngine.speak(it, lang) }
                    else -> Unit
                }
            }
        }
    }

    fun requestAiOrderBrief(order: OrderRecordEntity? = activeOrder.value) {
        if (order == null) return
        val lang = RiderLanguage.fromCode(profile.value.languageCode)
        viewModelScope.launch {
            _aiState.value = AiResponseState.Loading
            val result = aiService.generateOrderBrief(order, profile.value, lang)
            _aiState.value = result
            when (result) {
                is AiResponseState.Success -> voiceEngine.speak(result.text, lang)
                is AiResponseState.Error -> result.offlineFallbackText?.let { voiceEngine.speak(it, lang) }
                else -> Unit
            }
        }
    }

    fun evaluateOrderCompetition() {
        val order = activeOrder.value ?: return
        val assessment = computeDeterministicCompetition(order, profile.value)
        _competitionAssessment.value = assessment
        val lang = RiderLanguage.fromCode(profile.value.languageCode)

        // Decision is already computed offline; Gemini generates only the spoken explanation.
        viewModelScope.launch {
            _aiState.value = AiResponseState.Loading
            val result = aiService.explainCompetitionResult(order, assessment, lang)
            _aiState.value = result
            when (result) {
                is AiResponseState.Success -> voiceEngine.speak(result.text, lang)
                is AiResponseState.Error -> voiceEngine.speak(assessment.offlineSummary, lang)
                else -> Unit
            }
        }
    }

    private fun computeDeterministicCompetition(
        order: OrderRecordEntity,
        p: RiderProfileEntity
    ): CompetitionAssessment {
        val estPickupKm = (order.distanceKm * 0.30).coerceIn(0.4, 3.5)
        return CompetitionScorer.evaluate(
            netPayInr = order.netPayInr,
            totalDistanceKm = order.distanceKm,
            pickupDistanceKm = estPickupKm,
            estimatedMinutes = order.estimatedMinutes,
            trafficLevel = order.trafficLevel,
            competingRidersCount = order.competingRidersCount,
            minTargetNetPayInr = p.autoAcceptMinNetPayInr
        )
    }

    fun translateRiderMessageToCustomer(riderMessage: String) {
        if (riderMessage.isBlank()) return
        val lang = RiderLanguage.fromCode(profile.value.languageCode)
        viewModelScope.launch {
            _translationState.update {
                it.copy(lastRiderOriginal = riderMessage, isTranslating = true, errorMessage = null)
            }
            when (val result = aiService.translateRiderMessageForCustomer(riderMessage, lang)) {
                is AiResponseState.Success -> {
                    _translationState.update {
                        it.copy(lastCustomerTranslated = result.text, isTranslating = false)
                    }
                    // Read back translated message and ask confirmation before sending!
                    val prompt = "Translated message: ${result.text}. Say yes to send to customer, or no to cancel."
                    _pendingConfirmation.value = PendingVoiceConfirmation.SendChatConfirm(
                        translatedCustomerText = result.text,
                        spokenPrompt = prompt,
                        buttonLabel = "Send to Customer"
                    )
                    voiceEngine.speak(prompt, lang)
                }
                is AiResponseState.Error -> {
                    _translationState.update {
                        it.copy(
                            lastCustomerTranslated = result.offlineFallbackText.orEmpty(),
                            isTranslating = false,
                            errorMessage = result.message
                        )
                    }
                }
                else -> Unit
            }
        }
    }

    fun translateCustomerReplyAloud(customerMessage: String) {
        if (customerMessage.isBlank()) return
        val lang = RiderLanguage.fromCode(profile.value.languageCode)
        val eta = activeOrder.value?.estimatedMinutes ?: 10
        _lastClassifiedChat.value = CustomerMessageClassifier.classify(customerMessage, eta)
        activeOrder.value?.let { order ->
            viewModelScope.launch { repository.updateCustomerMessage(order.id, customerMessage) }
        }
        viewModelScope.launch {
            _translationState.update {
                it.copy(lastCustomerOriginal = customerMessage, isTranslating = true, errorMessage = null)
            }
            when (val result = aiService.translateCustomerReplyForRider(customerMessage, lang)) {
                is AiResponseState.Success -> {
                    _translationState.update {
                        it.copy(lastRiderTranslatedBack = result.text, isTranslating = false)
                    }
                    voiceEngine.speak(result.text, lang)
                }
                is AiResponseState.Error -> {
                    val fallback = result.offlineFallbackText ?: customerMessage
                    _translationState.update {
                        it.copy(
                            lastRiderTranslatedBack = fallback,
                            isTranslating = false,
                            errorMessage = result.message
                        )
                    }
                    voiceEngine.speak(fallback, lang)
                }
                else -> Unit
            }
        }
    }

    fun sendSuggestedCustomerReply() {
        val suggestion = _lastClassifiedChat.value?.suggestedReplyText ?: return
        val lang = RiderLanguage.fromCode(profile.value.languageCode)
        vibrateShort()
        val prompt = "Send suggested reply to customer: $suggestion. Say yes to send or no to cancel."
        _pendingConfirmation.value = PendingVoiceConfirmation.SendChatConfirm(
            translatedCustomerText = suggestion,
            spokenPrompt = prompt,
            buttonLabel = "Send Reply"
        )
        voiceEngine.speak(prompt, lang)
    }

    fun requestEndOfDaySummary(speakAloud: Boolean = true) {
        val lang = RiderLanguage.fromCode(profile.value.languageCode)
        viewModelScope.launch {
            _eodAiState.value = AiResponseState.Loading
            val result = aiService.generateEndOfDaySummary(todayEarnings.value, profile.value, lang)
            _eodAiState.value = result
            if (speakAloud) {
                when (result) {
                    is AiResponseState.Success -> voiceEngine.speak(result.text, lang)
                    is AiResponseState.Error -> result.offlineFallbackText?.let { voiceEngine.speak(it, lang) }
                    else -> Unit
                }
            }
        }
    }

    fun speakPreRideStatus() {
        val battery = telemetryProvider.readBatteryTelemetry()
        _batteryTelemetry.value = battery
        val p = profile.value
        val rangeKm = VehicleEconomics.calculateRemainingRangeKm(
            tankCapacityUnits = p.tankCapacityUnits,
            currentFuelPercent = p.currentFuelPercent,
            mileageKmPerUnit = p.mileageKmPerUnit
        ).roundToInt()
        val weather = _weatherSnapshot.value
        val weatherNote = weather?.alertMessage ?: if (weather?.isLive == true) {
            "Weather is ${weather.conditionLabel} at ${weather.temperatureC.roundToInt()} degrees."
        } else {
            "Check skies before riding."
        }
        val msg = "Battery ${battery.levelPercent} percent. Fuel range about $rangeKm kilometers. $weatherNote"
        speakAndShow(msg)
    }

    fun triggerSosFlow() {
        vibrateSos()
        _sosDialogVisible.value = true
        voiceEngine.speak(
            "SOS emergency panel opened. Tap Dial Emergency or Send Location SMS.",
            RiderLanguage.fromCode(profile.value.languageCode)
        )
    }

    fun dismissSosDialog() {
        _sosDialogVisible.value = false
    }

    fun launchSosDialer(context: Context) {
        val number = profile.value.sosContactPhone.ifBlank { "112" }
        val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$number")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    fun launchSosSms(context: Context) {
        val number = profile.value.sosContactPhone.ifBlank { "112" }
        val p = profile.value
        val body = "EMERGENCY SOS from Rider Bol: ${p.name.ifBlank { "Delivery Rider" }} needs immediate help near ${p.cityName}. Active status: ${activeOrder.value?.platformName ?: "On Shift"}."
        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$number")).apply {
            putExtra("sms_body", body)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    private fun speakAndShow(message: String) {
        postBanner(message)
        voiceEngine.speak(message, RiderLanguage.fromCode(profile.value.languageCode))
    }

    fun postBanner(text: String, isAlert: Boolean = false) {
        _statusBanner.value = CockpitBannerMessage(text, isAlert)
    }

    fun dismissBanner() {
        _statusBanner.value = null
    }

    private fun vibrateShort() {
        runCatching {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (appContext.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                appContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            vibrator?.vibrate(VibrationEffect.createOneShot(45L, VibrationEffect.DEFAULT_AMPLITUDE))
        }
    }

    private fun vibrateSos() {
        runCatching {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (appContext.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                appContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            vibrator?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 180, 100, 180, 100, 250), -1))
        }
    }

    // =========================================================================
    // Wispr Flow Full-Screen Voice Co-Pilot & Hands-Free Voice Setup
    // =========================================================================

    fun startHandsFreeVoiceSetup(language: RiderLanguage = RiderLanguage.fromCode(profile.value.languageCode)) {
        vibrateShort()
        voiceEngine.setLanguage(language)
        viewModelScope.launch {
            val current = profile.value
            if (current.languageCode != language.code) {
                repository.saveProfile(current.copy(languageCode = language.code))
            }
        }
        _wisprOverlayState.value = WisprVoiceOverlayState(
            visible = true,
            isOnboardingSetup = true,
            setupStep = VoiceSetupStep.ASK_NAME,
            assistantPrompt = "Namaste! What is your name?",
            capturedName = profile.value.name,
            capturedCity = profile.value.cityName,
            capturedAssistantName = profile.value.assistantName
        )
        askCurrentVoiceSetupStep(language)
    }

    private fun askCurrentVoiceSetupStep(language: RiderLanguage) {
        val current = _wisprOverlayState.value
        if (!current.visible || !current.isOnboardingSetup) return

        when (current.setupStep) {
            VoiceSetupStep.ASK_NAME -> {
                val prompt = "Namaste! I am your Rider Bol voice co-pilot. What is your name?"
                _wisprOverlayState.update { it.copy(assistantPrompt = prompt) }
                voiceEngine.speak(prompt, language) {
                    listenForVoiceSetupAnswer(language)
                }
            }
            VoiceSetupStep.ASK_CITY -> {
                val riderName = current.capturedName.ifBlank { "Rider" }
                val prompt = "Nice to meet you $riderName! Which city do you ride in?"
                _wisprOverlayState.update { it.copy(assistantPrompt = prompt) }
                voiceEngine.speak(prompt, language) {
                    listenForVoiceSetupAnswer(language)
                }
            }
            VoiceSetupStep.ASK_ASSISTANT_NAME -> {
                val city = current.capturedCity.ifBlank { "Bengaluru" }
                val prompt = "Great, $city! What name would you like to call me? For example Diya, Kavya, or Rider Bol."
                _wisprOverlayState.update { it.copy(assistantPrompt = prompt) }
                voiceEngine.speak(prompt, language) {
                    listenForVoiceSetupAnswer(language)
                }
            }
            VoiceSetupStep.COMPLETE -> {
                val finalName = current.capturedName.trim().ifBlank { profile.value.name.ifBlank { "Rider" } }
                val spokenCity = current.capturedCity.trim().ifBlank { "Bengaluru" }
                val matchedCity = IndianCityFuelTable.findByCityName(spokenCity)
                val finalWakeName = current.capturedAssistantName.trim().ifBlank { "Diya" }
                viewModelScope.launch {
                    val p = profile.value
                    val fuelType = FuelType.fromName(p.fuelType)
                    val fuelPrice = matchedCity.priceFor(fuelType)
                    repository.saveProfile(
                        p.copy(
                            name = finalName,
                            cityName = matchedCity.city,
                            fuelPricePerUnit = fuelPrice,
                            assistantName = finalWakeName,
                            languageCode = language.code,
                            hasCompletedIntro = true
                        )
                    )
                    _cityDetectionNote.value = "Voice Setup (${matchedCity.city}) • approx. ${IndianCityFuelTable.APPROXIMATE_PRICE_AS_OF}"
                    val donePrompt = "All set $finalName! Say Hey $finalWakeName anytime while riding."
                    _wisprOverlayState.update {
                        it.copy(
                            assistantPrompt = donePrompt,
                            capturedName = finalName,
                            capturedCity = matchedCity.city,
                            capturedAssistantName = finalWakeName
                        )
                    }
                    voiceEngine.speak(donePrompt, language) {
                        viewModelScope.launch {
                            delay(900L)
                            if (_wisprOverlayState.value.setupStep == VoiceSetupStep.COMPLETE) {
                                _wisprOverlayState.update { it.copy(visible = false) }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun listenForVoiceSetupAnswer(language: RiderLanguage) {
        if (!_wisprOverlayState.value.visible) return
        voiceEngine.startListening(language) { spoken ->
            handleVoiceSetupTranscript(spoken, language)
        }
    }

    private fun handleVoiceSetupTranscript(spoken: String, language: RiderLanguage) {
        val cleaned = spoken.trim()
        val state = _wisprOverlayState.value
        if (!state.visible || !state.isOnboardingSetup) return

        if (cleaned.isBlank()) {
            askCurrentVoiceSetupStep(language)
            return
        }

        val lower = cleaned.lowercase()
        if (lower in listOf("skip", "next", "leave it", "pass")) {
            skipVoiceSetupStep()
            return
        }

        when (state.setupStep) {
            VoiceSetupStep.ASK_NAME -> {
                val extractedName = cleaned
                    .replace(Regex("(?i)^(my name is|i am|this is|call me|naam|mera naam)\\s+"), "")
                    .trim()
                    .split(Regex("\\s+"))
                    .take(2)
                    .joinToString(" ") { part -> part.replaceFirstChar { it.uppercase() } }
                    .ifBlank { "Rider" }
                _wisprOverlayState.update {
                    it.copy(
                        capturedName = extractedName,
                        setupStep = VoiceSetupStep.ASK_CITY
                    )
                }
                askCurrentVoiceSetupStep(language)
            }
            VoiceSetupStep.ASK_CITY -> {
                val extractedCity = cleaned
                    .replace(Regex("(?i)^(i live in|i am in|i ride in|city is|from|in)\\s+"), "")
                    .trim()
                val matched = IndianCityFuelTable.findByCityName(extractedCity)
                val cityLabel = if (extractedCity.isNotBlank() &&
                    !matched.city.equals("Bengaluru", ignoreCase = true)
                ) {
                    matched.city
                } else if (extractedCity.contains("bengaluru", ignoreCase = true) ||
                    extractedCity.contains("bangalore", ignoreCase = true)
                ) {
                    "Bengaluru"
                } else {
                    extractedCity.split(Regex("\\s+")).take(2)
                        .joinToString(" ") { part -> part.replaceFirstChar { it.uppercase() } }
                        .ifBlank { "Bengaluru" }
                }
                _wisprOverlayState.update {
                    it.copy(
                        capturedCity = cityLabel,
                        setupStep = VoiceSetupStep.ASK_ASSISTANT_NAME
                    )
                }
                askCurrentVoiceSetupStep(language)
            }
            VoiceSetupStep.ASK_ASSISTANT_NAME -> {
                val extractedWake = cleaned
                    .replace(Regex("(?i)^(call you|your name is|name is|hey|ok|okay)\\s+"), "")
                    .trim()
                    .split(Regex("\\s+"))
                    .take(2)
                    .joinToString(" ") { part -> part.replaceFirstChar { it.uppercase() } }
                    .ifBlank { "Diya" }
                _wisprOverlayState.update {
                    it.copy(
                        capturedAssistantName = extractedWake,
                        setupStep = VoiceSetupStep.COMPLETE
                    )
                }
                askCurrentVoiceSetupStep(language)
            }
            VoiceSetupStep.COMPLETE -> {
                closeWisprOverlay()
            }
        }
    }

    fun openWisprLiveCopilot() {
        vibrateShort()
        val p = profile.value
        val lang = RiderLanguage.fromCode(p.languageCode)
        val wakeName = p.assistantName.ifBlank { "Diya" }
        _wisprOverlayState.value = WisprVoiceOverlayState(
            visible = true,
            isOnboardingSetup = false,
            assistantPrompt = "$wakeName is listening…"
        )
        voiceEngine.speak("Yes, I'm listening.", lang) {
            listenInWisprLiveMode(lang)
        }
    }

    private fun listenInWisprLiveMode(language: RiderLanguage) {
        val state = _wisprOverlayState.value
        if (!state.visible || state.isOnboardingSetup) return
        voiceEngine.startListening(language) { spoken ->
            val trimmed = spoken.trim()
            val lower = trimmed.lowercase()
            if (lower in listOf("done", "close", "stop", "exit", "cancel", "back", "bye")) {
                closeWisprOverlay()
                return@startListening
            }
            if (trimmed.isNotBlank()) {
                _wisprOverlayState.update { it.copy(assistantPrompt = "Heard: \"$trimmed\"") }
                handleSpokenCommand(trimmed)
            } else {
                _wisprOverlayState.update { it.copy(assistantPrompt = "Tap the orb or speak again") }
            }
        }
    }

    fun handleWisprOrbTap() {
        val state = _wisprOverlayState.value
        if (!state.visible) return
        val lang = RiderLanguage.fromCode(profile.value.languageCode)
        if (voiceState.value == VoiceState.LISTENING) {
            voiceEngine.stopListening()
            return
        }
        if (voiceState.value == VoiceState.SPEAKING) {
            voiceEngine.stopSpeaking()
        }
        if (state.isOnboardingSetup) {
            listenForVoiceSetupAnswer(lang)
        } else {
            listenInWisprLiveMode(lang)
        }
    }

    fun skipVoiceSetupStep() {
        val state = _wisprOverlayState.value
        if (!state.visible || !state.isOnboardingSetup) return
        val lang = RiderLanguage.fromCode(profile.value.languageCode)
        voiceEngine.stopSpeaking()
        voiceEngine.stopListening()
        val nextStep = when (state.setupStep) {
            VoiceSetupStep.ASK_NAME -> VoiceSetupStep.ASK_CITY
            VoiceSetupStep.ASK_CITY -> VoiceSetupStep.ASK_ASSISTANT_NAME
            VoiceSetupStep.ASK_ASSISTANT_NAME -> VoiceSetupStep.COMPLETE
            VoiceSetupStep.COMPLETE -> {
                closeWisprOverlay()
                return
            }
        }
        _wisprOverlayState.update { it.copy(setupStep = nextStep) }
        askCurrentVoiceSetupStep(lang)
    }

    fun closeWisprOverlay() {
        voiceEngine.stopSpeaking()
        voiceEngine.stopListening()
        _wisprOverlayState.update { it.copy(visible = false) }
    }

    override fun onCleared() {
        super.onCleared()
        undoTimerJob?.cancel()
        voiceEngine.release()
    }
}
