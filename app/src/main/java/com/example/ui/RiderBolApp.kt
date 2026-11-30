package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CurrencyRupee
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.CurrencyRupee
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.briefing.LeavingHomeBriefingSnapshot
import com.example.cloud.CloudShiftReport
import com.example.cloud.RiderAuthManager
import com.example.connector.RiderAppAction
import com.example.copilot.ClassifiedCustomerMessage
import com.example.copilot.RiderSituationPlan
import com.example.core.CompetitionAssessment
import com.example.core.InstalledLauncherApp
import com.example.core.RiderLanguage
import com.example.core.VehicleHealthSnapshot
import com.example.data.DailyEarningsSummary
import com.example.data.InspectorLogEntity
import com.example.data.OrderRecordEntity
import com.example.data.OrderStatus
import com.example.data.RiderProfileEntity
import com.example.earnings.RiderSupportTicket
import com.example.orderbrief.AvailableDeliveriesBriefing
import com.example.orderbrief.MilestonePermissionPrompt
import com.example.orderbrief.OrderRankingStrategy
import com.example.orderbrief.RankedOrderOffer
import com.example.orderbrief.RideLifecycleSnapshot
import com.example.orderbrief.ShiftLedgerReport
import com.example.routing.AlternateRouteOption
import com.example.routing.GeoPointData
import com.example.routing.RouteSummary
import com.example.telemetry.BatteryTelemetry
import com.example.telemetry.WeatherSnapshot
import com.example.core.RiderAppsCatalog
import com.example.data.RiderRepository
import com.example.ui.components.RiderAtmosphericBackdrop
import com.example.ui.components.WisprVoiceCopilotOverlay
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.ConnectorScreen
import com.example.ui.screens.IntroScreen
import com.example.ui.screens.PlanEarningsScreen
import com.example.ui.screens.ProfileScreen
import com.example.ui.screens.RideCockpitScreen
import com.example.ui.screens.RouteBriefingMapScreen
import com.example.ui.theme.RiderBolTheme
import com.example.voice.AiResponseState
import com.example.voice.ContinuousVoiceMode
import com.example.voice.CopilotChatTurn
import com.example.voice.RiderAiModelMode
import com.example.voice.ShiftCoachUiState
import com.example.voice.VoiceState
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth

enum class RiderTab(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
) {
    RIDE("Home", Icons.Filled.Home, Icons.Outlined.Home, "tab_ride"),
    ROUTE("Route", Icons.Filled.Map, Icons.Outlined.Map, "tab_route"),
    PLAN("Earnings", Icons.Filled.CurrencyRupee, Icons.Outlined.CurrencyRupee, "tab_plan"),
    CONNECTOR("Apps", Icons.Filled.Apps, Icons.Outlined.Apps, "tab_connector"),
    PROFILE("Profile", Icons.Filled.Person, Icons.Outlined.Person, "tab_profile")
}

private enum class AppStage { INTRO, AUTH, COCKPIT }

@Composable
fun RiderBolApp(
    viewModel: RiderBolViewModel = viewModel()
) {
    val context = LocalContext.current
    val profile by viewModel.profile.collectAsStateWithLifecycle()
    val activeOrder by viewModel.activeOrder.collectAsStateWithLifecycle()
    val allOrders by viewModel.allOrders.collectAsStateWithLifecycle()
    val todayEarnings by viewModel.todayEarnings.collectAsStateWithLifecycle()
    val inspectorLogs by viewModel.inspectorLogs.collectAsStateWithLifecycle()
    val voiceState by viewModel.voiceState.collectAsStateWithLifecycle()
    val voiceControlMode by viewModel.voiceControlMode.collectAsStateWithLifecycle()
    val lastVoiceCommand by viewModel.lastVoiceCommand.collectAsStateWithLifecycle()
    val voiceRmsDb by viewModel.voiceRmsDb.collectAsStateWithLifecycle()
    val partialTranscript by viewModel.partialTranscript.collectAsStateWithLifecycle()
    val voiceError by viewModel.voiceError.collectAsStateWithLifecycle()
    val missingTtsLanguage by viewModel.missingTtsLanguage.collectAsStateWithLifecycle()
    val offlineSpeechPackHint by viewModel.offlineSpeechPackHint.collectAsStateWithLifecycle()
    val isVoiceForegroundActive by viewModel.isVoiceForegroundActive.collectAsStateWithLifecycle()
    val continuousVoiceMode by viewModel.continuousVoiceMode.collectAsStateWithLifecycle()
    val vehicleHealth by viewModel.vehicleHealth.collectAsStateWithLifecycle()
    val situationPlan by viewModel.situationPlan.collectAsStateWithLifecycle()
    val lastClassifiedChat by viewModel.lastClassifiedChat.collectAsStateWithLifecycle()
    val competitionAssessment by viewModel.competitionAssessment.collectAsStateWithLifecycle()
    val pendingConfirmation by viewModel.pendingConfirmation.collectAsStateWithLifecycle()
    val autoAcceptUndo by viewModel.autoAcceptUndo.collectAsStateWithLifecycle()
    val aiState by viewModel.aiState.collectAsStateWithLifecycle()
    val shiftCoachState by viewModel.shiftCoachState.collectAsStateWithLifecycle()
    val copilotHistory by viewModel.copilotHistory.collectAsStateWithLifecycle()
    val eodAiState by viewModel.eodAiState.collectAsStateWithLifecycle()
    val translationState by viewModel.translationState.collectAsStateWithLifecycle()
    val connectorPermissions by viewModel.connectorPermissions.collectAsStateWithLifecycle()
    val isInspectorRecording by viewModel.isInspectorRecording.collectAsStateWithLifecycle()
    val lastAccessibilitySummary by viewModel.lastAccessibilitySummary.collectAsStateWithLifecycle()
    val batteryTelemetry by viewModel.batteryTelemetry.collectAsStateWithLifecycle()
    val weatherSnapshot by viewModel.weatherSnapshot.collectAsStateWithLifecycle()
    val cityDetectionNote by viewModel.cityDetectionNote.collectAsStateWithLifecycle()
    val statusBanner by viewModel.statusBanner.collectAsStateWithLifecycle()
    val sosDialogVisible by viewModel.sosDialogVisible.collectAsStateWithLifecycle()
    val installedApps by viewModel.installedApps.collectAsStateWithLifecycle()
    val riderPosition by viewModel.riderPosition.collectAsStateWithLifecycle()
    val routeSummary by viewModel.routeSummary.collectAsStateWithLifecycle()
    val isRouteLoading by viewModel.isRouteLoading.collectAsStateWithLifecycle()
    val lastLeavingHomeBriefing by viewModel.lastLeavingHomeBriefing.collectAsStateWithLifecycle()
    val wisprOverlayState by viewModel.wisprOverlayState.collectAsStateWithLifecycle()
    val customerLanguage by viewModel.customerLanguage.collectAsStateWithLifecycle()
    val isCustomerVoiceListening by viewModel.isCustomerVoiceListening.collectAsStateWithLifecycle()
    val isRiderReplyVoiceListening by viewModel.isRiderReplyVoiceListening.collectAsStateWithLifecycle()
    val activeDeliveryAppLabel by viewModel.activeDeliveryAppLabel.collectAsStateWithLifecycle()
    val activeDeliveryAppPackage by viewModel.activeDeliveryAppPackage.collectAsStateWithLifecycle()
    val rideLifecycle by viewModel.rideLifecycle.collectAsStateWithLifecycle()
    val rankedOffers by viewModel.rankedOffers.collectAsStateWithLifecycle()
    val rankingStrategy by viewModel.rankingStrategy.collectAsStateWithLifecycle()
    val shiftLedger by viewModel.shiftLedger.collectAsStateWithLifecycle()
    val supportTickets by viewModel.supportTickets.collectAsStateWithLifecycle()
    val activeMilestonePrompt by viewModel.activeMilestonePrompt.collectAsStateWithLifecycle()
    val availableDeliveriesBriefing by viewModel.availableDeliveriesBriefing.collectAsStateWithLifecycle()
    val alternateRoutes by viewModel.alternateRoutes.collectAsStateWithLifecycle()
    val isAlternateRoutesLoading by viewModel.isAlternateRoutesLoading.collectAsStateWithLifecycle()
    val aiModelMode by viewModel.aiModelMode.collectAsStateWithLifecycle()
    val isRecordingAudioNote by viewModel.isRecordingAudioNote.collectAsStateWithLifecycle()
    val audioTranscriptState by viewModel.audioTranscriptState.collectAsStateWithLifecycle()
    val savedCloudShiftReports by viewModel.savedCloudShiftReports.collectAsStateWithLifecycle()
    val isSavingShiftToCloud by viewModel.isSavingShiftToCloud.collectAsStateWithLifecycle()
    val lastCloudShiftSaveMessage by viewModel.lastCloudShiftSaveMessage.collectAsStateWithLifecycle()

    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    var firebaseUser by remember { mutableStateOf<FirebaseUser?>(Firebase.auth.currentUser) }
    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            firebaseUser = auth.currentUser
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose { Firebase.auth.removeAuthStateListener(listener) }
    }

    var currentTab by rememberSaveable { mutableStateOf(RiderTab.RIDE) }

    val stage = when {
        !profile.hasCompletedIntro -> AppStage.INTRO
        firebaseUser == null -> AppStage.AUTH
        else -> AppStage.COCKPIT
    }

    RiderBolTheme(darkTheme = profile.darkThemeEnabled) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            RiderAtmosphericBackdrop(
                accentGlow = MaterialTheme.colorScheme.primary,
                secondaryGlow = MaterialTheme.colorScheme.secondaryContainer
            ) {
            AnimatedContent(
                targetState = stage,
                transitionSpec = {
                    val forward = targetState.ordinal >= initialState.ordinal
                    (fadeIn(tween(240, easing = FastOutSlowInEasing)) +
                        slideInHorizontally(tween(240)) { if (forward) it / 8 else -it / 8 }) togetherWith
                        (fadeOut(tween(160)) +
                            slideOutHorizontally(tween(180)) { if (forward) -it / 10 else it / 10 })
                },
                label = "app_stage_transition"
            ) { activeStage ->
                when (activeStage) {
                    AppStage.INTRO -> {
                        IntroScreen(
                            initialLanguage = RiderLanguage.fromCode(profile.languageCode),
                            initialAssistantName = profile.assistantName,
                            missingTtsLanguage = missingTtsLanguage,
                            onPreviewLanguage = { viewModel.previewLanguageVoice(it) },
                            onPreviewAssistantName = { name, lang -> viewModel.previewAssistantGreeting(name, lang) },
                            onInstallTtsVoice = { viewModel.openInstallTtsVoices(context) },
                            onStartVoiceSetup = { lang -> viewModel.startHandsFreeVoiceSetup(lang) },
                            onContinue = { lang, name -> viewModel.completeIntro(lang, name) }
                        )
                    }

                    AppStage.AUTH -> {
                        BackHandler { viewModel.replayIntro() }
                        AuthScreen(
                            initialName = profile.name,
                            initialPhone = profile.phoneNumber.removePrefix("+91"),
                            cityName = profile.cityName,
                            selectedLanguage = RiderLanguage.fromCode(profile.languageCode),
                            onBackToIntro = { viewModel.replayIntro() },
                            onAutoDetectCity = { viewModel.autoDetectCityAndFuelPrice() },
                            onStartVoiceSetup = {
                                viewModel.startHandsFreeVoiceSetup(RiderLanguage.fromCode(profile.languageCode))
                            },
                            onAuthenticated = { name, phone ->
                                viewModel.completePlaceholderLogin(name, phone)
                            }
                        )
                    }

                    AppStage.COCKPIT -> {
                        val authedUser = firebaseUser
                        if (authedUser != null) {
                            key(authedUser.uid) {
                                LaunchedEffect(authedUser.uid) {
                                    viewModel.onFirebaseUserAuthenticated(authedUser.uid, authedUser.displayName)
                                }
                                if (currentTab != RiderTab.RIDE) {
                                    BackHandler { currentTab = RiderTab.RIDE }
                                }

                                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                            val isWideScreen = maxWidth >= 600.dp

                            if (isWideScreen) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .windowInsetsPadding(WindowInsets.safeDrawing)
                                ) {
                                    NavigationRail(
                                        containerColor = MaterialTheme.colorScheme.surface,
                                        modifier = Modifier.fillMaxHeight()
                                    ) {
                                        Spacer(Modifier.height(12.dp))
                                        RiderTab.entries.forEach { tab ->
                                            val selected = currentTab == tab
                                            val iconScale by animateFloatAsState(
                                                targetValue = if (selected) 1.14f else 1f,
                                                animationSpec = spring(
                                                    dampingRatio = Spring.DampingRatioMediumBouncy,
                                                    stiffness = Spring.StiffnessMedium
                                                ),
                                                label = "rail_icon_scale"
                                            )
                                            NavigationRailItem(
                                                selected = selected,
                                                onClick = { currentTab = tab },
                                                icon = {
                                                    Icon(
                                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                                        contentDescription = tab.label,
                                                        modifier = Modifier.graphicsLayer {
                                                            scaleX = iconScale
                                                            scaleY = iconScale
                                                        }
                                                    )
                                                },
                                                label = { Text(tab.label) },
                                                colors = NavigationRailItemDefaults.colors(
                                                    selectedIconColor = MaterialTheme.colorScheme.primary,
                                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer
                                                ),
                                                modifier = Modifier.testTag(tab.testTag)
                                            )
                                        }
                                    }
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxHeight(),
                                        contentAlignment = Alignment.TopCenter
                                    ) {
                                        Box(modifier = Modifier.widthIn(max = 760.dp).fillMaxSize()) {
                                            AnimatedTabHost(
                                                currentTab = currentTab,
                                                viewModel = viewModel,
                                                profile = profile,
                                                activeOrder = activeOrder,
                                                competitionAssessment = competitionAssessment,
                                                situationPlan = situationPlan,
                                                lastClassifiedChat = lastClassifiedChat,
                                                vehicleHealth = vehicleHealth,
                                                allOrders = allOrders,
                                                todayEarnings = todayEarnings,
                                                inspectorLogs = inspectorLogs,
                                                installedApps = installedApps,
                                                voiceState = voiceState,
                                                continuousVoiceMode = continuousVoiceMode,
                                                voiceControlMode = voiceControlMode,
                                                lastVoiceCommand = lastVoiceCommand,
                                                voiceRmsDb = voiceRmsDb,
                                                partialTranscript = partialTranscript,
                                                voiceError = voiceError,
                                                missingTtsLanguage = missingTtsLanguage,
                                                offlineSpeechPackHint = offlineSpeechPackHint,
                                                isVoiceForegroundActive = isVoiceForegroundActive,
                                                activeDeliveryAppLabel = activeDeliveryAppLabel,
                                                activeDeliveryAppPackage = activeDeliveryAppPackage,
                                                pendingConfirmation = pendingConfirmation,
                                                autoAcceptUndo = autoAcceptUndo,
                                                aiState = aiState,
                                                shiftCoachState = shiftCoachState,
                                                copilotHistory = copilotHistory,
                                                eodAiState = eodAiState,
                                                translationState = translationState,
                                                customerLanguage = customerLanguage,
                                                isCustomerVoiceListening = isCustomerVoiceListening,
                                                isRiderReplyVoiceListening = isRiderReplyVoiceListening,
                                                connectorPermissions = connectorPermissions,
                                                isInspectorRecording = isInspectorRecording,
                                                lastAccessibilitySummary = lastAccessibilitySummary,
                                                batteryTelemetry = batteryTelemetry,
                                                weatherSnapshot = weatherSnapshot,
                                                cityDetectionNote = cityDetectionNote,
                                                statusBanner = statusBanner,
                                                riderPosition = riderPosition,
                                                routeSummary = routeSummary,
                                                isRouteLoading = isRouteLoading,
                                                lastLeavingHomeBriefing = lastLeavingHomeBriefing,
                                                rideLifecycle = rideLifecycle,
                                                rankedOffers = rankedOffers,
                                                rankingStrategy = rankingStrategy,
                                                shiftLedger = shiftLedger,
                                                supportTickets = supportTickets,
                                                activeMilestonePrompt = activeMilestonePrompt,
                                                availableDeliveriesBriefing = availableDeliveriesBriefing,
                                                alternateRoutes = alternateRoutes,
                                                isAlternateRoutesLoading = isAlternateRoutesLoading,
                                                aiModelMode = aiModelMode,
                                                isRecordingAudioNote = isRecordingAudioNote,
                                                audioTranscriptState = audioTranscriptState,
                                                savedCloudShiftReports = savedCloudShiftReports,
                                                isSavingShiftToCloud = isSavingShiftToCloud,
                                                lastCloudShiftSaveMessage = lastCloudShiftSaveMessage,
                                                onGoogleSignOut = {
                                                    RiderAuthManager.signOut(
                                                        credentialManager = credentialManager,
                                                        scope = scope,
                                                        onBeforeAuthSignOut = { viewModel.onBeforeFirebaseSignOut() },
                                                        onSignOutComplete = { viewModel.signOutLocal() }
                                                    )
                                                },
                                                onSelectTab = { currentTab = it }
                                            )
                                        }
                                    }
                                }
                            } else {
                                Scaffold(
                                    containerColor = Color.Transparent,
                                    contentWindowInsets = WindowInsets.safeDrawing,
                                    bottomBar = {
                                        NavigationBar(
                                            containerColor = MaterialTheme.colorScheme.surface,
                                            tonalElevation = 4.dp,
                                            windowInsets = WindowInsets.navigationBars
                                        ) {
                                            RiderTab.entries.forEach { tab ->
                                                val selected = currentTab == tab
                                                val iconScale by animateFloatAsState(
                                                    targetValue = if (selected) 1.15f else 1f,
                                                    animationSpec = spring(
                                                        dampingRatio = Spring.DampingRatioMediumBouncy,
                                                        stiffness = Spring.StiffnessMedium
                                                    ),
                                                    label = "bar_icon_scale"
                                                )
                                                NavigationBarItem(
                                                    selected = selected,
                                                    onClick = { currentTab = tab },
                                                    icon = {
                                                        Icon(
                                                            imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                                            contentDescription = tab.label,
                                                            modifier = Modifier.graphicsLayer {
                                                                scaleX = iconScale
                                                                scaleY = iconScale
                                                            }
                                                        )
                                                    },
                                                    label = { Text(tab.label, style = MaterialTheme.typography.labelMedium) },
                                                    colors = NavigationBarItemDefaults.colors(
                                                        selectedIconColor = MaterialTheme.colorScheme.primary,
                                                        selectedTextColor = MaterialTheme.colorScheme.primary,
                                                        indicatorColor = MaterialTheme.colorScheme.primaryContainer
                                                    ),
                                                    modifier = Modifier.testTag(tab.testTag)
                                                )
                                            }
                                        }
                                    }
                                ) { innerPadding ->
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .padding(innerPadding)
                                    ) {
                                        AnimatedTabHost(
                                            currentTab = currentTab,
                                            viewModel = viewModel,
                                            profile = profile,
                                            activeOrder = activeOrder,
                                            competitionAssessment = competitionAssessment,
                                            situationPlan = situationPlan,
                                            lastClassifiedChat = lastClassifiedChat,
                                            vehicleHealth = vehicleHealth,
                                            allOrders = allOrders,
                                            todayEarnings = todayEarnings,
                                            inspectorLogs = inspectorLogs,
                                            installedApps = installedApps,
                                            voiceState = voiceState,
                                            continuousVoiceMode = continuousVoiceMode,
                                            voiceControlMode = voiceControlMode,
                                            lastVoiceCommand = lastVoiceCommand,
                                            voiceRmsDb = voiceRmsDb,
                                            partialTranscript = partialTranscript,
                                            voiceError = voiceError,
                                            missingTtsLanguage = missingTtsLanguage,
                                            offlineSpeechPackHint = offlineSpeechPackHint,
                                            isVoiceForegroundActive = isVoiceForegroundActive,
                                            activeDeliveryAppLabel = activeDeliveryAppLabel,
                                            activeDeliveryAppPackage = activeDeliveryAppPackage,
                                            pendingConfirmation = pendingConfirmation,
                                            autoAcceptUndo = autoAcceptUndo,
                                            aiState = aiState,
                                            shiftCoachState = shiftCoachState,
                                            copilotHistory = copilotHistory,
                                            eodAiState = eodAiState,
                                            translationState = translationState,
                                            customerLanguage = customerLanguage,
                                            isCustomerVoiceListening = isCustomerVoiceListening,
                                            isRiderReplyVoiceListening = isRiderReplyVoiceListening,
                                            connectorPermissions = connectorPermissions,
                                            isInspectorRecording = isInspectorRecording,
                                            lastAccessibilitySummary = lastAccessibilitySummary,
                                            batteryTelemetry = batteryTelemetry,
                                            weatherSnapshot = weatherSnapshot,
                                            cityDetectionNote = cityDetectionNote,
                                            statusBanner = statusBanner,
                                            riderPosition = riderPosition,
                                            routeSummary = routeSummary,
                                            isRouteLoading = isRouteLoading,
                                            lastLeavingHomeBriefing = lastLeavingHomeBriefing,
                                            rideLifecycle = rideLifecycle,
                                            rankedOffers = rankedOffers,
                                            rankingStrategy = rankingStrategy,
                                            shiftLedger = shiftLedger,
                                            supportTickets = supportTickets,
                                            activeMilestonePrompt = activeMilestonePrompt,
                                            availableDeliveriesBriefing = availableDeliveriesBriefing,
                                            alternateRoutes = alternateRoutes,
                                            isAlternateRoutesLoading = isAlternateRoutesLoading,
                                            aiModelMode = aiModelMode,
                                            isRecordingAudioNote = isRecordingAudioNote,
                                            audioTranscriptState = audioTranscriptState,
                                            savedCloudShiftReports = savedCloudShiftReports,
                                            isSavingShiftToCloud = isSavingShiftToCloud,
                                            lastCloudShiftSaveMessage = lastCloudShiftSaveMessage,
                                            onGoogleSignOut = {
                                                RiderAuthManager.signOut(
                                                    credentialManager = credentialManager,
                                                    scope = scope,
                                                    onBeforeAuthSignOut = { viewModel.onBeforeFirebaseSignOut() },
                                                    onSignOutComplete = { viewModel.signOutLocal() }
                                                )
                                            },
                                            onSelectTab = { currentTab = it }
                                        )
                                    }
                                }
                            }
                                }
                            }
                        }
                    }
                }
            }

            if (sosDialogVisible) {
                AlertDialog(
                    onDismissRequest = { viewModel.dismissSosDialog() },
                    icon = {
                        Icon(
                            imageVector = Icons.Default.Warning,
                            contentDescription = "Emergency SOS alert",
                            tint = MaterialTheme.colorScheme.error
                        )
                    },
                    title = { Text("Rider Emergency SOS") },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "Emergency Contact: ${profile.sosContactName} (${profile.sosContactPhone})",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = "Tap below to dial immediately or send a pre-filled emergency SMS with your city (${profile.cityName}).",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    },
                    confirmButton = {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = {
                                    viewModel.dismissSosDialog()
                                    viewModel.launchSosDialer(context)
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 56.dp)
                                    .testTag("sos_call_confirm_button")
                            ) {
                                Icon(Icons.Default.Call, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("Dial ${profile.sosContactPhone}")
                            }
                            OutlinedButton(
                                onClick = {
                                    viewModel.dismissSosDialog()
                                    viewModel.launchSosSms(context)
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 56.dp)
                                    .testTag("sos_sms_confirm_button")
                            ) {
                                Icon(Icons.Default.Sms, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("Send Emergency SMS")
                            }
                        }
                    },
                    dismissButton = {
                        TextButton(
                            onClick = { viewModel.dismissSosDialog() },
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text("Cancel")
                        }
                    }
                )
            }

            // Full-Screen Wispr Flow Liquid Orb Voice Co-Pilot & Hands-Free Setup Overlay
            AnimatedVisibility(
                visible = wisprOverlayState.visible,
                enter = fadeIn(tween(220)) + scaleIn(initialScale = 0.96f, animationSpec = tween(220)),
                exit = fadeOut(tween(180)) + scaleOut(targetScale = 0.97f, animationSpec = tween(180))
            ) {
                BackHandler { viewModel.closeWisprOverlay() }
                val isOverlayAiProcessing = aiState is AiResponseState.Loading ||
                    aiState is AiResponseState.Streaming ||
                    eodAiState is AiResponseState.Loading ||
                    translationState.isTranslating
                val fallbackSelectedApp = remember(profile.selectedPackagesCsv, profile.customAppsSerialized) {
                    val selectedPkgs = RiderRepository.parseSelectedPackages(profile.selectedPackagesCsv)
                    val customApps = RiderRepository.parseCustomApps(profile.customAppsSerialized)
                    (customApps + RiderAppsCatalog.builtInApps)
                        .firstOrNull { it.packageName.isNotBlank() && it.packageName in selectedPkgs }
                }
                val overlayAppLabel = activeDeliveryAppLabel?.takeIf { it.isNotBlank() } ?: fallbackSelectedApp?.name
                val overlayAppPackage = activeDeliveryAppPackage?.takeIf { it.isNotBlank() } ?: fallbackSelectedApp?.packageName
                WisprVoiceCopilotOverlay(
                    state = wisprOverlayState,
                    assistantName = profile.assistantName,
                    language = RiderLanguage.fromCode(profile.languageCode),
                    voiceState = voiceState,
                    rmsDb = voiceRmsDb,
                    partialTranscript = partialTranscript,
                    isAiProcessing = isOverlayAiProcessing,
                    activeDeliveryAppLabel = overlayAppLabel,
                    activeDeliveryAppPackage = overlayAppPackage,
                    copilotHistory = copilotHistory,
                    onQuickPrompt = { viewModel.askGeminiOrderQuestion(it) },
                    onTapOrb = { viewModel.handleWisprOrbTap() },
                    onStopSpeaking = { viewModel.stopSpeaking() },
                    onSkipStep = { viewModel.skipVoiceSetupStep() },
                    onClose = { viewModel.closeWisprOverlay() }
                )
            }
            }
        }
    }
}

@Composable
private fun AnimatedTabHost(
    currentTab: RiderTab,
    viewModel: RiderBolViewModel,
    profile: RiderProfileEntity,
    activeOrder: OrderRecordEntity?,
    competitionAssessment: CompetitionAssessment?,
    situationPlan: RiderSituationPlan,
    lastClassifiedChat: ClassifiedCustomerMessage?,
    vehicleHealth: VehicleHealthSnapshot,
    allOrders: List<OrderRecordEntity>,
    todayEarnings: DailyEarningsSummary,
    inspectorLogs: List<InspectorLogEntity>,
    installedApps: List<InstalledLauncherApp>,
    voiceState: VoiceState,
    continuousVoiceMode: ContinuousVoiceMode,
    voiceControlMode: VoiceControlMode,
    lastVoiceCommand: VoiceCommandFeedback?,
    voiceRmsDb: Float,
    partialTranscript: String,
    voiceError: String?,
    missingTtsLanguage: RiderLanguage?,
    offlineSpeechPackHint: String?,
    isVoiceForegroundActive: Boolean,
    activeDeliveryAppLabel: String?,
    activeDeliveryAppPackage: String?,
    pendingConfirmation: PendingVoiceConfirmation?,
    autoAcceptUndo: AutoAcceptUndoWindow?,
    aiState: AiResponseState,
    shiftCoachState: ShiftCoachUiState,
    copilotHistory: List<CopilotChatTurn>,
    eodAiState: AiResponseState,
    translationState: TranslationExchangeState,
    customerLanguage: RiderLanguage,
    isCustomerVoiceListening: Boolean,
    isRiderReplyVoiceListening: Boolean,
    connectorPermissions: ConnectorPermissionState,
    isInspectorRecording: Boolean,
    lastAccessibilitySummary: String,
    batteryTelemetry: BatteryTelemetry,
    weatherSnapshot: WeatherSnapshot?,
    cityDetectionNote: String,
    statusBanner: CockpitBannerMessage?,
    riderPosition: GeoPointData,
    routeSummary: RouteSummary?,
    isRouteLoading: Boolean,
    lastLeavingHomeBriefing: LeavingHomeBriefingSnapshot?,
    rideLifecycle: RideLifecycleSnapshot,
    rankedOffers: List<RankedOrderOffer>,
    rankingStrategy: OrderRankingStrategy,
    shiftLedger: ShiftLedgerReport,
    supportTickets: List<RiderSupportTicket>,
    activeMilestonePrompt: MilestonePermissionPrompt?,
    availableDeliveriesBriefing: AvailableDeliveriesBriefing?,
    alternateRoutes: List<AlternateRouteOption>,
    isAlternateRoutesLoading: Boolean,
    aiModelMode: RiderAiModelMode,
    isRecordingAudioNote: Boolean,
    audioTranscriptState: AiResponseState,
    savedCloudShiftReports: List<CloudShiftReport>,
    isSavingShiftToCloud: Boolean,
    lastCloudShiftSaveMessage: String?,
    onGoogleSignOut: () -> Unit,
    onSelectTab: (RiderTab) -> Unit
) {
    val context = LocalContext.current
    AnimatedContent(
        targetState = currentTab,
        transitionSpec = {
            val slideRight = targetState.ordinal > initialState.ordinal
            (fadeIn(tween(200, easing = FastOutSlowInEasing)) +
                slideInHorizontally(tween(200)) { if (slideRight) it / 14 else -it / 14 }) togetherWith
                (fadeOut(tween(140)) +
                    slideOutHorizontally(tween(160)) { if (slideRight) -it / 16 else it / 16 })
        },
        label = "tab_content_transition"
    ) { tab ->
        when (tab) {
            RiderTab.RIDE -> RideCockpitScreen(
                profile = profile,
                todayEarnings = todayEarnings,
                activeOrder = activeOrder,
                competitionAssessment = competitionAssessment,
                situationPlan = situationPlan,
                lastClassifiedChat = lastClassifiedChat,
                voiceState = voiceState,
                continuousVoiceMode = continuousVoiceMode,
                voiceControlMode = voiceControlMode,
                rmsDb = voiceRmsDb,
                partialTranscript = partialTranscript,
                voiceError = voiceError,
                offlineSpeechPackHint = offlineSpeechPackHint,
                lastVoiceCommand = lastVoiceCommand,
                voicePhraseBank = viewModel.getVoicePhraseBank(RiderLanguage.fromCode(profile.languageCode)),
                isVoiceForegroundActive = isVoiceForegroundActive,
                activeDeliveryAppLabel = activeDeliveryAppLabel,
                activeDeliveryAppPackage = activeDeliveryAppPackage,
                pendingConfirmation = pendingConfirmation,
                autoAcceptUndo = autoAcceptUndo,
                aiState = aiState,
                shiftCoachState = shiftCoachState,
                copilotHistory = copilotHistory,
                translationState = translationState,
                customerLanguage = customerLanguage,
                isCustomerVoiceListening = isCustomerVoiceListening,
                isRiderReplyVoiceListening = isRiderReplyVoiceListening,
                connectorState = connectorPermissions,
                banner = statusBanner,
                onEnsureAutoMicStarted = { viewModel.ensureAutoHandsFreeMicStarted() },
                onAnalyzeToday = { viewModel.analyzeTodayForRider() },
                onRefreshAiShiftCoach = { viewModel.refreshAiShiftCoach(speakAloud = false) },
                onSpeakAiShiftCoach = { viewModel.speakAiShiftCoach() },
                onClearCopilotHistory = { viewModel.clearCopilotHistory() },
                onToggleListening = { viewModel.toggleVoiceListening(VoiceControlMode.GENERAL) },
                onStartAiSupportVoice = { viewModel.toggleVoiceListening(VoiceControlMode.AI_SUPPORT) },
                onStartNavigation = { viewModel.startNavigationForActiveOrder() },
                onStopSpeaking = { viewModel.stopSpeaking() },
                onToggleForegroundService = { viewModel.setVoiceForegroundEnabled(it) },
                onUpdateAssistantWake = { name, enabled -> viewModel.updateAssistantWakeSettings(name, enabled) },
                liveScreenBadge = viewModel.liveScreenContext.collectAsStateWithLifecycle().value?.let {
                    "${it.appLabel} · ${it.subScreen.humanTitle}"
                },
                onUpdateVoiceMatch = { enabled, level -> viewModel.updateVoiceMatchSettings(enabled, level) },
                onRequestConfirmedOrderAction = { action, status ->
                    viewModel.requestOrderActionConfirmation(action, status)
                },
                onDirectPickedUpAction = {
                    viewModel.executeOrderActionConfirmed(RiderAppAction.PICKED_UP, OrderStatus.PICKED_UP)
                },
                onConfirmPendingVoice = { viewModel.confirmPendingVoiceAction() },
                onCancelPendingVoice = { viewModel.cancelPendingVoiceAction() },
                onUndoAutoAccept = { viewModel.undoAutoAccept() },
                onReadBrief = { viewModel.requestAiOrderBrief() },
                onCheckCompetition = { viewModel.evaluateOrderCompetition() },
                onAskQuestion = { viewModel.askGeminiOrderQuestion(it) },
                onQuickReply = { viewModel.prepareQuickReplyWithConfirmation(it) },
                onCallCustomer = { viewModel.triggerCustomerCallViaApp() },
                onSelectCustomerLanguage = { viewModel.setCustomerLanguage(it) },
                onListenCustomerVoice = { viewModel.listenToCustomerAndTranslateToRider() },
                onListenRiderReplyVoice = { viewModel.listenToRiderAndTranslateToCustomer() },
                onTranslateToCustomer = { viewModel.translateRiderMessageToCustomer(it) },
                onTranslateFromCustomer = { viewModel.translateCustomerReplyAloud(it) },
                onSendSuggestedChatReply = { viewModel.sendSuggestedCustomerReply() },
                onOpenConnectorTab = { onSelectTab(RiderTab.CONNECTOR) },
                onLaunchConnectedApp = { pkg, label -> viewModel.launchConnectedAppWithHud(pkg, label) },
                onOpenWisprOverlay = { viewModel.openWisprLiveCopilot() },
                onTriggerSos = { viewModel.triggerSosFlow() },
                onDismissBanner = { viewModel.dismissBanner() },
                rideLifecycle = rideLifecycle,
                rankedOffers = rankedOffers,
                selectedRankingStrategy = rankingStrategy,
                onPrimaryRideStageAction = {
                    viewModel.performPrimaryRideStageAction(onOpenConnectorTab = { onSelectTab(RiderTab.CONNECTOR) })
                },
                onSpeakRideProfitBrief = { viewModel.speakRideProfitBrief() },
                onMessageStore = { viewModel.sendStoreQuickMessage() },
                onMessageCustomer = { viewModel.sendCustomerQuickMessage() },
                onSelectRankingStrategy = { viewModel.setOrderRankingStrategy(it) },
                onNavigateOrder = { viewModel.navigateToOrder(it) },
                onSelectOrderBrief = { viewModel.speakRideProfitBrief(it) },
                activeMilestonePrompt = activeMilestonePrompt,
                availableDeliveriesBriefing = availableDeliveriesBriefing,
                isRecordingAudioNote = isRecordingAudioNote,
                audioTranscriptState = audioTranscriptState,
                aiModelMode = aiModelMode,
                onSelectAiModelMode = { viewModel.setAiModelMode(it) },
                onTriggerMilestone = { viewModel.triggerDeliveryMilestone(it) },
                onApproveMilestoneMessage = { viewModel.approveActiveMilestoneMessage(it) },
                onDismissMilestonePrompt = { viewModel.dismissMilestonePrompt() },
                onTransferCustomerCall = { viewModel.handleCustomerCallTransfer() },
                onTellAvailableDeliveries = { viewModel.speakAvailableDeliveriesBriefing() },
                onToggleAudioRecordForMessage = { viewModel.toggleAudioNoteRecording() }
            )

            RiderTab.ROUTE -> RouteBriefingMapScreen(
                profile = profile,
                activeOrder = activeOrder,
                battery = batteryTelemetry,
                weather = weatherSnapshot,
                riderPosition = riderPosition,
                routeSummary = routeSummary,
                isRouteLoading = isRouteLoading,
                lastBriefing = lastLeavingHomeBriefing,
                onRefreshRoute = { viewModel.refreshRouteMap() },
                onStartDayBriefing = { source -> viewModel.startLeavingHomeBriefing(source) },
                onSaveCurrentAsHome = { viewModel.saveCurrentLocationAsHome() },
                onSaveManualHome = { label, lat, lon -> viewModel.saveManualHomeLocation(label, lat, lon) },
                onSetHomeGeofenceEnabled = { enabled, consented ->
                    viewModel.setHomeGeofenceEnabled(enabled, consented)
                },
                onLoadSampleOrder = { viewModel.loadSampleTestOrder() },
                onLaunchTurnByTurn = { viewModel.startNavigationForActiveOrder() },
                alternateRoutes = alternateRoutes,
                isAlternateRoutesLoading = isAlternateRoutesLoading,
                onRequestAlternateRoutes = { viewModel.suggestAlternateRoutes(speakAloud = true) },
                onSelectAlternateRoute = { viewModel.selectAlternateRouteAndNavigate(it) }
            )

            RiderTab.PLAN -> PlanEarningsScreen(
                profile = profile,
                battery = batteryTelemetry,
                weather = weatherSnapshot,
                vehicleHealth = vehicleHealth,
                earnings = todayEarnings,
                recentOrders = allOrders,
                eodAiState = eodAiState,
                shiftCoachState = shiftCoachState,
                onRefreshAiShiftCoach = { viewModel.refreshAiShiftCoach(speakAloud = false) },
                onSpeakAiShiftCoach = { viewModel.speakAiShiftCoach() },
                onRefreshTelemetry = { viewModel.refreshPreRideTelemetry() },
                onUpdateFuelPercent = { viewModel.updateFuelPercent(it) },
                onUpdateOdometer = { viewModel.updateOdometerKm(it) },
                onMarkServicedToday = { viewModel.markVehicleServicedToday() },
                onSpeakVehicleHealth = { viewModel.speakVehicleHealth() },
                onSpeakPreRidePlan = { viewModel.speakPreRideStatus() },
                onSpeakEodSummary = { viewModel.requestEndOfDaySummary(speakAloud = true) },
                onTriggerSos = { viewModel.triggerSosFlow() },
                shiftLedger = shiftLedger,
                supportTickets = supportTickets,
                onSpeakShiftLedger = { viewModel.speakShiftLedgerReport() },
                onLogLossOrWrongFill = { platform, reason, amount, isWrongFill ->
                    viewModel.logWrongFillOrLoss(platform, reason, amount, isWrongFill)
                },
                onCreateSupportTicket = { platform, category, lossAmount, note ->
                    viewModel.createSupportTicket(platform, category, lossAmount, note)
                },
                onToggleSupportTicket = { viewModel.toggleSupportTicketStatus(it) },
                onShareSupportTicket = { viewModel.shareSupportTicket(context, it) },
                savedCloudShiftReports = savedCloudShiftReports,
                isSavingShiftToCloud = isSavingShiftToCloud,
                lastCloudShiftSaveMessage = lastCloudShiftSaveMessage,
                onCloseShiftAndSaveToCloud = { viewModel.closeShiftAndSaveToCloud() }
            )

            RiderTab.CONNECTOR -> ConnectorScreen(
                profile = profile,
                connectorState = connectorPermissions,
                isRecording = isInspectorRecording,
                lastAccessibilitySummary = lastAccessibilitySummary,
                inspectorLogs = inspectorLogs,
                installedApps = installedApps,
                onLoadInstalledApps = { viewModel.loadInstalledAppsList() },
                onRefreshPermissions = { viewModel.refreshConnectorPermissions() },
                onAcceptAutomationConsent = { viewModel.acceptAutomationConsent() },
                onToggleRecording = { viewModel.toggleInspectorRecording(it) },
                onToggleAppPackage = { viewModel.toggleMonitoredApp(it) },
                onAddCustomApp = { name, pkg, cat -> viewModel.addCustomApp(name, pkg, cat) },
                onLaunchConnectedApp = { pkg, label -> viewModel.launchConnectedAppWithHud(pkg, label) },
                onClearLogs = { viewModel.clearInspectorLogs() },
                onShareLogs = { viewModel.shareSanitizedInspectorLogs(context) },
                onExportRulesDraft = { viewModel.exportAdapterRulesDraft(context) },
                onSimulateOrderForRulesTest = { viewModel.loadSampleTestOrder() }
            )

            RiderTab.PROFILE -> ProfileScreen(
                profile = profile,
                cityDetectionNote = cityDetectionNote,
                missingTtsLanguage = missingTtsLanguage,
                onSaveProfile = { viewModel.saveFullProfile(it) },
                onAutoDetectCity = { viewModel.autoDetectCityAndFuelPrice() },
                onPreviewLanguage = { viewModel.previewLanguageVoice(it) },
                onInstallTtsVoice = { viewModel.openInstallTtsVoices(context) },
                onToggleTheme = { viewModel.toggleDarkTheme() },
                onReplayIntro = { viewModel.replayIntro() },
                onSignOut = onGoogleSignOut
            )
        }
    }
}
