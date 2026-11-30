package com.example.ui

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import androidx.core.content.ContextCompat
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
import com.example.connector.LiveDeliveryScreenContext
import com.example.connector.LiveNavigationHelper
import com.example.connector.RiderAppAction
import com.example.connector.Tier1NotificationActionHelper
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
import com.example.core.VehicleMode
import com.example.data.DailyEarningsSummary
import com.example.data.InspectorLogEntity
import com.example.data.OrderRecordEntity
import com.example.data.OrderStatus
import com.example.data.OrderWithFullDetails
import com.example.data.RiderDatabase
import com.example.data.RiderProfileEntity
import com.example.data.RiderRepository
import com.example.earnings.RiderSupportTicket
import com.example.earnings.SupportTicketCategory
import com.example.earnings.SupportTicketStatus
import com.example.cloud.CloudShiftReport
import com.example.cloud.FirestoreRiderRepository
import com.example.orderbrief.AvailableDeliveriesBriefing
import com.example.orderbrief.DeliveryMilestoneStage
import com.example.orderbrief.MilestonePermissionPrompt
import com.example.orderbrief.MultiOrderAndShiftLedger
import com.example.orderbrief.OrderRankingStrategy
import com.example.orderbrief.RankedOrderOffer
import com.example.orderbrief.RideLifecycleManager
import com.example.orderbrief.RideLifecycleSnapshot
import com.example.orderbrief.RideMilestoneEngine
import com.example.orderbrief.RideStage
import com.example.orderbrief.ShiftLedgerReport
import com.example.orderbrief.ShiftLossEntry
import com.example.routing.AlternateRouteOption
import com.example.routing.GeoPointData
import com.example.routing.GoogleRoutesProvider
import com.example.routing.OsrmRouteProvider
import com.example.routing.RouteProvider
import com.example.routing.RouteSummary
import com.example.telemetry.BatteryTelemetry
import com.example.telemetry.DeviceTelemetryProvider
import com.example.telemetry.WeatherSnapshot
import com.example.overlay.FloatingCopilotOverlayService
import com.example.overlay.FloatingOverlayCommand
import com.example.ui.components.VoiceSetupStep
import com.example.ui.components.WisprVoiceOverlayState
import com.example.voice.AiResponseState
import com.example.voice.AiShiftCoachInsight
import com.example.voice.ContinuousVoiceEvent
import com.example.voice.ContinuousVoiceMode
import com.example.voice.CopilotChatTurn
import com.example.voice.GeminiFallbackClient
import com.example.voice.IntentPhraseBank
import com.example.voice.RiderAiModelMode
import com.example.voice.RiderAiService
import com.example.voice.RiderAudioRecorder
import com.example.voice.RiderIntent
import com.example.voice.RiderIntentRouter
import com.example.voice.ShiftCoachUiState
import com.example.voice.VoiceEngine
import com.example.voice.VoiceForegroundService
import com.example.voice.VoiceState
import com.example.voice.WakeWordMatcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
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
    val accessibilityEnabled: Boolean = false,
    val overlayEnabled: Boolean = false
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
    private val firestoreRepo = FirestoreRiderRepository(appContext)
    private val audioRecorder = RiderAudioRecorder(appContext)
    private val telemetryProvider = DeviceTelemetryProvider(appContext)
    private val aiService = RiderAiService()
    private val geminiFallbackClient = GeminiFallbackClient()
    private val voiceEngine = VoiceEngine(appContext)
    private val intentRouter = RiderIntentRouter.fromAssets(appContext)
    private val osrmRouteProvider = OsrmRouteProvider()
    private val routeProvider: RouteProvider = GoogleRoutesProvider(osrmRouteProvider)
    private val geofenceManager = HomeGeofenceManager(appContext)
    val adapterRegistry = AdapterRegistry(appContext)

    val profile: StateFlow<RiderProfileEntity> = repository.profileFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), RiderProfileEntity())

    val activeOrder: StateFlow<OrderRecordEntity?> = repository.activeOrderFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val activeOrderWithDetails: StateFlow<OrderWithFullDetails?> = repository.activeOrderWithDetailsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val allOrders: StateFlow<List<OrderRecordEntity>> = repository.allOrdersFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allOrdersWithDetails: StateFlow<List<OrderWithFullDetails>> = repository.allOrdersWithDetailsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val liveScreenContext: StateFlow<LiveDeliveryScreenContext?> = ConnectorRuntimeBridge.liveScreenContext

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

    private val _shiftCoachState = MutableStateFlow<ShiftCoachUiState>(ShiftCoachUiState.Idle)
    val shiftCoachState: StateFlow<ShiftCoachUiState> = _shiftCoachState.asStateFlow()

    private val _copilotHistory = MutableStateFlow<List<CopilotChatTurn>>(emptyList())
    val copilotHistory: StateFlow<List<CopilotChatTurn>> = _copilotHistory.asStateFlow()

    private val _rankingStrategy = MutableStateFlow(OrderRankingStrategy.BEST_PROFIT)
    val rankingStrategy: StateFlow<OrderRankingStrategy> = _rankingStrategy.asStateFlow()

    private val _briefSpokenOrderId = MutableStateFlow<Long?>(null)

    private val _shiftLossEntries = MutableStateFlow<List<ShiftLossEntry>>(emptyList())

    private val _supportTickets = MutableStateFlow<List<RiderSupportTicket>>(emptyList())
    val supportTickets: StateFlow<List<RiderSupportTicket>> = _supportTickets.asStateFlow()

    val rankedOffers: StateFlow<List<RankedOrderOffer>> = combine(
        allOrders,
        _rankingStrategy,
        profile
    ) { orders, strategy, p ->
        val activeQueue = orders.filter { order ->
            val st = OrderStatus.fromName(order.status)
            st == OrderStatus.INCOMING || st == OrderStatus.ACCEPTED || st == OrderStatus.PICKED_UP
        }
        MultiOrderAndShiftLedger.rankOffers(activeQueue, strategy, p)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val rideLifecycle: StateFlow<RideLifecycleSnapshot> = combine(
        activeOrder,
        profile,
        _briefSpokenOrderId
    ) { order, p, spokenId ->
        val lang = RiderLanguage.fromCode(p.languageCode)
        val stage = RideLifecycleManager.deriveStage(
            order = order,
            isBriefSpoken = order != null && order.id == spokenId
        )
        RideLifecycleManager.buildSnapshot(
            order = order,
            profile = p,
            language = lang,
            overrideStage = stage
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        RideLifecycleManager.buildSnapshot(null, RiderProfileEntity(), RiderLanguage.ENGLISH)
    )

    val shiftLedger: StateFlow<ShiftLedgerReport> = combine(
        allOrders,
        _shiftLossEntries,
        profile
    ) { orders, losses, p ->
        MultiOrderAndShiftLedger.buildShiftLedgerReport(orders, losses, p)
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        MultiOrderAndShiftLedger.buildShiftLedgerReport(emptyList(), emptyList())
    )

    private val _activeMilestonePrompt = MutableStateFlow<MilestonePermissionPrompt?>(null)
    val activeMilestonePrompt: StateFlow<MilestonePermissionPrompt?> = _activeMilestonePrompt.asStateFlow()

    private val _availableDeliveriesBriefing = MutableStateFlow<AvailableDeliveriesBriefing?>(null)
    val availableDeliveriesBriefing: StateFlow<AvailableDeliveriesBriefing?> = _availableDeliveriesBriefing.asStateFlow()

    private val _alternateRoutes = MutableStateFlow<List<AlternateRouteOption>>(emptyList())
    val alternateRoutes: StateFlow<List<AlternateRouteOption>> = _alternateRoutes.asStateFlow()

    private val _isAlternateRoutesLoading = MutableStateFlow(false)
    val isAlternateRoutesLoading: StateFlow<Boolean> = _isAlternateRoutesLoading.asStateFlow()

    private val _aiModelMode = MutableStateFlow(RiderAiModelMode.STANDARD_GROUNDED)
    val aiModelMode: StateFlow<RiderAiModelMode> = _aiModelMode.asStateFlow()

    private val _isRecordingAudioNote = MutableStateFlow(false)
    val isRecordingAudioNote: StateFlow<Boolean> = _isRecordingAudioNote.asStateFlow()

    private val _audioTranscriptState = MutableStateFlow<AiResponseState>(AiResponseState.Idle)
    val audioTranscriptState: StateFlow<AiResponseState> = _audioTranscriptState.asStateFlow()

    private val _savedCloudShiftReports = MutableStateFlow<List<CloudShiftReport>>(emptyList())
    val savedCloudShiftReports: StateFlow<List<CloudShiftReport>> = _savedCloudShiftReports.asStateFlow()

    private val _isSavingShiftToCloud = MutableStateFlow(false)
    val isSavingShiftToCloud: StateFlow<Boolean> = _isSavingShiftToCloud.asStateFlow()

    private val _lastCloudShiftSaveMessage = MutableStateFlow<String?>(null)
    val lastCloudShiftSaveMessage: StateFlow<String?> = _lastCloudShiftSaveMessage.asStateFlow()

    private var cloudShiftReportsJob: Job? = null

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

    private val _customerLanguage = MutableStateFlow(RiderLanguage.ENGLISH)
    val customerLanguage: StateFlow<RiderLanguage> = _customerLanguage.asStateFlow()

    private val _isCustomerVoiceListening = MutableStateFlow(false)
    val isCustomerVoiceListening: StateFlow<Boolean> = _isCustomerVoiceListening.asStateFlow()

    private val _isRiderReplyVoiceListening = MutableStateFlow(false)
    val isRiderReplyVoiceListening: StateFlow<Boolean> = _isRiderReplyVoiceListening.asStateFlow()

    val activeDeliveryAppLabel: StateFlow<String?> = ConnectorRuntimeBridge.activeDeliveryAppLabel
    val activeDeliveryAppPackage: StateFlow<String?> = ConnectorRuntimeBridge.activeDeliveryAppPackage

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
        // Part 3: VoiceEngine atomically manages TTS & manual mic gates on its background worker.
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
                VoiceForegroundService.updateVoiceMatchCalibration(
                    voiceMatchEnabled = p.voiceMatchEnabled,
                    roadNoiseSuppressionLevel = p.roadNoiseSuppressionLevel,
                    floorRms = p.calibratedVoiceFloorRms,
                    zcrMin = p.calibratedVoiceZcrMin,
                    zcrMax = p.calibratedVoiceZcrMax
                )
                FloatingCopilotOverlayService.updateStatus(
                    context = appContext,
                    assistantName = p.assistantName.ifBlank { WakeWordMatcher.DEFAULT_WAKE_NAME },
                    statusLine = summary.ifBlank { "Say \"${p.assistantName.ifBlank { WakeWordMatcher.DEFAULT_WAKE_NAME }}\"" }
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
                            spokenText = event.assistantName,
                            actionSummary = "Listening",
                            mode = VoiceControlMode.GENERAL
                        )
                        postBanner("${event.assistantName} is listening — go ahead.")
                        FloatingCopilotOverlayService.updateStatus(
                            context = appContext,
                            statusLine = "Listening in ${lang.nativeName}…"
                        )
                        val humanGreeting = when (lang) {
                            RiderLanguage.HINDI -> "हां बोलिए, सुन रहा हूं।"
                            RiderLanguage.KANNADA -> "ಹೌದು ಹೇಳಿ, ಕೇಳುತ್ತಿದ್ದೇನೆ."
                            RiderLanguage.TAMIL -> "சொல்லுங்க, கேட்கிறேன்."
                            RiderLanguage.TELUGU -> "చెప్పండి, వింటున్నాను."
                            RiderLanguage.MALAYALAM -> "പറയൂ, ഞാൻ കേൾക്കുന്നു."
                            RiderLanguage.MARATHI -> "हो बोला, ऐकतोय."
                            else -> "Hey, I'm here — go ahead."
                        }
                        voiceEngine.speak(humanGreeting, lang) {
                            VoiceForegroundService.armImmediateFollowUp(appContext)
                        }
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
        // Part 7: Handle actions tapped on the Floating Overlay HUD displayed over connected delivery apps.
        viewModelScope.launch {
            FloatingCopilotOverlayService.commands.collect { cmd ->
                when (cmd) {
                    FloatingOverlayCommand.OPEN_MIC -> toggleVoiceListening(VoiceControlMode.GENERAL)
                    FloatingOverlayCommand.ACCEPT_ORDER -> {
                        _pendingConfirmation.value = null
                        executeOrderActionConfirmed(RiderAppAction.ACCEPT, OrderStatus.ACCEPTED)
                    }
                    FloatingOverlayCommand.DECLINE_ORDER -> {
                        _pendingConfirmation.value = null
                        executeOrderActionConfirmed(RiderAppAction.DECLINE, OrderStatus.DECLINED)
                    }
                    FloatingOverlayCommand.TODAY_ANALYSIS -> analyzeTodayForRider()
                    FloatingOverlayCommand.TRANSLATE_CUSTOMER -> listenToCustomerAndTranslateToRider()
                    FloatingOverlayCommand.OPEN_APP -> Unit
                }
            }
        }
        // Part 8: Report deferred Accessibility action results after switching back to Blinkit/delivery app.
        viewModelScope.launch {
            ConnectorRuntimeBridge.deferredActionResults.collect { result ->
                postBanner(result.message, isAlert = result.buttonNotFound)
                val lang = RiderLanguage.fromCode(profile.value.languageCode)
                if (!result.buttonNotFound) {
                    voiceEngine.speak(result.message, lang)
                } else {
                    voiceEngine.speak("Please tap the button on screen when safe.", lang)
                }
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
            accessibilityEnabled = ConnectorStatusHelper.isAccessibilityServiceEnabled(appContext),
            overlayEnabled = ConnectorStatusHelper.isOverlayPermissionGranted(appContext)
        )
    }

    /**
     * Automatically starts continuous wake-word listening once microphone permission is granted
     * so calling "Rider Bol" (or the rider's custom wake name) works without tapping anything.
     */
    fun ensureAutoHandsFreeMicStarted() {
        val p = profile.value
        if (!p.wakeWordEnabled) return
        val mode = VoiceForegroundService.continuousMode.value
        val needsStart = !VoiceForegroundService.isRunning.value ||
            mode == ContinuousVoiceMode.STOPPED ||
            mode == ContinuousVoiceMode.UNAVAILABLE
        if (!needsStart) return
        val hasMic = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (hasMic) {
            setVoiceForegroundEnabled(true)
        }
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
        val currentProfile = profile.value
        val lang = RiderLanguage.fromCode(currentProfile.languageCode)
        vibrateShort()

        val pickupText = buildString {
            append(order.restaurantName.trim())
            val addr = order.pickupArea.trim()
            if (addr.isNotBlank() &&
                !addr.equals(order.restaurantName.trim(), ignoreCase = true) &&
                !addr.startsWith("Pickup on ", ignoreCase = true)
            ) {
                append(", ").append(addr)
            }
        }
        val dropText = order.dropArea.trim().takeIf {
            it.isNotBlank() && !it.equals("Nearby drop area", ignoreCase = true)
        }
        val locationPart = if (dropText != null) {
            "Pickup from $pickupText. Drop at $dropText."
        } else {
            "Pickup from $pickupText."
        }
        val shortBrief = "New ${order.platformName} order. $locationPart " +
            "${String.format("%.1f", order.distanceKm)} km, about ${order.estimatedMinutes} minutes. " +
            "Pay ₹${order.grossPayInr.roundToInt()}, fuel ₹${order.fuelCostInr.roundToInt()}, " +
            "net ₹${order.netPayInr.roundToInt()} after fuel. Say Accept or Skip."

        _pendingConfirmation.value = PendingVoiceConfirmation.OrderActionConfirm(
            appAction = RiderAppAction.ACCEPT,
            targetStatus = OrderStatus.ACCEPTED,
            spokenPrompt = shortBrief,
            buttonLabel = "Confirm Accept"
        )
        postBanner(
            "${order.platformName}: $pickupText" +
                (if (dropText != null) " → $dropText" else "") +
                " • ₹${order.netPayInr.roundToInt()} net (${String.format("%.1f", order.distanceKm)} km)"
        )
        speakAiResponseAndAutoListen(shortBrief, lang, expectFollowUp = true)

        // Sync to cloud and geocode Store pickup + Customer drop addresses so the map shows real pins & route
        viewModelScope.launch {
            firestoreRepo.syncOrderRecord(order)

            var updated = order
            val anchor = LeavingHomeBriefingEngine.resolveHomePoint(currentProfile)
            if (updated.pickupLat == 0.0 && updated.pickupLon == 0.0) {
                val pickupQuery = updated.pickupArea.takeIf {
                    it.isNotBlank() && !it.startsWith("Pickup on ", ignoreCase = true)
                } ?: updated.restaurantName
                val pickupGeo = telemetryProvider.geocodeAddress(
                    rawQuery = pickupQuery,
                    cityHint = currentProfile.cityName,
                    anchorLat = anchor.lat,
                    anchorLon = anchor.lon
                )
                if (pickupGeo != null) {
                    updated = updated.copy(pickupLat = pickupGeo.lat, pickupLon = pickupGeo.lon)
                }
            }
            if (updated.dropLat == 0.0 && updated.dropLon == 0.0 && dropText != null) {
                val dropGeo = telemetryProvider.geocodeAddress(
                    rawQuery = dropText,
                    cityHint = currentProfile.cityName,
                    anchorLat = if (updated.pickupLat != 0.0) updated.pickupLat else anchor.lat,
                    anchorLon = if (updated.pickupLon != 0.0) updated.pickupLon else anchor.lon
                )
                if (dropGeo != null) {
                    updated = updated.copy(dropLat = dropGeo.lat, dropLon = dropGeo.lon)
                }
            }
            if (updated != order) {
                repository.updateOrder(updated)
                firestoreRepo.syncOrderRecord(updated)
            }
            refreshRouteMap()
        }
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
        val cleanName = assistantName.trim().ifBlank { WakeWordMatcher.DEFAULT_WAKE_NAME }
        viewModelScope.launch {
            val updated = profile.value.copy(
                assistantName = cleanName,
                wakeWordEnabled = wakeWordEnabled
            )
            repository.saveProfile(updated)
            postBanner(
                if (wakeWordEnabled) "Wake name set to \"$cleanName\" — call it hands-free anytime."
                else "Auto wake-word paused — tap mic to speak."
            )
        }
    }

    fun updateVoiceMatchSettings(voiceMatchEnabled: Boolean, roadNoiseLevel: Int) {
        val clampedLevel = roadNoiseLevel.coerceIn(1, 3)
        viewModelScope.launch {
            val updated = profile.value.copy(
                voiceMatchEnabled = voiceMatchEnabled,
                roadNoiseSuppressionLevel = clampedLevel
            )
            repository.saveProfile(updated)
            val label = when (clampedLevel) {
                1 -> "Balanced"
                3 -> "Highway Wind"
                else -> "Street Traffic"
            }
            postBanner(
                if (voiceMatchEnabled) "Road-Noise Voice Match ON ($label)"
                else "Voice Match filter set to Open Mic ($label)"
            )
        }
    }

    fun previewAssistantGreeting(assistantName: String, language: RiderLanguage) {
        val cleanName = assistantName.trim().ifBlank { WakeWordMatcher.DEFAULT_WAKE_NAME }
        voiceEngine.speak(
            "Hello, I am $cleanName. Say $cleanName anytime while riding.",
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
                    assistantName = assistantName.trim().ifBlank { WakeWordMatcher.DEFAULT_WAKE_NAME }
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
            val updated = current.copy(
                name = name.trim(),
                phoneNumber = phone.trim(),
                isAuthenticated = true,
                hasCompletedIntro = true
            )
            repository.saveProfile(updated)
            firestoreRepo.syncRiderProfile(updated)
            val lang = RiderLanguage.fromCode(current.languageCode)
            voiceEngine.previewGreetingIfInstalled(lang)
        }
    }

    fun onFirebaseUserAuthenticated(uid: String, displayName: String?) {
        cloudShiftReportsJob?.cancel()
        viewModelScope.launch {
            val current = profile.value
            val resolvedName = current.name.ifBlank { displayName?.trim().orEmpty() }
            val updated = current.copy(
                name = resolvedName,
                isAuthenticated = true,
                hasCompletedIntro = true
            )
            if (updated != current) {
                repository.saveProfile(updated)
            }
            firestoreRepo.syncRiderProfile(updated)
        }
        cloudShiftReportsJob = viewModelScope.launch {
            try {
                firestoreRepo.observeShiftReports().collect { reports ->
                    _savedCloudShiftReports.value = reports
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Error already logged cleanly by FirestoreRiderRepository.handleFirestoreError
            }
        }
    }

    fun onBeforeFirebaseSignOut() {
        cloudShiftReportsJob?.cancel()
        cloudShiftReportsJob = null
        _savedCloudShiftReports.value = emptyList()
        _lastCloudShiftSaveMessage.value = null
        _activeMilestonePrompt.value = null
        _pendingConfirmation.value = null
    }

    fun signOutLocal() {
        viewModelScope.launch {
            repository.saveProfile(profile.value.copy(isAuthenticated = false))
        }
    }

    fun saveFullProfile(updated: RiderProfileEntity) {
        viewModelScope.launch {
            repository.saveProfile(updated)
            firestoreRepo.syncRiderProfile(updated)
            postBanner("Profile & vehicle rules saved and synced to cloud")
        }
    }

    fun updateFuelPercent(percent: Int) {
        viewModelScope.launch {
            val updated = profile.value.copy(currentFuelPercent = percent.coerceIn(0, 100))
            repository.saveProfile(updated)
            firestoreRepo.syncRiderProfile(updated)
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
            val customApps = RiderRepository.parseCustomApps(current.customAppsSerialized)
            val set = RiderRepository.parseSelectedPackages(current.selectedPackagesCsv).toMutableSet()
            val added = set.add(packageName)
            if (!added) {
                set.remove(packageName)
                if (ConnectorRuntimeBridge.activeDeliveryAppPackage.value.equals(packageName, ignoreCase = true)) {
                    val nextPkg = set.firstOrNull()
                    if (nextPkg != null) {
                        ConnectorRuntimeBridge.setActiveDeliveryApp(
                            RiderAppsCatalog.labelForPackage(nextPkg, customApps),
                            nextPkg
                        )
                    } else {
                        ConnectorRuntimeBridge.setActiveDeliveryApp(null, null)
                    }
                }
            } else {
                val appLabel = RiderAppsCatalog.labelForPackage(packageName, customApps)
                ConnectorRuntimeBridge.setActiveDeliveryApp(appLabel, packageName)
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
            ConnectorRuntimeBridge.setActiveDeliveryApp(cleanName, cleanPkg)
            postBanner("Connected $cleanName — tap Open HUD to launch with Rider Bol above it.")
        }
    }

    /**
     * Launches any connected delivery app on the rider's device and immediately attaches
     * the Rider Bol Floating HUD bar + arms steady hands-free wake-word standby.
     */
    fun launchConnectedAppWithHud(packageName: String, appLabel: String) {
        val cleanPkg = packageName.trim()
        if (cleanPkg.isBlank()) {
            postBanner("Link an installed app first before launching with HUD.", isAlert = true)
            return
        }
        val cleanLabel = appLabel.trim().ifBlank { cleanPkg }
        val wakeName = profile.value.assistantName.trim().ifBlank { WakeWordMatcher.DEFAULT_WAKE_NAME }

        ConnectorRuntimeBridge.setActiveDeliveryApp(cleanLabel, cleanPkg)
        ensureAutoHandsFreeMicStarted()

        val canOverlay = Settings.canDrawOverlays(appContext)
        if (canOverlay) {
            FloatingCopilotOverlayService.showForDeliveryApp(
                context = appContext,
                appLabel = cleanLabel,
                assistantName = wakeName,
                statusLine = "Steady standby · Say \"$wakeName\"",
                appPackageName = cleanPkg
            )
        }

        val launchIntent = appContext.packageManager.getLaunchIntentForPackage(cleanPkg)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (launchIntent != null) {
            runCatching { appContext.startActivity(launchIntent) }
                .onSuccess {
                    if (canOverlay) {
                        postBanner("Opened $cleanLabel with Rider Bol Floating HUD active.")
                    } else {
                        postBanner("Opened $cleanLabel — enable Floating Bar permission in Connector so Rider Bol floats on top.")
                    }
                }
                .onFailure {
                    postBanner("Could not launch $cleanLabel ($cleanPkg).", isAlert = true)
                }
        } else {
            postBanner("$cleanLabel ($cleanPkg) is not installed on this device.", isAlert = true)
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
        val p = profile.value
        val target = NavigationRouteHelper.resolveTarget(activeOrder.value, p)
        if (target == null) {
            speakAndShow("No active pickup or drop route yet. Accept or open a delivery order first.")
            return
        }
        val vehicleMode = VehicleMode.fromName(p.vehicleMode)
        val launched = LiveNavigationHelper.launchTwoWheelerNavigation(
            context = appContext,
            destinationQuery = target.destinationQuery,
            vehicleMode = vehicleMode
        )
        if (launched) {
            speakAndShow("Starting ${vehicleMode.label} navigation to ${target.title}.")
        } else {
            val msg = "No maps app installed on this device. Destination: ${target.destinationQuery}"
            postBanner(msg, isAlert = true)
            voiceEngine.speak("No maps app found. Destination is ${target.title}.", RiderLanguage.fromCode(p.languageCode))
        }
    }

    fun navigateToOrder(order: OrderRecordEntity) {
        vibrateShort()
        val p = profile.value
        val target = NavigationRouteHelper.resolveTarget(order, p)
        val query = target?.destinationQuery ?: "${order.restaurantName}, ${p.cityName}"
        val title = target?.title ?: order.restaurantName
        val vehicleMode = VehicleMode.fromName(p.vehicleMode)
        val launched = LiveNavigationHelper.launchTwoWheelerNavigation(
            context = appContext,
            destinationQuery = query,
            vehicleMode = vehicleMode
        )
        if (launched) {
            speakAndShow("Starting ${vehicleMode.label} navigation to $title.")
        } else {
            postBanner("No maps app found. Destination: $query", isAlert = true)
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

        val hasPending = _pendingConfirmation.value != null || _activeMilestonePrompt.value != null
        val intent = intentRouter.parse(rawText, lang, awaitingConfirmation = hasPending)

        // SOS always overrides even when in dedicated AI Support listening mode.
        if (intent == RiderIntent.TriggerSos) {
            _lastVoiceCommand.value = VoiceCommandFeedback(rawText, "SOS Emergency", activeMode)
            _pendingConfirmation.value = null
            _activeMilestonePrompt.value = null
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
            RiderIntent.DailyAnalysis -> "Today's Analysis"
            RiderIntent.CustomerVoiceTranslate -> "Customer Voice Translate"
            RiderIntent.EarningsSummary -> "Earnings Summary"
            is RiderIntent.OpenDeliveryApp -> "Opening ${intent.appQuery}"
            RiderIntent.TellAvailableDeliveries -> "Live Orders Briefing"
            RiderIntent.SuggestAlternateRoute -> "Alternate Routes"
            RiderIntent.FilterHighPriceLowDistance -> "High Pay / Low KM Filter"
            RiderIntent.MilestoneArrivedRestaurant -> "Reached Hotel Update"
            RiderIntent.MilestoneLeavingRestaurant -> "Leaving Hotel Update"
            RiderIntent.MilestoneNearCustomer -> "Near Customer + Call"
            RiderIntent.CustomerWantsToSpeak -> "Transferring Customer Call"
            RiderIntent.CloseShiftSummary -> "Closing Shift & Cloud Report"
            RiderIntent.DescribeCurrentScreen -> "Scanning Live Screen"
            RiderIntent.FindNearbyStores -> "Finding Nearby Stores"
            RiderIntent.GoOnline -> "Going Online"
            RiderIntent.GoOffline -> "Going Offline"
            is RiderIntent.AskAiQuestion -> "AI Copilot Reply"
        }
        _lastVoiceCommand.value = VoiceCommandFeedback(rawText, actionSummary, VoiceControlMode.GENERAL)

        when (intent) {
            RiderIntent.TriggerSos -> {
                _pendingConfirmation.value = null
                _activeMilestonePrompt.value = null
                triggerSosFlow()
            }
            RiderIntent.ConfirmYes -> {
                if (_pendingConfirmation.value != null) {
                    confirmPendingVoiceAction()
                } else if (_activeMilestonePrompt.value != null) {
                    val prompt = _activeMilestonePrompt.value
                    approveActiveMilestoneMessage(customOverride = null)
                    if (prompt?.offerCallCustomer == true || prompt?.isCallTransfer == true) {
                        triggerCustomerCallViaApp()
                    }
                }
            }
            RiderIntent.ConfirmNo -> {
                val pending = _pendingConfirmation.value
                if (pending is PendingVoiceConfirmation.OrderActionConfirm &&
                    pending.targetStatus == OrderStatus.ACCEPTED
                ) {
                    // Saying "No" to "Accept? Say yes or no" cleanly declines the incoming order!
                    _pendingConfirmation.value = null
                    executeOrderActionConfirmed(RiderAppAction.DECLINE, OrderStatus.DECLINED)
                } else if (pending != null) {
                    cancelPendingVoiceAction()
                } else if (_activeMilestonePrompt.value != null) {
                    dismissMilestonePrompt()
                    speakAndShow("Skipped customer update.")
                }
            }
            RiderIntent.UndoAction -> undoAutoAccept()
            RiderIntent.AcceptOrder -> {
                val pending = _pendingConfirmation.value
                val currentOrder = activeOrder.value
                val isIncomingOrder = currentOrder != null && OrderStatus.fromName(currentOrder.status) == OrderStatus.INCOMING
                val deliveryAppOpen = !ConnectorRuntimeBridge.activeDeliveryAppPackage.value.isNullOrBlank()
                if ((pending is PendingVoiceConfirmation.OrderActionConfirm && pending.targetStatus == OrderStatus.ACCEPTED) ||
                    isIncomingOrder ||
                    deliveryAppOpen
                ) {
                    // Rider explicitly said "Accept" on a live incoming offer — accept immediately in both apps!
                    _pendingConfirmation.value = null
                    executeOrderActionConfirmed(RiderAppAction.ACCEPT, OrderStatus.ACCEPTED)
                } else {
                    requestOrderActionConfirmation(RiderAppAction.ACCEPT, OrderStatus.ACCEPTED)
                }
            }
            RiderIntent.DeclineOrder -> {
                val pending = _pendingConfirmation.value
                val currentOrder = activeOrder.value
                val isIncomingOrder = currentOrder != null && OrderStatus.fromName(currentOrder.status) == OrderStatus.INCOMING
                val deliveryAppOpen = !ConnectorRuntimeBridge.activeDeliveryAppPackage.value.isNullOrBlank()
                if ((pending is PendingVoiceConfirmation.OrderActionConfirm &&
                        (pending.targetStatus == OrderStatus.ACCEPTED || pending.targetStatus == OrderStatus.DECLINED)) ||
                    isIncomingOrder ||
                    deliveryAppOpen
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
                else speakAvailableDeliveriesBriefing()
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
            RiderIntent.DailyAnalysis -> analyzeTodayForRider()
            RiderIntent.CustomerVoiceTranslate -> listenToCustomerAndTranslateToRider()
            RiderIntent.EarningsSummary -> requestEndOfDaySummary(speakAloud = true)
            is RiderIntent.OpenDeliveryApp -> openDeliveryAppByVoice(intent.appQuery)
            RiderIntent.TellAvailableDeliveries -> speakAvailableDeliveriesBriefing()
            RiderIntent.SuggestAlternateRoute -> suggestAlternateRoutes(speakAloud = true)
            RiderIntent.FilterHighPriceLowDistance -> applyHighPriceLowDistanceFilter()
            RiderIntent.MilestoneArrivedRestaurant -> triggerDeliveryMilestone(DeliveryMilestoneStage.ARRIVED_AT_RESTAURANT)
            RiderIntent.MilestoneLeavingRestaurant -> triggerDeliveryMilestone(DeliveryMilestoneStage.LEAVING_RESTAURANT)
            RiderIntent.MilestoneNearCustomer -> triggerDeliveryMilestone(DeliveryMilestoneStage.NEAR_CUSTOMER)
            RiderIntent.CustomerWantsToSpeak -> handleCustomerCallTransfer()
            RiderIntent.CloseShiftSummary -> closeShiftAndSaveToCloud()
            RiderIntent.DescribeCurrentScreen -> describeCurrentDeliveryScreen(rawText)
            RiderIntent.FindNearbyStores -> findNearbyStoresOnScreenOrArea(rawText)
            RiderIntent.GoOnline -> executeOnlineStatusAction(goOnline = true)
            RiderIntent.GoOffline -> executeOnlineStatusAction(goOnline = false)
            is RiderIntent.AskAiQuestion -> handleVoiceGeminiFlashFallback(intent.question)
        }
    }

    /**
     * Scans the rider's currently open delivery screen (Blinkit, Zomato, Swiggy, Zepto, etc.)
     * on demand via Accessibility and explains in natural human speech what screen is open,
     * whether they are Online or Offline, and what actions are available.
     */
    fun describeCurrentDeliveryScreen(spokenPrompt: String = "Which screen is this?") {
        val p = profile.value
        val lang = RiderLanguage.fromCode(p.languageCode)
        appendCopilotTurn(isUser = true, text = spokenPrompt)
        _aiState.value = AiResponseState.Loading

        viewModelScope.launch {
            val liveScreen = ConnectorRuntimeBridge.scanCurrentDeliveryScreenNow()
            if (liveScreen == null) {
                val accessEnabled = ConnectorStatusHelper.isAccessibilityServiceEnabled(appContext)
                val msg = if (!accessEnabled) {
                    "Right now you're inside Rider Bol, and screen scanning permission isn't turned on yet. Enable Rider Bol Accessibility in the Connect tab so I can read your Blinkit screen live."
                } else {
                    val activeApp = ConnectorRuntimeBridge.activeDeliveryAppLabel.value
                    if (!activeApp.isNullOrBlank()) {
                        "I see $activeApp was open recently, but Rider Bol is on screen right now. Switch to $activeApp or say Open Blinkit and I'll read it live."
                    } else {
                        "You're currently on the Rider Bol home screen. Say Open Blinkit or switch to your delivery app and ask me again — I'll read the live screen for you."
                    }
                }
                _aiState.value = AiResponseState.Success(msg, isOfflineFallback = true)
                appendCopilotTurn(isUser = false, text = msg)
                postBanner(msg)
                speakAiResponseAndAutoListen(msg, lang, expectFollowUp = true)
                return@launch
            }

            val reply = geminiFallbackClient.replyToUnknownUtterance(
                utterance = spokenPrompt,
                language = lang,
                profile = p,
                activeOrder = activeOrder.value,
                liveScreen = liveScreen,
                orderDetails = activeOrderWithDetails.value,
                recentTurns = _copilotHistory.value.takeLast(6),
                useGoogleSearchGrounding = false
            )
            _aiState.value = if (reply.isOfflineFallback) {
                AiResponseState.Success(reply.spokenText, isOfflineFallback = true)
            } else {
                AiResponseState.Success(reply.spokenText)
            }
            appendCopilotTurn(isUser = false, text = reply.spokenText)
            postBanner("${liveScreen.appLabel}: ${liveScreen.subScreen.humanTitle}")
            speakAiResponseAndAutoListen(reply.spokenText, lang, expectFollowUp = true)
        }
    }

    /**
     * Tells the rider which Blinkit / delivery dark stores or high-demand hubs are closest —
     * first reading live store cards visible on the Blinkit/delivery screen, and falling back
     * to Gemini 3.8 Flash + Google Search grounding for the rider's city and locality.
     */
    fun findNearbyStoresOnScreenOrArea(spokenPrompt: String = "Which store is near?") {
        val p = profile.value
        val lang = RiderLanguage.fromCode(p.languageCode)
        appendCopilotTurn(isUser = true, text = spokenPrompt)
        _aiState.value = AiResponseState.Loading

        viewModelScope.launch {
            val liveScreen = ConnectorRuntimeBridge.scanCurrentDeliveryScreenNow()
            val visibleStores = liveScreen?.nearbyStores.orEmpty()
            val appName = liveScreen?.appLabel
                ?: ConnectorRuntimeBridge.activeDeliveryAppLabel.value
                ?: "Blinkit"

            if (visibleStores.isNotEmpty()) {
                val topStores = visibleStores.take(3).joinToString(", ") { it.toSpokenPhrase() }
                val enrichedQuestion = "$spokenPrompt (I see these nearby stores on $appName right now: $topStores)"
                val reply = geminiFallbackClient.replyToUnknownUtterance(
                    utterance = enrichedQuestion,
                    language = lang,
                    profile = p,
                    activeOrder = activeOrder.value,
                    liveScreen = liveScreen,
                    orderDetails = activeOrderWithDetails.value,
                    recentTurns = _copilotHistory.value.takeLast(6),
                    useGoogleSearchGrounding = false
                )
                _aiState.value = AiResponseState.Success(reply.spokenText, isOfflineFallback = reply.isOfflineFallback)
                appendCopilotTurn(isUser = false, text = reply.spokenText)
                postBanner("Nearby on $appName: ${visibleStores.first().toSpokenPhrase()}")
                speakAiResponseAndAutoListen(reply.spokenText, lang, expectFollowUp = true)
                return@launch
            }

            // No store cards currently visible on screen -> ask Gemini with Google Search grounding
            // using the rider's city and home locality to find nearby Blinkit dark stores & hubs.
            val areaHint = p.homeLabel.takeIf { it.isNotBlank() }?.let { "$it, ${p.cityName}" } ?: p.cityName
            val groundedQuery = "Which $appName dark stores or high-demand delivery hubs are nearest to $areaHint right now? Give 2 or 3 practical store areas in natural spoken words."
            val reply = geminiFallbackClient.replyToUnknownUtterance(
                utterance = groundedQuery,
                language = lang,
                profile = p,
                activeOrder = activeOrder.value,
                liveScreen = liveScreen,
                orderDetails = activeOrderWithDetails.value,
                recentTurns = _copilotHistory.value.takeLast(6),
                useGoogleSearchGrounding = true
            )
            _aiState.value = AiResponseState.Success(reply.spokenText, isOfflineFallback = reply.isOfflineFallback)
            appendCopilotTurn(isUser = false, text = reply.spokenText)
            postBanner(reply.spokenText)
            speakAiResponseAndAutoListen(reply.spokenText, lang, expectFollowUp = true)
        }
    }

    /**
     * Hands-free Go Online / Go Offline control for Blinkit, Zomato, Swiggy, Zepto, etc.
     * Supports both tap buttons ("Go Online") and swipe/slide toggles ("Slide to Go Online"),
     * and if Rider Bol is in the foreground, automatically opens Blinkit/delivery app and
     * dispatches the queued Go Online / Go Offline action via Accessibility.
     */
    fun executeOnlineStatusAction(goOnline: Boolean) {
        val p = profile.value
        val lang = RiderLanguage.fromCode(p.languageCode)
        val action = if (goOnline) RiderAppAction.GO_ONLINE else RiderAppAction.GO_OFFLINE
        val ruleKey = if (goOnline) "go_online" else "go_offline"

        val liveScreen = ConnectorRuntimeBridge.scanCurrentDeliveryScreenNow()
        val selectedPackages = p.selectedPackagesCsv
            .split(",")
            .map { it.trim() }
            .filter { it.isNotBlank() }
        val blinkitPreferred = selectedPackages.firstOrNull {
            it.contains("blinkit", ignoreCase = true) || it.contains("grofers", ignoreCase = true)
        }
        val targetPackage = liveScreen?.packageName?.takeIf { it.isNotBlank() }
            ?: ConnectorRuntimeBridge.activeDeliveryAppPackage.value?.takeIf { it.isNotBlank() }
            ?: blinkitPreferred
            ?: selectedPackages.firstOrNull()

        if (targetPackage.isNullOrBlank()) {
            val msg = "Pick your delivery app like Blinkit in the Connect tab first, and I'll put you ${if (goOnline) "online" else "offline"} hands-free."
            postBanner(msg, isAlert = true)
            speakAiResponseAndAutoListen(msg, lang, expectFollowUp = true)
            return
        }

        val appTitle = liveScreen?.appLabel
            ?: ConnectorRuntimeBridge.activeDeliveryAppLabel.value
            ?: RiderAppsCatalog.labelForPackage(targetPackage)

        // If already in the requested duty state on the live screen, let the rider know warmly!
        if (liveScreen != null && liveScreen.packageName == targetPackage) {
            if (goOnline && liveScreen.isOnlineStatus == true) {
                val msg = "You're already online on $appTitle and ready for orders."
                postBanner(msg)
                speakAiResponseAndAutoListen(msg, lang, expectFollowUp = true)
                return
            }
            if (!goOnline && liveScreen.isOnlineStatus == false) {
                val msg = "You're already offline on $appTitle."
                postBanner(msg)
                speakAiResponseAndAutoListen(msg, lang, expectFollowUp = true)
                return
            }
        }

        vibrateShort()
        val adapter = adapterRegistry.resolveForPackage(targetPackage, false)
        var dispatchResult = if (goOnline) adapter.goOnline() else adapter.goOffline()

        val notInForeground = dispatchResult.buttonNotFound &&
            dispatchResult.message.contains("not a connected delivery app", ignoreCase = true)

        if (notInForeground || dispatchResult.buttonNotFound) {
            val rule = adapter.rules.actions[ruleKey]
            val mergedLabels = buildList {
                if (goOnline) liveScreen?.goOnlineButtonLabel?.let { add(it) }
                else liveScreen?.goOfflineButtonLabel?.let { add(it) }
                addAll(rule?.labels.orEmpty())
                addAll(action.buttonKeywords)
            }.distinct()

            val launchIntent = appContext.packageManager.getLaunchIntentForPackage(targetPackage)
            if (notInForeground && launchIntent != null) {
                ConnectorRuntimeBridge.queuePendingDeliveryAppAction(
                    targetPackageName = targetPackage,
                    action = action,
                    candidateLabels = mergedLabels,
                    candidateViewIds = rule?.viewIds.orEmpty()
                )
                launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                runCatching { appContext.startActivity(launchIntent) }
                dispatchResult = ActionDispatchResult(
                    dispatchedViaAccessibility = true,
                    buttonNotFound = false,
                    deferredToDeliveryApp = true,
                    message = "Opening $appTitle and switching you ${if (goOnline) "online" else "offline"} now."
                )
            }
        }

        val spokenMsg = when {
            !dispatchResult.buttonNotFound && dispatchResult.deferredToDeliveryApp ->
                "Opening $appTitle and putting you ${if (goOnline) "online" else "offline"} now."
            !dispatchResult.buttonNotFound ->
                if (goOnline) "Done, I've switched you online on $appTitle. You're ready for orders."
                else "Done, I've switched you offline on $appTitle. Have a safe break."
            !ConnectorStatusHelper.isAccessibilityServiceEnabled(appContext) ->
                "Turn on Rider Bol Accessibility in the Connect tab so I can tap Go ${if (goOnline) "Online" else "Offline"} on $appTitle for you."
            else ->
                "I couldn't spot the Go ${if (goOnline) "Online" else "Offline"} slider on this $appTitle page. Go to the $appTitle home screen and say Go ${if (goOnline) "Online" else "Offline"} again."
        }
        postBanner(spokenMsg, isAlert = dispatchResult.buttonNotFound)
        speakAiResponseAndAutoListen(spokenMsg, lang, expectFollowUp = true)
    }

    /**
     * Human-like conversational voice copilot powered by Firebase AI Logic
     * (`gemini-3.8-flash` primary with `gemini-3.5-flash-lite` fast fallback).
     * Automatically injects live Blinkit/delivery screen state, full offline Room order details,
     * and recent conversation turns so riders can chat naturally hands-free.
     */
    private fun handleVoiceGeminiFlashFallback(spokenQuestion: String) {
        val clean = spokenQuestion.trim()
        if (clean.isBlank()) return
        val p = profile.value
        val lang = RiderLanguage.fromCode(p.languageCode)
        appendCopilotTurn(isUser = true, text = clean)
        _aiState.value = AiResponseState.Loading
        if (_wisprOverlayState.value.visible && !_wisprOverlayState.value.isOnboardingSetup) {
            _wisprOverlayState.update { it.copy(assistantPrompt = "Thinking…") }
        }
        viewModelScope.launch {
            val liveScreen = ConnectorRuntimeBridge.scanCurrentDeliveryScreenNow()
            val reply = geminiFallbackClient.replyToUnknownUtterance(
                utterance = clean,
                language = lang,
                profile = p,
                activeOrder = activeOrder.value,
                liveScreen = liveScreen,
                orderDetails = activeOrderWithDetails.value,
                recentTurns = _copilotHistory.value.takeLast(6),
                useGoogleSearchGrounding = false
            )
            _aiState.value = if (reply.isOfflineFallback) {
                AiResponseState.Error(
                    message = reply.errorMessage ?: "Offline voice assistant reply",
                    offlineFallbackText = reply.spokenText
                )
            } else {
                AiResponseState.Success(reply.spokenText)
            }
            appendCopilotTurn(isUser = false, text = reply.spokenText)
            speakAiResponseAndAutoListen(
                text = reply.spokenText,
                language = lang,
                expectFollowUp = true
            )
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
        val fuelWarningPrefix = if (targetStatus == OrderStatus.ACCEPTED) {
            val warning = MultiOrderAndShiftLedger.evaluatePreAcceptFuelWarning(order.distanceKm, profile.value)
            if (warning.spokenWarning.isNotBlank()) "${warning.spokenWarning} " else ""
        } else {
            ""
        }
        val prompt = when (targetStatus) {
            OrderStatus.ACCEPTED -> "${fuelWarningPrefix}Accept ${order.restaurantName} for ₹${order.netPayInr.roundToInt()} net? Say yes or no."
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
        speakAiResponseAndAutoListen(
            text = prompt,
            language = RiderLanguage.fromCode(profile.value.languageCode),
            expectFollowUp = true
        )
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
        val activeForegroundPkg = ConnectorRuntimeBridge.activeDeliveryAppPackage.value
        val activeForegroundLabel = ConnectorRuntimeBridge.activeDeliveryAppLabel.value
        val targetPackage = order?.packageName?.takeIf { it.isNotBlank() && !order.isSimulatedSample }
            ?: activeForegroundPkg

        vibrateShort()
        val adapter: DeliveryAppAdapter = when {
            order != null -> adapterRegistry.resolveForPackage(order.packageName, order.isSimulatedSample)
            !targetPackage.isNullOrBlank() -> adapterRegistry.resolveForPackage(targetPackage, false)
            else -> adapterRegistry.generic
        }

        val tier1Result = if (!targetPackage.isNullOrBlank() &&
            (order == null || !order.isSimulatedSample) &&
            (appAction == RiderAppAction.ACCEPT || appAction == RiderAppAction.DECLINE)
        ) {
            Tier1NotificationActionHelper.triggerAction(targetPackage, appAction)
        } else {
            null
        }

        var dispatchResult: ActionDispatchResult = if (tier1Result?.triggered == true) {
            ActionDispatchResult(
                dispatchedViaAccessibility = false,
                buttonNotFound = false,
                message = tier1Result.message
            )
        } else {
            when (appAction) {
                RiderAppAction.ACCEPT -> adapter.accept()
                RiderAppAction.DECLINE -> adapter.decline()
                RiderAppAction.PICKED_UP -> adapter.markPickedUp()
                RiderAppAction.DELIVERED -> adapter.markDelivered()
                RiderAppAction.CALL_CUSTOMER -> adapter.openCall()
                RiderAppAction.CHAT_CUSTOMER -> adapter.openChat()
                RiderAppAction.GO_ONLINE -> adapter.goOnline()
                RiderAppAction.GO_OFFLINE -> adapter.goOffline()
            }
        }

        // Dual-app handoff: if Rider Bol itself is currently in the foreground when the rider taps/says
        // Accept or Decline, update Rider Bol immediately AND bring the delivery app (e.g. Blinkit)
        // to the foreground with a queued Accessibility Accept/Slide-to-Accept action!
        val deliveryAppNotInForeground = dispatchResult.buttonNotFound &&
            dispatchResult.message.contains("not a connected delivery app", ignoreCase = true)
        if (deliveryAppNotInForeground &&
            (appAction == RiderAppAction.ACCEPT || appAction == RiderAppAction.DECLINE) &&
            !targetPackage.isNullOrBlank() &&
            (order == null || !order.isSimulatedSample)
        ) {
            val ruleKey = if (appAction == RiderAppAction.ACCEPT) "accept" else "decline"
            val rule = adapter.rules.actions[ruleKey]
            val mergedLabels = buildList {
                ConnectorRuntimeBridge.latestDetectedActionHint(appAction)?.let { add(it) }
                addAll(rule?.labels.orEmpty())
                addAll(appAction.buttonKeywords)
            }.distinct()
            val launchIntent = appContext.packageManager.getLaunchIntentForPackage(targetPackage)
            if (launchIntent != null) {
                ConnectorRuntimeBridge.queuePendingDeliveryAppAction(
                    targetPackageName = targetPackage,
                    action = appAction,
                    candidateLabels = mergedLabels,
                    candidateViewIds = rule?.viewIds.orEmpty()
                )
                launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                runCatching { appContext.startActivity(launchIntent) }
                val appTitle = order?.platformName ?: activeForegroundLabel ?: adapter.displayName
                dispatchResult = ActionDispatchResult(
                    dispatchedViaAccessibility = true,
                    buttonNotFound = false,
                    deferredToDeliveryApp = true,
                    message = "Updated in Rider Bol — opening $appTitle to ${appAction.displayLabel}…"
                )
            }
        }

        // Always persist status in Rider Bol's Room DB & Firestore as well
        if (order != null) {
            viewModelScope.launch {
                repository.updateOrderStatus(order.id, newStatus)
                firestoreRepo.syncOrderRecord(order, statusOverride = newStatus)
                if (newStatus == OrderStatus.DELIVERED && order.distanceKm > 0.0) {
                    val p = profile.value
                    val updatedProfile = p.copy(odometerKm = p.odometerKm + order.distanceKm)
                    repository.saveProfile(updatedProfile)
                    firestoreRepo.syncRiderProfile(updatedProfile)
                }
                if (newStatus == OrderStatus.ACCEPTED) {
                    refreshRouteMap()
                }
            }
        } else if (!dispatchResult.buttonNotFound && newStatus == OrderStatus.ACCEPTED && !targetPackage.isNullOrBlank()) {
            // Rider accepted an order directly while Blinkit/delivery app was on screen before full parse finished
            val platformTitle = activeForegroundLabel
                ?: RiderAppsCatalog.labelForPackage(targetPackage)
            val acceptedRecord = OrderRecordEntity(
                platformName = platformTitle,
                packageName = targetPackage,
                restaurantName = "$platformTitle Order",
                pickupArea = "Pickup in $platformTitle",
                dropArea = "Drop in $platformTitle",
                distanceKm = 2.0,
                estimatedMinutes = 15,
                trafficLevel = "Moderate",
                restaurantsOnRoute = "",
                grossPayInr = 0.0,
                fuelCostInr = 0.0,
                netPayInr = 0.0,
                competingRidersCount = 0,
                status = OrderStatus.ACCEPTED.name,
                isSimulatedSample = false
            )
            viewModelScope.launch {
                val insertedId = repository.insertOrder(acceptedRecord)
                firestoreRepo.syncOrderRecord(acceptedRecord.copy(id = insertedId), statusOverride = OrderStatus.ACCEPTED)
                refreshRouteMap()
            }
        }

        val lang = RiderLanguage.fromCode(profile.value.languageCode)
        val platformName = order?.platformName ?: activeForegroundLabel ?: adapter.displayName
        val spokenConfirmation = when {
            dispatchResult.deferredToDeliveryApp -> when (newStatus) {
                OrderStatus.ACCEPTED -> "Accepted in Rider Bol. Opening $platformName to accept now."
                OrderStatus.DECLINED -> "Declined in Rider Bol. Opening $platformName to skip."
                else -> dispatchResult.message
            }
            dispatchResult.buttonNotFound -> dispatchResult.message
            else -> when (newStatus) {
                OrderStatus.ACCEPTED -> "Order accepted in $platformName and Rider Bol."
                OrderStatus.DECLINED -> "Order declined."
                OrderStatus.PICKED_UP -> "Marked as picked up. Ride safe."
                OrderStatus.DELIVERED -> "Order delivered and saved to your shift report."
                OrderStatus.INCOMING -> "Order ready."
            }
        }
        postBanner(dispatchResult.message, isAlert = dispatchResult.buttonNotFound)
        if (newStatus == OrderStatus.PICKED_UP && order != null) {
            // Proactively offer Stage 2 customer ETA update when leaving the hotel/restaurant
            triggerDeliveryMilestone(DeliveryMilestoneStage.LEAVING_RESTAURANT, explicitOrder = order)
        } else {
            voiceEngine.speak(spokenConfirmation, lang)
        }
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
        val cleanQuestion = question.trim()
        appendCopilotTurn(isUser = true, text = cleanQuestion)
        if (_wisprOverlayState.value.visible && !_wisprOverlayState.value.isOnboardingSetup) {
            _wisprOverlayState.update { it.copy(assistantPrompt = "Thinking…") }
        }
        viewModelScope.launch {
            val liveCount = allOrders.value.count {
                val st = OrderStatus.fromName(it.status)
                st == OrderStatus.INCOMING || st == OrderStatus.ACCEPTED
            }
            aiService.streamOrderQuestion(
                order = activeOrder.value,
                profile = profile.value,
                question = cleanQuestion,
                language = lang,
                recentHistory = _copilotHistory.value.dropLast(1),
                earnings = todayEarnings.value,
                battery = _batteryTelemetry.value,
                weather = _weatherSnapshot.value,
                modelMode = _aiModelMode.value,
                availableOrdersCount = liveCount
            ).collect { state ->
                _aiState.value = state
                when (state) {
                    is AiResponseState.Streaming -> {
                        if (_wisprOverlayState.value.visible && !_wisprOverlayState.value.isOnboardingSetup) {
                            _wisprOverlayState.update { it.copy(assistantPrompt = state.text) }
                        }
                    }
                    is AiResponseState.Success -> {
                        appendCopilotTurn(isUser = false, text = state.text)
                        speakAiResponseAndAutoListen(state.text, lang, expectFollowUp = true)
                    }
                    is AiResponseState.Error -> {
                        val spoken = state.offlineFallbackText ?: state.message
                        appendCopilotTurn(isUser = false, text = spoken)
                        speakAiResponseAndAutoListen(spoken, lang, expectFollowUp = true)
                    }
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
            val spoken = when (result) {
                is AiResponseState.Success -> result.text
                is AiResponseState.Error -> result.offlineFallbackText.orEmpty()
                else -> ""
            }
            if (spoken.isNotBlank()) {
                appendCopilotTurn(isUser = false, text = spoken)
                speakAiResponseAndAutoListen(spoken, lang, expectFollowUp = true)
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
            val spoken = when (result) {
                is AiResponseState.Success -> result.text
                is AiResponseState.Error -> assessment.offlineSummary
                else -> ""
            }
            if (spoken.isNotBlank()) {
                appendCopilotTurn(isUser = false, text = spoken)
                speakAiResponseAndAutoListen(spoken, lang, expectFollowUp = true)
            }
        }
    }

    fun refreshAiShiftCoach(speakAloud: Boolean = false) {
        val p = profile.value
        val lang = RiderLanguage.fromCode(p.languageCode)
        viewModelScope.launch {
            _shiftCoachState.value = ShiftCoachUiState.Loading
            val battery = telemetryProvider.readBatteryTelemetry()
            _batteryTelemetry.value = battery
            val home = LeavingHomeBriefingEngine.resolveHomePoint(p)
            val weather = _weatherSnapshot.value ?: telemetryProvider.fetchLiveWeather(home.lat, home.lon).also {
                _weatherSnapshot.value = it
            }
            val result = aiService.generateShiftCoachInsight(
                earnings = todayEarnings.value,
                profile = p,
                battery = battery,
                weather = weather,
                vehicleHealth = vehicleHealth.value,
                activeOrder = activeOrder.value,
                language = lang
            )
            _shiftCoachState.value = result
            if (speakAloud) {
                val insight = when (result) {
                    is ShiftCoachUiState.Success -> result.insight
                    is ShiftCoachUiState.Error -> result.fallback
                    else -> null
                }
                insight?.spokenCoaching?.takeIf { it.isNotBlank() }?.let { spoken ->
                    speakAiResponseAndAutoListen(spoken, lang, expectFollowUp = true)
                }
            }
        }
    }

    fun speakAiShiftCoach() {
        val lang = RiderLanguage.fromCode(profile.value.languageCode)
        val existing: AiShiftCoachInsight? = when (val current = _shiftCoachState.value) {
            is ShiftCoachUiState.Success -> current.insight
            is ShiftCoachUiState.Error -> current.fallback
            else -> null
        }
        if (existing != null) {
            speakAiResponseAndAutoListen(existing.spokenCoaching, lang, expectFollowUp = true)
        } else {
            refreshAiShiftCoach(speakAloud = true)
        }
    }

    fun clearCopilotHistory() {
        _copilotHistory.value = emptyList()
        _aiState.value = AiResponseState.Idle
    }

    // -------------------------------------------------------------------------
    // 7-Stage Ride Lifecycle, Multi-Order Queue, Shift Ledger & Support Tickets
    // -------------------------------------------------------------------------

    fun setOrderRankingStrategy(strategy: OrderRankingStrategy) {
        _rankingStrategy.value = strategy
    }

    fun speakRideProfitBrief(explicitOrder: OrderRecordEntity? = activeOrder.value) {
        val p = profile.value
        val lang = RiderLanguage.fromCode(p.languageCode)
        val order = explicitOrder ?: activeOrder.value
        if (order == null) {
            speakAiResponseAndAutoListen(
                text = "No active delivery order right now. Open a connected app to listen for live offers.",
                language = lang,
                expectFollowUp = false
            )
            return
        }
        vibrateShort()
        _briefSpokenOrderId.value = order.id
        val warning = MultiOrderAndShiftLedger.evaluatePreAcceptFuelWarning(order.distanceKm, p)
        val brief = RideLifecycleManager.buildLocalizedProfitBrief(order, p, lang, warning)
        postBanner(brief, isAlert = warning.level == com.example.orderbrief.FuelWarningLevel.INSUFFICIENT_RANGE)
        appendCopilotTurn(isUser = false, text = brief)
        speakAiResponseAndAutoListen(brief, lang, expectFollowUp = true)
    }

    fun performPrimaryRideStageAction(onOpenConnectorTab: () -> Unit = {}) {
        val snapshot = rideLifecycle.value
        val order = snapshot.order
        when (snapshot.stage) {
            RideStage.LAUNCH_APP -> {
                val selectedPkgs = profile.value.selectedPackagesCsv
                    .split(",")
                    .map { it.trim() }
                    .filter { it.isNotBlank() }
                val firstPkg = selectedPkgs.firstOrNull()
                if (firstPkg != null) {
                    val label = RiderAppsCatalog.builtInApps.firstOrNull { it.packageName == firstPkg }?.name
                        ?: firstPkg
                    launchConnectedAppWithHud(firstPkg, label)
                } else {
                    onOpenConnectorTab()
                }
            }
            RideStage.PROFIT_BRIEF -> speakRideProfitBrief(order)
            RideStage.ACCEPT_DECISION -> requestOrderActionConfirmation(RiderAppAction.ACCEPT, OrderStatus.ACCEPTED)
            RideStage.HEAD_TO_PICKUP -> startNavigationForActiveOrder()
            RideStage.PICKUP_CONFIRM -> executeOrderActionConfirmed(RiderAppAction.PICKED_UP, OrderStatus.PICKED_UP, order)
            RideStage.HEAD_TO_DROP -> startNavigationForActiveOrder()
            RideStage.COMPLETE_AND_SAVE -> requestOrderActionConfirmation(RiderAppAction.DELIVERED, OrderStatus.DELIVERED)
        }
    }

    fun sendStoreQuickMessage() {
        val message = rideLifecycle.value.storeQuickMessage
        prepareDirectChatConfirmation(
            recipientLabel = "store",
            message = message
        )
    }

    fun sendCustomerQuickMessage() {
        val message = rideLifecycle.value.customerQuickMessage
        prepareDirectChatConfirmation(
            recipientLabel = "customer",
            message = message
        )
    }

    private fun prepareDirectChatConfirmation(recipientLabel: String, message: String) {
        val lang = RiderLanguage.fromCode(profile.value.languageCode)
        vibrateShort()
        _translationState.update {
            it.copy(
                lastRiderOriginal = message,
                lastCustomerTranslated = message,
                errorMessage = null
            )
        }
        val prompt = "Send to $recipientLabel: $message. Say yes to send or no to cancel."
        _pendingConfirmation.value = PendingVoiceConfirmation.SendChatConfirm(
            translatedCustomerText = message,
            spokenPrompt = prompt,
            buttonLabel = "Send Message"
        )
        speakAiResponseAndAutoListen(prompt, lang, expectFollowUp = true)
    }

    fun logWrongFillOrLoss(
        platformName: String,
        reason: String,
        amountInr: Double,
        isWrongFill: Boolean
    ) {
        val cleanAmount = amountInr.coerceAtLeast(0.0)
        val entry = ShiftLossEntry(
            platformName = platformName.ifBlank { "Delivery App" },
            reason = reason.ifBlank { if (isWrongFill) "Wrong fill" else "Shift deduction" },
            amountInr = cleanAmount,
            isWrongFill = isWrongFill
        )
        _shiftLossEntries.update { listOf(entry) + it }
        postBanner("Logged ₹${cleanAmount.roundToInt()} loss on ${entry.platformName}.")
    }

    fun speakShiftLedgerReport() {
        val lang = RiderLanguage.fromCode(profile.value.languageCode)
        val summary = shiftLedger.value.buildSpokenSummary(lang)
        postBanner(summary)
        speakAiResponseAndAutoListen(summary, lang, expectFollowUp = false)
    }

    fun createSupportTicket(
        platformName: String,
        category: SupportTicketCategory,
        lossAmountInr: Double,
        note: String
    ) {
        val cleanLoss = lossAmountInr.coerceAtLeast(0.0)
        val ticket = RiderSupportTicket(
            platformName = platformName.ifBlank { "Delivery App" },
            category = category,
            lossAmountInr = cleanLoss,
            note = note
        )
        _supportTickets.update { listOf(ticket) + it }
        if (cleanLoss > 0.0 || category == SupportTicketCategory.WRONG_FILL) {
            logWrongFillOrLoss(
                platformName = ticket.platformName,
                reason = category.label,
                amountInr = cleanLoss,
                isWrongFill = category == SupportTicketCategory.WRONG_FILL
            )
        }
        postBanner("Support ticket #${ticket.id} created for ${ticket.platformName}.")
    }

    fun toggleSupportTicketStatus(ticketId: String) {
        _supportTickets.update { existing ->
            existing.map { t ->
                if (t.id == ticketId) {
                    val nextStatus = if (t.status == SupportTicketStatus.OPEN) {
                        SupportTicketStatus.RESOLVED
                    } else {
                        SupportTicketStatus.OPEN
                    }
                    t.copy(status = nextStatus)
                } else t
            }
        }
    }

    fun shareSupportTicket(context: Context, ticket: RiderSupportTicket) {
        val report = ticket.buildShareableReport(profile.value.cityName)
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Rider Support Ticket #${ticket.id} (${ticket.platformName})")
            putExtra(Intent.EXTRA_TEXT, report)
        }
        runCatching {
            context.startActivity(Intent.createChooser(shareIntent, "Share Rider Support Ticket"))
        }.onFailure {
            postBanner("Unable to open share sheet for ticket #${ticket.id}.", isAlert = true)
        }
    }

    private fun appendCopilotTurn(isUser: Boolean, text: String) {
        val trimmed = text.trim()
        if (trimmed.isBlank()) return
        _copilotHistory.update { existing ->
            (existing + CopilotChatTurn(isUser = isUser, text = trimmed)).takeLast(12)
        }
        if (firestoreRepo.currentUserIdOrNull() != null) {
            viewModelScope.launch { firestoreRepo.appendChatTurn(isUser, trimmed) }
        }
    }

    // =========================================================================
    // Hands-Free Delivery App Launch, Live Orders Brief, Alternate Routes,
    // 3-Stage Customer Milestones, Call Transfer, Audio Transcription & Cloud Close
    // =========================================================================

    fun setAiModelMode(mode: RiderAiModelMode) {
        _aiModelMode.value = mode
        postBanner("AI engine switched to ${mode.label} (${mode.badge}).")
    }

    fun openDeliveryAppByVoice(spokenAppQuery: String) {
        val lang = RiderLanguage.fromCode(profile.value.languageCode)
        val target = RideMilestoneEngine.resolveRequestedDeliveryApp(
            spokenAppQuery = spokenAppQuery,
            profile = profile.value,
            installedApps = _installedApps.value
        )
        if (target == null) {
            val msg = "I could not match '$spokenAppQuery' to a delivery app. Open the Apps tab to link it."
            postBanner(msg, isAlert = true)
            speakAiResponseAndAutoListen(msg, lang, expectFollowUp = false)
            return
        }
        launchConnectedAppWithHud(target.packageName, target.displayName)
        speakAiResponseAndAutoListen(
            text = "Opening ${target.displayName} with Rider Bol floating HUD active.",
            language = lang,
            expectFollowUp = true
        )
    }

    fun speakAvailableDeliveriesBriefing() {
        val lang = RiderLanguage.fromCode(profile.value.languageCode)
        vibrateShort()
        val briefing = RideMilestoneEngine.buildAvailableDeliveriesBriefing(
            allOrders = allOrders.value,
            riderPosition = _riderPosition.value,
            language = lang
        )
        _availableDeliveriesBriefing.value = briefing
        postBanner(briefing.spokenBriefing)
        appendCopilotTurn(isUser = false, text = briefing.spokenBriefing)
        speakAiResponseAndAutoListen(briefing.spokenBriefing, lang, expectFollowUp = true)
    }

    fun applyHighPriceLowDistanceFilter() {
        val lang = RiderLanguage.fromCode(profile.value.languageCode)
        vibrateShort()
        _rankingStrategy.value = OrderRankingStrategy.HIGH_PAY_SHORT_DIST
        val activeQueue = allOrders.value.filter { order ->
            val st = OrderStatus.fromName(order.status)
            st == OrderStatus.INCOMING || st == OrderStatus.ACCEPTED || st == OrderStatus.PICKED_UP
        }
        val ranked = MultiOrderAndShiftLedger.rankOffers(activeQueue, OrderRankingStrategy.HIGH_PAY_SHORT_DIST, profile.value)
        val top = ranked.firstOrNull()
        val spoken = if (top != null) {
            val o = top.order
            "Filtered for high pay with low distance. Best pick is ${o.platformName} at ${o.restaurantName}: " +
                "₹${o.netPayInr.roundToInt()} net for ${String.format("%.1f", o.distanceKm)} km " +
                "(${top.netPerKmInr.roundToInt()} rupees per km, ${o.competingRidersCount} competing riders nearby). " +
                "Say accept quickly before another rider grabs it!"
        } else {
            "High price and low distance filter is now active. As soon as live orders arrive, I will rank the highest paying shortest trip first."
        }
        postBanner(spoken)
        appendCopilotTurn(isUser = false, text = spoken)
        speakAiResponseAndAutoListen(spoken, lang, expectFollowUp = true)
    }

    fun suggestAlternateRoutes(speakAloud: Boolean = true) {
        val lang = RiderLanguage.fromCode(profile.value.languageCode)
        val p = profile.value
        val order = activeOrder.value
        val origin = _riderPosition.value.takeIf { it.isValid }
            ?: LeavingHomeBriefingEngine.resolveHomePoint(p)
        val destination = LeavingHomeBriefingEngine.resolveDropPoint(order)
            ?: LeavingHomeBriefingEngine.resolveFirstPickupPoint(order, p)
        viewModelScope.launch {
            _isAlternateRoutesLoading.value = true
            val options = withContext(Dispatchers.IO) {
                osrmRouteProvider.fetchAlternateRoutes(
                    waypoints = listOf(origin, destination)
                )
            }
            _alternateRoutes.value = options
            _isAlternateRoutesLoading.value = false
            val best = options.firstOrNull { it.isRecommended } ?: options.firstOrNull()
            if (best != null && speakAloud) {
                val othersCount = (options.size - 1).coerceAtLeast(0)
                val spoken = "Found ${options.size} routes. Recommended: ${best.label}, ${best.distanceKm} km, " +
                    "about ${best.estimatedMinutes} minutes with ${best.trafficLevel} traffic. " +
                    "${best.summaryNote} $othersCount other option${if (othersCount == 1) "" else "s"} ready in Route tab."
                postBanner(spoken)
                appendCopilotTurn(isUser = false, text = spoken)
                speakAiResponseAndAutoListen(spoken, lang, expectFollowUp = true)
            }
        }
    }

    fun selectAlternateRouteAndNavigate(option: AlternateRouteOption) {
        val p = profile.value
        val order = activeOrder.value
        val target = NavigationRouteHelper.resolveTarget(order, p)
        val query = target?.destinationQuery ?: "${p.cityName} delivery route"
        val launched = LiveNavigationHelper.launchTwoWheelerNavigation(
            context = appContext,
            destinationQuery = query,
            vehicleMode = VehicleMode.fromName(p.vehicleMode)
        )
        if (launched) {
            speakAndShow("Navigating via ${option.label} (${option.distanceKm} km, ${option.estimatedMinutes} min).")
        } else {
            postBanner("Selected ${option.label}: ${option.distanceKm} km, ${option.estimatedMinutes} min.")
        }
    }

    fun triggerDeliveryMilestone(
        stage: DeliveryMilestoneStage,
        explicitOrder: OrderRecordEntity? = null
    ) {
        val lang = RiderLanguage.fromCode(profile.value.languageCode)
        val order = explicitOrder ?: activeOrder.value
        if (order == null) {
            speakAndShow("No active delivery order right now to update the customer.")
            return
        }
        vibrateShort()
        val prompt = RideMilestoneEngine.buildMilestonePrompt(stage, order, lang)
        _activeMilestonePrompt.value = prompt
        postBanner(prompt.spokenQuestion)
        appendCopilotTurn(isUser = false, text = prompt.spokenQuestion)
        speakAiResponseAndAutoListen(prompt.spokenQuestion, lang, expectFollowUp = true)
    }

    fun approveActiveMilestoneMessage(customOverride: String? = null) {
        val prompt = _activeMilestonePrompt.value ?: return
        val finalMessage = customOverride?.trim()?.takeIf { it.isNotBlank() } ?: prompt.defaultCustomerMessage
        _activeMilestonePrompt.value = null
        if (finalMessage.isNotBlank()) {
            dispatchConfirmedCustomerChat(finalMessage)
        }
    }

    fun dismissMilestonePrompt() {
        _activeMilestonePrompt.value = null
    }

    fun handleCustomerCallTransfer() {
        val lang = RiderLanguage.fromCode(profile.value.languageCode)
        val order = activeOrder.value
        if (order == null) {
            speakAndShow("No active customer call to transfer right now.")
            return
        }
        vibrateShort()
        val prompt = RideMilestoneEngine.buildMilestonePrompt(
            stage = DeliveryMilestoneStage.CUSTOMER_CALL_HANDOFF,
            order = order,
            language = lang
        )
        _activeMilestonePrompt.value = prompt
        postBanner(prompt.spokenQuestion)
        appendCopilotTurn(isUser = false, text = prompt.spokenQuestion)
        voiceEngine.speak(prompt.spokenQuestion, lang) {
            triggerCustomerCallViaApp()
        }
    }

    fun toggleAudioNoteRecording() {
        val lang = RiderLanguage.fromCode(profile.value.languageCode)
        if (!_isRecordingAudioNote.value) {
            val started = audioRecorder.startRecording()
            if (started.isSuccess) {
                _isRecordingAudioNote.value = true
                _audioTranscriptState.value = AiResponseState.Idle
                vibrateShort()
                postBanner("Recording audio note… tap Stop to transcribe with Gemini.")
            } else {
                _audioTranscriptState.value = AiResponseState.Error(
                    started.exceptionOrNull()?.localizedMessage ?: "Could not start microphone recorder."
                )
            }
        } else {
            _isRecordingAudioNote.value = false
            vibrateShort()
            viewModelScope.launch {
                _audioTranscriptState.value = AiResponseState.Loading
                val bytesResult = withContext(Dispatchers.IO) { audioRecorder.stopAndReadBytes() }
                bytesResult.fold(
                    onSuccess = { bytes ->
                        val translateForCust = _activeMilestonePrompt.value != null
                        val result = aiService.transcribeAudioClip(
                            audioBytes = bytes,
                            language = lang,
                            translateForCustomer = translateForCust
                        )
                        _audioTranscriptState.value = result
                        if (result is AiResponseState.Success) {
                            postBanner("Transcribed: ${result.text}")
                            if (_activeMilestonePrompt.value != null) {
                                _pendingConfirmation.value = PendingVoiceConfirmation.SendChatConfirm(
                                    translatedCustomerText = result.text,
                                    spokenPrompt = "Transcribed message: ${result.text}. Say yes to send to customer or no to cancel.",
                                    buttonLabel = "Send Transcribed"
                                )
                                speakAiResponseAndAutoListen(
                                    text = "Transcribed: ${result.text}. Say yes to send to customer or no to cancel.",
                                    language = lang,
                                    expectFollowUp = true
                                )
                            }
                        }
                    },
                    onFailure = { err ->
                        _audioTranscriptState.value = AiResponseState.Error(
                            err.localizedMessage ?: "Recording failed. Try speaking for at least 1 second."
                        )
                    }
                )
            }
        }
    }

    fun closeShiftAndSaveToCloud() {
        val lang = RiderLanguage.fromCode(profile.value.languageCode)
        val report = shiftLedger.value
        vibrateShort()
        val spoken = report.buildSpokenSummary(lang)
        postBanner(spoken)
        appendCopilotTurn(isUser = false, text = spoken)
        speakAiResponseAndAutoListen(spoken, lang, expectFollowUp = false)

        val breakdownSummary = report.perAppBreakdowns.joinToString(" | ") { app ->
            "${app.platformName}: ${app.ordersCount} orders, ${String.format("%.1f", app.totalDistanceKm)} km, " +
                "fuel ₹${app.totalFuelCostInr.roundToInt()}, net ₹${app.totalNetProfitInr.roundToInt()}"
        }.ifBlank { "No completed deliveries logged yet" }

        viewModelScope.launch {
            _isSavingShiftToCloud.value = true
            val result = firestoreRepo.saveClosedShiftReport(
                report = report,
                remainingFuelPercent = report.remainingFuelPercent,
                remainingRangeKm = report.remainingRangeKm,
                appBreakdownSummary = breakdownSummary
            )
            _isSavingShiftToCloud.value = false
            result.fold(
                onSuccess = {
                    _lastCloudShiftSaveMessage.value =
                        "Shift report saved to cloud (${report.deliveriesDone} orders · ₹${report.netAfterLossesInr.roundToInt()} net · ${report.remainingFuelPercent}% fuel left)."
                },
                onFailure = { err ->
                    _lastCloudShiftSaveMessage.value =
                        "Saved locally — cloud sync note: ${err.localizedMessage ?: "sign in with Google to back up"}."
                }
            )
        }
    }

    /**
     * Speaks an AI or co-pilot response and automatically activates the microphone
     * immediately after TTS completes — zero manual tapping required.
     */
    private fun speakAiResponseAndAutoListen(
        text: String,
        language: RiderLanguage,
        expectFollowUp: Boolean
    ) {
        if (text.isBlank()) return
        if (_wisprOverlayState.value.visible && !_wisprOverlayState.value.isOnboardingSetup) {
            _wisprOverlayState.update { it.copy(assistantPrompt = text) }
        }
        voiceEngine.speak(text, language) {
            val overlay = _wisprOverlayState.value
            if (overlay.visible && !overlay.isOnboardingSetup) {
                listenInWisprLiveMode(language)
                return@speak
            }
            val needsListen = expectFollowUp || _pendingConfirmation.value != null
            if (!needsListen) return@speak

            if (VoiceForegroundService.isRunning.value) {
                VoiceForegroundService.armImmediateFollowUp(appContext)
            } else {
                val hasMic = ContextCompat.checkSelfPermission(
                    appContext,
                    Manifest.permission.RECORD_AUDIO
                ) == PackageManager.PERMISSION_GRANTED
                if (hasMic) {
                    voiceEngine.startListening(language) { spokenFollowUp ->
                        handleSpokenCommand(spokenFollowUp)
                    }
                }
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

    fun setCustomerLanguage(language: RiderLanguage) {
        _customerLanguage.value = language
    }

    /**
     * Live Two-Way Voice Interpreter Step 1:
     * Listens to what a customer says in another language, translates it into the
     * delivery rider's chosen language, and speaks it aloud to the rider.
     */
    fun listenToCustomerAndTranslateToRider() {
        val custLang = _customerLanguage.value
        val riderLang = RiderLanguage.fromCode(profile.value.languageCode)
        vibrateShort()
        _isCustomerVoiceListening.value = true
        _isRiderReplyVoiceListening.value = false
        postBanner("Listening to customer (${custLang.nativeName}) — will translate to ${riderLang.nativeName}…")
        FloatingCopilotOverlayService.updateStatus(
            context = appContext,
            statusLine = "Listening customer (${custLang.nativeName})…"
        )
        voiceEngine.startListening(custLang) { spokenCustomer ->
            _isCustomerVoiceListening.value = false
            if (spokenCustomer.isNotBlank()) {
                translateCustomerReplyAloud(spokenCustomer)
            } else {
                postBanner("Could not hear customer clearly. Tap Listen Customer to try again.")
            }
        }
    }

    /**
     * Live Two-Way Voice Interpreter Step 2:
     * Listens to the delivery rider in their own language, translates their answer into
     * the customer's chosen language, and speaks it aloud in the customer's language!
     */
    fun listenToRiderAndTranslateToCustomer() {
        val riderLang = RiderLanguage.fromCode(profile.value.languageCode)
        val custLang = _customerLanguage.value
        vibrateShort()
        _isRiderReplyVoiceListening.value = true
        _isCustomerVoiceListening.value = false
        postBanner("Speak your answer in ${riderLang.nativeName} — will speak to customer in ${custLang.nativeName}…")
        voiceEngine.startListening(riderLang) { spokenRider ->
            _isRiderReplyVoiceListening.value = false
            if (spokenRider.isNotBlank()) {
                translateRiderMessageToCustomer(spokenRider, speakAloudInCustomerLanguage = true)
            } else {
                postBanner("Could not hear your reply. Tap Speak Reply to try again.")
            }
        }
    }

    fun translateRiderMessageToCustomer(
        riderMessage: String,
        speakAloudInCustomerLanguage: Boolean = false
    ) {
        if (riderMessage.isBlank()) return
        val riderLang = RiderLanguage.fromCode(profile.value.languageCode)
        val custLang = _customerLanguage.value
        viewModelScope.launch {
            _translationState.update {
                it.copy(lastRiderOriginal = riderMessage, isTranslating = true, errorMessage = null)
            }
            val result = aiService.translateRiderMessageForCustomer(
                riderText = riderMessage,
                riderLanguage = riderLang,
                targetCustomerLanguage = "${custLang.englishName} (${custLang.nativeName})"
            )
            when (result) {
                is AiResponseState.Success -> {
                    _translationState.update {
                        it.copy(lastCustomerTranslated = result.text, isTranslating = false)
                    }
                    if (speakAloudInCustomerLanguage) {
                        postBanner("Speaking reply in ${custLang.englishName}: ${result.text}")
                        voiceEngine.speak(result.text, custLang)
                    } else {
                        val prompt = "Translated to ${custLang.englishName}: ${result.text}. Say yes to send to customer, or no to cancel."
                        _pendingConfirmation.value = PendingVoiceConfirmation.SendChatConfirm(
                            translatedCustomerText = result.text,
                            spokenPrompt = prompt,
                            buttonLabel = "Send to Customer"
                        )
                        voiceEngine.speak(prompt, riderLang)
                    }
                }
                is AiResponseState.Error -> {
                    val fallback = result.offlineFallbackText.orEmpty()
                    _translationState.update {
                        it.copy(
                            lastCustomerTranslated = fallback,
                            isTranslating = false,
                            errorMessage = result.message
                        )
                    }
                    if (speakAloudInCustomerLanguage && fallback.isNotBlank()) {
                        voiceEngine.speak(fallback, custLang)
                    }
                }
                else -> Unit
            }
        }
    }

    fun translateCustomerReplyAloud(customerMessage: String) {
        if (customerMessage.isBlank()) return
        val riderLang = RiderLanguage.fromCode(profile.value.languageCode)
        val custLang = _customerLanguage.value
        val eta = activeOrder.value?.estimatedMinutes ?: 10
        _lastClassifiedChat.value = CustomerMessageClassifier.classify(customerMessage, eta)
        activeOrder.value?.let { order ->
            viewModelScope.launch { repository.updateCustomerMessage(order.id, customerMessage) }
        }
        viewModelScope.launch {
            _translationState.update {
                it.copy(lastCustomerOriginal = customerMessage, isTranslating = true, errorMessage = null)
            }
            val result = aiService.translateCustomerReplyForRider(
                customerMessage = customerMessage,
                riderLanguage = riderLang,
                customerLanguageHint = custLang.englishName
            )
            when (result) {
                is AiResponseState.Success -> {
                    _translationState.update {
                        it.copy(lastRiderTranslatedBack = result.text, isTranslating = false)
                    }
                    postBanner("Customer (${riderLang.nativeName}): ${result.text}")
                    voiceEngine.speak(result.text, riderLang)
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
                    voiceEngine.speak(fallback, riderLang)
                }
                else -> Unit
            }
        }
    }

    /**
     * Real-time "What's today's things?" analyzer: gathers live battery, Open-Meteo weather,
     * real Room earnings, vehicle health, connected apps, and active order, then analyzes
     * and speaks the full answer strictly in the rider's chosen language.
     */
    fun analyzeTodayForRider() {
        val p = profile.value
        val lang = RiderLanguage.fromCode(p.languageCode)
        vibrateShort()
        viewModelScope.launch {
            _aiState.value = AiResponseState.Loading
            val battery = telemetryProvider.readBatteryTelemetry()
            _batteryTelemetry.value = battery

            val home = LeavingHomeBriefingEngine.resolveHomePoint(p)
            val weather = _weatherSnapshot.value ?: telemetryProvider.fetchLiveWeather(home.lat, home.lon).also {
                _weatherSnapshot.value = it
            }

            val selectedPkgs = RiderRepository.parseSelectedPackages(p.selectedPackagesCsv)
            val customApps = RiderRepository.parseCustomApps(p.customAppsSerialized)
            val connectedNames = selectedPkgs.map { RiderAppsCatalog.labelForPackage(it, customApps) }

            val result = aiService.generateTodayAnalysis(
                earnings = todayEarnings.value,
                profile = p,
                battery = battery,
                weather = weather,
                vehicleHealth = vehicleHealth.value,
                activeOrder = activeOrder.value,
                connectedAppNames = connectedNames,
                language = lang
            )
            _aiState.value = result
            val spokenText = when (result) {
                is AiResponseState.Success -> result.text
                is AiResponseState.Error -> result.offlineFallbackText.orEmpty()
                else -> ""
            }
            if (spokenText.isNotBlank()) {
                appendCopilotTurn(isUser = false, text = spokenText)
                postBanner("Today's Analysis (${lang.nativeName}): $spokenText")
                FloatingCopilotOverlayService.updateStatus(
                    context = appContext,
                    statusLine = spokenText.take(64)
                )
                speakAiResponseAndAutoListen(spokenText, lang, expectFollowUp = true)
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
        speakAiResponseAndAutoListen(prompt, lang, expectFollowUp = true)
    }

    fun requestEndOfDaySummary(speakAloud: Boolean = true) {
        val lang = RiderLanguage.fromCode(profile.value.languageCode)
        viewModelScope.launch {
            _eodAiState.value = AiResponseState.Loading
            val result = aiService.generateEndOfDaySummary(todayEarnings.value, profile.value, lang)
            _eodAiState.value = result
            if (speakAloud) {
                val spoken = when (result) {
                    is AiResponseState.Success -> result.text
                    is AiResponseState.Error -> result.offlineFallbackText.orEmpty()
                    else -> ""
                }
                if (spoken.isNotBlank()) {
                    appendCopilotTurn(isUser = false, text = spoken)
                    speakAiResponseAndAutoListen(spoken, lang, expectFollowUp = true)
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
                val prompt = "Great, $city! Your assistant name is Rider Bol. Say keep it, or say any custom name you want."
                _wisprOverlayState.update { it.copy(assistantPrompt = prompt) }
                voiceEngine.speak(prompt, language) {
                    listenForVoiceSetupAnswer(language)
                }
            }
            VoiceSetupStep.COMPLETE -> {
                val finalName = current.capturedName.trim().ifBlank { profile.value.name.ifBlank { "Rider" } }
                val spokenCity = current.capturedCity.trim().ifBlank { "Bengaluru" }
                val matchedCity = IndianCityFuelTable.findByCityName(spokenCity)
                val finalWakeName = current.capturedAssistantName.trim().ifBlank { WakeWordMatcher.DEFAULT_WAKE_NAME }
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
                    val donePrompt = "All set $finalName! Say $finalWakeName anytime while riding."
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
                val extractedWake = if (lower.contains("keep") || lower.contains("default") || lower.contains("same") || lower.contains("rider bol")) {
                    WakeWordMatcher.DEFAULT_WAKE_NAME
                } else {
                    cleaned
                        .replace(Regex("(?i)^(call you|your name is|name is|hey|ok|okay)\\s+"), "")
                        .trim()
                        .split(Regex("\\s+"))
                        .take(2)
                        .joinToString(" ") { part -> part.replaceFirstChar { it.uppercase() } }
                        .ifBlank { WakeWordMatcher.DEFAULT_WAKE_NAME }
                }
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
        val wakeName = p.assistantName.ifBlank { WakeWordMatcher.DEFAULT_WAKE_NAME }
        _wisprOverlayState.value = WisprVoiceOverlayState(
            visible = true,
            isOnboardingSetup = false,
            assistantPrompt = "$wakeName is listening…"
        )
        voiceEngine.speak("Yes, listening.", lang) {
            listenInWisprLiveMode(lang)
        }
    }

    private fun listenInWisprLiveMode(language: RiderLanguage, retryAttempt: Int = 0) {
        val state = _wisprOverlayState.value
        if (!state.visible || state.isOnboardingSetup) return
        voiceEngine.startListening(
            language = language,
            onErrorCallback = { errorCode ->
                if (_wisprOverlayState.value.visible && !_wisprOverlayState.value.isOnboardingSetup) {
                    val isRetryable = errorCode == android.speech.SpeechRecognizer.ERROR_NO_MATCH ||
                        errorCode == android.speech.SpeechRecognizer.ERROR_SPEECH_TIMEOUT ||
                        errorCode == android.speech.SpeechRecognizer.ERROR_RECOGNIZER_BUSY
                    if (isRetryable && retryAttempt < 1) {
                        _wisprOverlayState.update {
                            it.copy(assistantPrompt = "Listening again in ${language.nativeName}…")
                        }
                        viewModelScope.launch {
                            delay(280L)
                            if (_wisprOverlayState.value.visible &&
                                !_wisprOverlayState.value.isOnboardingSetup &&
                                voiceState.value == VoiceState.IDLE
                            ) {
                                listenInWisprLiveMode(language, retryAttempt = retryAttempt + 1)
                            }
                        }
                    } else {
                        _wisprOverlayState.update {
                            it.copy(assistantPrompt = "Didn't catch that — tap the mic or speak again")
                        }
                    }
                }
            }
        ) { spoken ->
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
                _wisprOverlayState.update { it.copy(assistantPrompt = "Tap the mic or speak again") }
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
        cloudShiftReportsJob?.cancel()
        audioRecorder.cleanup()
        voiceEngine.release()
    }
}
