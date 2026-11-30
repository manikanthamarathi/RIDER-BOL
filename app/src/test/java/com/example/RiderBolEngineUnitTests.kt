package com.example

import com.example.connector.CachedNotificationAction
import com.example.connector.ConnectorRuntimeBridge
import com.example.connector.DeliveryScreenIntelligence
import com.example.connector.DeliveryScreenType
import com.example.connector.DeliverySubScreen
import com.example.connector.IndianDeliveryPlatform
import com.example.connector.IndianOfferParser
import com.example.connector.LiveNavigationHelper
import com.example.connector.LiveScreenInspector
import com.example.connector.RiderAppAction
import com.example.connector.Tier1NotificationActionHelper
import com.example.connector.adapters.RawScreenSnapshot
import com.example.core.FuelType
import com.example.core.InstalledLauncherApp
import com.example.core.RiderLanguage
import com.example.core.VehicleMode
import com.example.data.OrderRecordEntity
import com.example.data.OrderStatus
import com.example.data.RiderProfileEntity
import com.example.earnings.RideProfitCalculator
import com.example.earnings.RiderSupportTicket
import com.example.earnings.SupportTicketCategory
import com.example.orderbrief.DeliveryMilestoneStage
import com.example.orderbrief.FuelWarningLevel
import com.example.orderbrief.MultiOrderAndShiftLedger
import com.example.orderbrief.OrderRankingStrategy
import com.example.orderbrief.RideLifecycleManager
import com.example.orderbrief.RideMilestoneEngine
import com.example.orderbrief.RideStage
import com.example.orderbrief.ShiftLossEntry
import com.example.routing.AlternateRouteOption
import com.example.routing.GeoPointData
import com.example.routing.OsrmRouteProvider
import androidx.compose.ui.graphics.Color
import com.example.ui.components.AssistantState
import com.example.ui.components.DeliveryAppBrandStyle
import com.example.ui.components.VoiceVisualState
import com.example.ui.components.colorForAssistantState
import com.example.ui.components.highlightColorForAssistantState
import com.example.ui.components.resolveAssistantState
import com.example.ui.components.resolveVoiceVisualState
import com.example.ui.theme.PartnerGreen
import com.example.ui.theme.RouteBlue
import com.example.ui.theme.VoiceProcessingYellow
import com.example.ui.theme.VoicePulsePalette
import com.example.voice.ContinuousVoiceMode
import com.example.voice.GeminiFallbackClient
import com.example.voice.RiderAiService
import com.example.voice.RiderIntent
import com.example.voice.RiderIntentRouter
import com.example.voice.RoadNoiseVoiceMatcher
import com.example.voice.VoiceEngine
import com.example.voice.VoiceState
import com.example.voice.WakeWordMatchResult
import com.example.voice.WakeWordMatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM unit tests verifying all new Rider Bol voice, parser, lifecycle,
 * multi-order ranking, profit/loss ledger, Tier 1 notification, and navigation logic.
 */
class RiderBolEngineUnitTests {

    @Test
    fun indianOfferParser_parsesLoadShareMetersAndBlinkitAndFiltersChat() {
        val loadShareOffer = IndianOfferParser.parseOffer(
            packageName = "com.loadshare.deliveryapp",
            title = "New Order Request",
            lines = listOf(
                "FreshMart Hub",
                "Pickup: Indiranagar Dark Store",
                "Drop: Koramangala, Customer: Ravi 9876543210",
                "₹62 payout · 1800 m · 14 mins"
            )
        )
        assertTrue("Expected parsed LoadShare offer", loadShareOffer != null)
        assertEquals(IndianDeliveryPlatform.LOADSHARE, loadShareOffer!!.platform)
        assertEquals(62.0, loadShareOffer.grossPayInr, 0.01)
        assertEquals(1.8, loadShareOffer.distanceKm, 0.05)
        assertEquals(14, loadShareOffer.estimatedMinutes)
        assertFalse("Phone leaked in dropArea", loadShareOffer.dropArea.contains("9876543210"))

        val blinkitOffer = IndianOfferParser.parseOffer(
            packageName = "com.grofers.rider",
            title = "Delivery Offer",
            lines = listOf("Blinkit HSR Store", "1.2 km + 2.3 km", "Rs. 74")
        )
        assertTrue("Expected parsed Blinkit offer", blinkitOffer != null)
        assertEquals(IndianDeliveryPlatform.BLINKIT, blinkitOffer!!.platform)
        assertEquals(3.5, blinkitOffer.distanceKm, 0.05)
        assertEquals(74.0, blinkitOffer.grossPayInr, 0.01)

        val chatOnly = IndianOfferParser.parseOffer(
            packageName = "com.whatsapp",
            title = "Mom",
            lines = listOf("Come home for dinner")
        )
        assertNull(chatOnly)
    }

    @Test
    fun multiOrderAndShiftLedger_ranksOrdersChecksFuelAndSummarizesShift() {
        val bikeProfile = RiderProfileEntity(
            vehicleMode = VehicleMode.BIKE.name,
            fuelType = FuelType.PETROL.name,
            tankCapacityUnits = 10.0,
            currentFuelPercent = 5,
            mileageKmPerUnit = 40.0,
            fuelPricePerUnit = 100.0
        )

        val lowFuelWarn = MultiOrderAndShiftLedger.evaluatePreAcceptFuelWarning(18.0, bikeProfile)
        assertEquals(FuelWarningLevel.INSUFFICIENT_RANGE, lowFuelWarn.level)
        assertTrue(lowFuelWarn.spokenWarning.contains("Fuel warning", ignoreCase = true))

        val tightWarn = MultiOrderAndShiftLedger.evaluatePreAcceptFuelWarning(5.0, bikeProfile)
        assertEquals(FuelWarningLevel.TIGHT_REFUEL_AFTER, tightWarn.level)

        val cycleProfile = bikeProfile.copy(vehicleMode = VehicleMode.CYCLE.name, fuelType = FuelType.NONE.name)
        val cycleWarn = MultiOrderAndShiftLedger.evaluatePreAcceptFuelWarning(15.0, cycleProfile)
        assertEquals(FuelWarningLevel.SAFE, cycleWarn.level)
        assertEquals("", cycleWarn.spokenWarning)

        fun offer(id: Long, name: String, gross: Double, dist: Double, mins: Int) = OrderRecordEntity(
            id = id,
            platformName = "Zomato",
            packageName = "com.zomato.delivery",
            restaurantName = name,
            pickupArea = "A",
            dropArea = "B",
            distanceKm = dist,
            estimatedMinutes = mins,
            trafficLevel = "Light",
            restaurantsOnRoute = "",
            grossPayInr = gross,
            fuelCostInr = dist * 2.5,
            netPayInr = gross - dist * 2.5,
            competingRidersCount = 1,
            status = OrderStatus.INCOMING.name
        )

        val offers = listOf(
            offer(1, "FarLowRate", gross = 90.0, dist = 9.0, mins = 30),
            offer(2, "ShortHighRate", gross = 70.0, dist = 2.0, mins = 12),
            offer(3, "MidRoute", gross = 80.0, dist = 4.0, mins = 18)
        )
        val fullTankBike = bikeProfile.copy(currentFuelPercent = 60)

        assertEquals("ShortHighRate", MultiOrderAndShiftLedger.rankOffers(offers, OrderRankingStrategy.BEST_PROFIT, fullTankBike).first().order.restaurantName)
        assertEquals("ShortHighRate", MultiOrderAndShiftLedger.rankOffers(offers, OrderRankingStrategy.NEAREST, fullTankBike).first().order.restaurantName)
        assertEquals("FarLowRate", MultiOrderAndShiftLedger.rankOffers(offers, OrderRankingStrategy.FARTHEST, fullTankBike).first().order.restaurantName)
        assertEquals("ShortHighRate", MultiOrderAndShiftLedger.rankOffers(offers, OrderRankingStrategy.LINEAR, fullTankBike).first().order.restaurantName)

        val deliveredOrders = listOf(
            offer(10, "Store 1", gross = 80.0, dist = 4.0, mins = 15).copy(status = OrderStatus.DELIVERED.name),
            offer(11, "Store 2", gross = 100.0, dist = 4.0, mins = 18).copy(status = OrderStatus.DELIVERED.name),
            offer(12, "Skipped", gross = 40.0, dist = 5.0, mins = 20).copy(status = OrderStatus.DECLINED.name)
        )
        val losses = listOf(
            ShiftLossEntry(platformName = "LoadShare", reason = "Wrong item", amountInr = 45.0, isWrongFill = true)
        )
        val report = MultiOrderAndShiftLedger.buildShiftLedgerReport(deliveredOrders, losses)
        assertEquals(2, report.deliveriesDone)
        assertEquals(1, report.declinedCount)
        assertEquals(160.0, report.totalNetProfitInr, 0.01)
        assertEquals(45.0, report.totalLossInr, 0.01)
        assertEquals(115.0, report.netAfterLossesInr, 0.01)
        assertEquals(1, report.wrongFillsCount)
        assertTrue(report.buildSpokenSummary(RiderLanguage.KANNADA).contains("2"))
    }

    @Test
    fun rideLifecycleAndProfitAndTier1AndGeminiFallback_verifyAllFlows() {
        val profile = RiderProfileEntity(vehicleMode = VehicleMode.BIKE.name, currentFuelPercent = 65)
        val incoming = OrderRecordEntity(
            id = 42,
            platformName = "LoadShare",
            packageName = "com.loadshare.deliveryapp",
            restaurantName = "Empire Foods",
            pickupArea = "Koramangala",
            dropArea = "HSR Layout",
            distanceKm = 3.5,
            estimatedMinutes = 16,
            trafficLevel = "Moderate",
            restaurantsOnRoute = "",
            grossPayInr = 78.0,
            fuelCostInr = 8.0,
            netPayInr = 70.0,
            competingRidersCount = 2,
            status = OrderStatus.INCOMING.name
        )

        assertEquals(RideStage.LAUNCH_APP, RideLifecycleManager.deriveStage(null))
        assertEquals(RideStage.PROFIT_BRIEF, RideLifecycleManager.deriveStage(incoming, isBriefSpoken = false))
        assertEquals(RideStage.ACCEPT_DECISION, RideLifecycleManager.deriveStage(incoming, isBriefSpoken = true))
        assertEquals(RideStage.HEAD_TO_PICKUP, RideLifecycleManager.deriveStage(incoming.copy(status = OrderStatus.ACCEPTED.name)))
        assertEquals(RideStage.HEAD_TO_DROP, RideLifecycleManager.deriveStage(incoming.copy(status = OrderStatus.PICKED_UP.name)))
        assertEquals(RideStage.COMPLETE_AND_SAVE, RideLifecycleManager.deriveStage(incoming.copy(status = OrderStatus.DELIVERED.name)))

        val knSnapshot = RideLifecycleManager.buildSnapshot(incoming, profile, RiderLanguage.KANNADA)
        assertTrue(knSnapshot.localizedProfitBrief.contains("LoadShare"))
        assertTrue(knSnapshot.localizedProfitBrief.contains("70"))
        assertTrue(knSnapshot.localizedProfitBrief.contains("ನೆಟ್ ಲಾಭ"))

        val cycleProfit = RideProfitCalculator.calculate(
            grossPayInr = 55.0,
            distanceKm = 2.5,
            vehicleMode = VehicleMode.CYCLE,
            fuelType = FuelType.NONE,
            mileageKmPerUnit = 0.0,
            fuelPricePerUnit = 0.0
        )
        assertEquals(0.0, cycleProfit.energyCostInr, 0.001)
        assertEquals(55.0, cycleProfit.netProfitInr, 0.001)
        assertFalse(cycleProfit.isLossRide)

        val lossRide = RideProfitCalculator.calculate(
            grossPayInr = 15.0,
            distanceKm = 10.0,
            vehicleMode = VehicleMode.BIKE,
            fuelType = FuelType.PETROL,
            mileageKmPerUnit = 40.0,
            fuelPricePerUnit = 100.0
        )
        assertTrue(lossRide.isLossRide)
        assertEquals(-10.0, lossRide.netProfitInr, 0.01)

        val ticket = RiderSupportTicket(
            id = "RB1029",
            platformName = "Swiggy",
            category = SupportTicketCategory.WRONG_FILL,
            lossAmountInr = 60.0,
            note = "Store packed wrong order"
        )
        val reportText = ticket.buildShareableReport("Bengaluru")
        assertTrue(reportText.contains("RB1029"))
        assertTrue(reportText.contains("₹60"))

        Tier1NotificationActionHelper.clearAll()
        val now = 1_000_000L
        Tier1NotificationActionHelper.recordTestActions(
            packageName = "com.loadshare.deliveryapp",
            actions = listOf(
                CachedNotificationAction(label = "Accept Order", pendingIntent = null, postedAtMs = now),
                CachedNotificationAction(label = "Decline", pendingIntent = null, postedAtMs = now)
            )
        )
        assertEquals(
            "Accept Order",
            Tier1NotificationActionHelper.findMatchingAction("com.loadshare.deliveryapp", RiderAppAction.ACCEPT, now + 5_000L)?.label
        )
        assertNull(
            Tier1NotificationActionHelper.findMatchingAction("com.loadshare.deliveryapp", RiderAppAction.ACCEPT, now + 200_000L)
        )

        assertEquals("l", LiveNavigationHelper.modeCodeFor(VehicleMode.BIKE))
        assertEquals("l", LiveNavigationHelper.modeCodeFor(VehicleMode.SCOOTER))
        assertEquals("b", LiveNavigationHelper.modeCodeFor(VehicleMode.CYCLE))
        assertEquals("d", LiveNavigationHelper.modeCodeFor(VehicleMode.AUTO))

        assertEquals("Accept now for 70 rupees.", GeminiFallbackClient.cleanForTts("**Accept** now for `70` rupees."))
        assertTrue(
            GeminiFallbackClient.buildLocalizedOfflineReply(
                language = RiderLanguage.KANNADA,
                activeOrder = null,
                profile = RiderProfileEntity(assistantName = "Rider Bol")
            ).contains("Rider Bol")
        )
    }

    @Test
    fun resolveVoiceVisualState_mapsListeningProcessingSpeakingAndIdleAccurately() {
        // Speaking (Green) takes top priority while TTS is talking
        assertEquals(
            VoiceVisualState.SPEAKING,
            resolveVoiceVisualState(
                voiceState = VoiceState.SPEAKING,
                isAiProcessing = true
            )
        )

        // Processing (Yellow) while Gemini / translation is running
        assertEquals(
            VoiceVisualState.PROCESSING,
            resolveVoiceVisualState(
                voiceState = VoiceState.IDLE,
                isAiProcessing = true
            )
        )

        // Listening (Blue) on active microphone or continuous awake/confirm capture
        assertEquals(
            VoiceVisualState.LISTENING,
            resolveVoiceVisualState(
                voiceState = VoiceState.LISTENING,
                isAiProcessing = false
            )
        )
        assertEquals(
            VoiceVisualState.LISTENING,
            resolveVoiceVisualState(
                voiceState = VoiceState.IDLE,
                continuousVoiceMode = ContinuousVoiceMode.AWAKE_LISTENING,
                isForegroundActive = true,
                isAiProcessing = false
            )
        )
        assertEquals(
            VoiceVisualState.LISTENING,
            resolveVoiceVisualState(
                voiceState = VoiceState.IDLE,
                continuousVoiceMode = ContinuousVoiceMode.AWAITING_ACCEPT_DECLINE,
                isForegroundActive = true,
                isAiProcessing = false
            )
        )

        // Calm standby / Idle when neither listening, processing, nor speaking
        assertEquals(
            VoiceVisualState.IDLE,
            resolveVoiceVisualState(
                voiceState = VoiceState.IDLE,
                continuousVoiceMode = ContinuousVoiceMode.WAKE_STANDBY,
                isForegroundActive = true,
                isAiProcessing = false
            )
        )
    }

    @Test
    fun newVoiceIntents_routeAllDeliveryPartnerCommandsAccurately() {
        val router = RiderIntentRouter(emptyMap())

        val openZomato = router.parse("open the zomato delivery partner app", RiderLanguage.ENGLISH)
        assertTrue(openZomato is RiderIntent.OpenDeliveryApp)
        assertTrue((openZomato as RiderIntent.OpenDeliveryApp).appQuery.contains("zomato", ignoreCase = true))

        assertEquals(
            RiderIntent.TellAvailableDeliveries,
            router.parse("tell me about the deliveries", RiderLanguage.ENGLISH)
        )
        assertEquals(
            RiderIntent.SuggestAlternateRoute,
            router.parse("is there any other route", RiderLanguage.ENGLISH)
        )
        assertEquals(
            RiderIntent.FilterHighPriceLowDistance,
            router.parse("I want high price order with low distance", RiderLanguage.ENGLISH)
        )
        assertEquals(
            RiderIntent.MilestoneArrivedRestaurant,
            router.parse("I reached hotel taking parcel", RiderLanguage.ENGLISH)
        )
        assertEquals(
            RiderIntent.MilestoneLeavingRestaurant,
            router.parse("I am leaving from hotel now", RiderLanguage.ENGLISH)
        )
        assertEquals(
            RiderIntent.MilestoneNearCustomer,
            router.parse("I am near customer location", RiderLanguage.ENGLISH)
        )
        assertEquals(
            RiderIntent.CustomerWantsToSpeak,
            router.parse("customer wants to speak with me", RiderLanguage.ENGLISH)
        )
        assertEquals(
            RiderIntent.CloseShiftSummary,
            router.parse("close my shift and calculate per app", RiderLanguage.ENGLISH)
        )
    }

    @Test
    fun milestoneEngine_perAppLedger_highPayFilter_andAlternateRoutes_verifyBehavior() {
        val profile = RiderProfileEntity(
            vehicleMode = VehicleMode.BIKE.name,
            fuelType = FuelType.PETROL.name,
            tankCapacityUnits = 10.0,
            currentFuelPercent = 60,
            mileageKmPerUnit = 45.0,
            fuelPricePerUnit = 100.0
        )

        val resolvedZomato = RideMilestoneEngine.resolveRequestedDeliveryApp(
            spokenAppQuery = "zomato delivery partner",
            profile = profile,
            installedApps = listOf(
                InstalledLauncherApp("Zomato Delivery Partner", "com.application.zomato.delivery")
            )
        )
        assertNotNull(resolvedZomato)
        assertEquals("com.application.zomato.delivery", resolvedZomato!!.packageName)
        assertTrue(resolvedZomato.matchedFromInstalled)

        val zomatoOrder = OrderRecordEntity(
            id = 101,
            platformName = "Zomato",
            packageName = "com.application.zomato.delivery",
            restaurantName = "Meghana Foods",
            pickupArea = "Koramangala",
            dropArea = "Indiranagar",
            distanceKm = 3.2,
            estimatedMinutes = 14,
            trafficLevel = "Moderate",
            restaurantsOnRoute = "",
            grossPayInr = 95.0,
            fuelCostInr = 7.0,
            netPayInr = 88.0,
            competingRidersCount = 6,
            status = OrderStatus.INCOMING.name,
            pickupLat = 12.9352,
            pickupLon = 77.6245
        )
        val swiggyOrder = OrderRecordEntity(
            id = 102,
            platformName = "Swiggy",
            packageName = "in.swiggy.deliveryapp",
            restaurantName = "Empire Restaurant",
            pickupArea = "HSR Layout",
            dropArea = "BTM Layout",
            distanceKm = 7.5,
            estimatedMinutes = 26,
            trafficLevel = "Heavy",
            restaurantsOnRoute = "",
            grossPayInr = 105.0,
            fuelCostInr = 17.0,
            netPayInr = 88.0,
            competingRidersCount = 2,
            status = OrderStatus.INCOMING.name,
            pickupLat = 12.9121,
            pickupLon = 77.6446
        )

        val briefing = RideMilestoneEngine.buildAvailableDeliveriesBriefing(
            allOrders = listOf(zomatoOrder, swiggyOrder),
            riderPosition = GeoPointData(12.9360, 77.6250, "Koramangala"),
            language = RiderLanguage.ENGLISH
        )
        assertEquals(2, briefing.totalAvailableCount)
        assertEquals("Meghana Foods", briefing.nearestOrder?.restaurantName)
        assertTrue(briefing.spokenBriefing.contains("2 available orders", ignoreCase = true))
        assertTrue(briefing.competitionAdvice.contains("accept fast", ignoreCase = true))

        // Milestone prompts for all 4 stages
        val reachedPrompt = RideMilestoneEngine.buildMilestonePrompt(DeliveryMilestoneStage.ARRIVED_AT_RESTAURANT, zomatoOrder, RiderLanguage.ENGLISH)
        assertTrue(reachedPrompt.spokenQuestion.contains("reached", ignoreCase = true))
        assertFalse(reachedPrompt.offerCallCustomer)

        val leavingPrompt = RideMilestoneEngine.buildMilestonePrompt(DeliveryMilestoneStage.LEAVING_RESTAURANT, zomatoOrder, RiderLanguage.ENGLISH)
        assertTrue(leavingPrompt.spokenQuestion.contains("14 minutes", ignoreCase = true))

        val nearPrompt = RideMilestoneEngine.buildMilestonePrompt(DeliveryMilestoneStage.NEAR_CUSTOMER, zomatoOrder, RiderLanguage.ENGLISH)
        assertTrue(nearPrompt.offerCallCustomer)
        assertTrue(nearPrompt.spokenQuestion.contains("call", ignoreCase = true))

        val transferPrompt = RideMilestoneEngine.buildMilestonePrompt(DeliveryMilestoneStage.CUSTOMER_CALL_HANDOFF, zomatoOrder, RiderLanguage.ENGLISH)
        assertTrue(transferPrompt.isCallTransfer)
        assertTrue(transferPrompt.spokenQuestion.contains("transferring the call", ignoreCase = true))

        // High-pay / low-distance ranking prefers ₹88 for 3.2 km over ₹88 for 7.5 km
        val rankedHighPayShort = MultiOrderAndShiftLedger.rankOffers(
            offers = listOf(swiggyOrder, zomatoOrder),
            strategy = OrderRankingStrategy.HIGH_PAY_SHORT_DIST,
            profile = profile
        )
        assertEquals("Meghana Foods", rankedHighPayShort.first().order.restaurantName)

        // Per-app shift report divides Zomato & Swiggy cleanly and computes fuel left
        val deliveredOrders = listOf(
            zomatoOrder.copy(status = OrderStatus.DELIVERED.name),
            swiggyOrder.copy(status = OrderStatus.DELIVERED.name)
        )
        val perAppReport = MultiOrderAndShiftLedger.buildShiftLedgerReport(deliveredOrders, emptyList(), profile)
        assertEquals(2, perAppReport.perAppBreakdowns.size)
        assertEquals(60, perAppReport.remainingFuelPercent)
        assertEquals(270, perAppReport.remainingRangeKm)
        assertTrue(perAppReport.buildSpokenSummary(RiderLanguage.ENGLISH).contains("Zomato"))
        assertTrue(perAppReport.buildSpokenSummary(RiderLanguage.ENGLISH).contains("Swiggy"))

        // Alternate routes generator returns 3 options (Main, Bypass, 2W Shortcut)
        val primary = AlternateRouteOption(
            id = "main",
            label = "Main Road",
            distanceKm = 4.2,
            estimatedMinutes = 20,
            trafficLevel = "Heavy",
            summaryNote = "Direct corridor",
            isRecommended = true
        )
        val alternatives = OsrmRouteProvider.expandWithEstimatedAlternatives(primary, emptyList())
        assertEquals(3, alternatives.size)
        assertTrue(alternatives.any { it.label.contains("Bypass", ignoreCase = true) })
        assertTrue(alternatives.any { it.label.contains("Shortcut", ignoreCase = true) })
    }

    @Test
    fun assistantState_andVoicePulseColors_mapBlueYellowGreenAccurately() {
        val testPalette = VoicePulsePalette(
            listeningCore = RouteBlue,
            listeningOnCore = Color.White,
            listeningContainer = Color.LightGray,
            listeningOnContainer = Color.Black,
            processingCore = VoiceProcessingYellow,
            processingOnCore = Color.Black,
            processingContainer = Color.LightGray,
            processingOnContainer = Color.Black,
            speakingCore = PartnerGreen,
            speakingOnCore = Color.White,
            speakingContainer = Color.LightGray,
            speakingOnContainer = Color.Black
        )
        val idleColor = Color.Gray

        // Verify AssistantState enum resolves accurately
        assertEquals(AssistantState.LISTENING, resolveAssistantState(VoiceState.LISTENING))
        assertEquals(AssistantState.PROCESSING, resolveAssistantState(VoiceState.IDLE, isAiProcessing = true))
        assertEquals(AssistantState.SPEAKING, resolveAssistantState(VoiceState.SPEAKING))
        assertEquals(AssistantState.IDLE, resolveAssistantState(VoiceState.IDLE))

        // Verify exact semantic colors: Blue for listening, Yellow for processing, Green for speaking
        assertEquals(RouteBlue, colorForAssistantState(AssistantState.LISTENING, testPalette, idleColor))
        assertEquals(VoiceProcessingYellow, colorForAssistantState(AssistantState.PROCESSING, testPalette, idleColor))
        assertEquals(PartnerGreen, colorForAssistantState(AssistantState.SPEAKING, testPalette, idleColor))
        assertEquals(idleColor, colorForAssistantState(AssistantState.IDLE, testPalette, idleColor))

        // Verify harmonic highlight shifts brighter when active, stays identical when idle
        assertEquals(idleColor, highlightColorForAssistantState(AssistantState.IDLE, testPalette, idleColor))
        assertTrue(highlightColorForAssistantState(AssistantState.LISTENING, testPalette, idleColor) != RouteBlue)
        assertTrue(highlightColorForAssistantState(AssistantState.PROCESSING, testPalette, idleColor) != VoiceProcessingYellow)
        assertTrue(highlightColorForAssistantState(AssistantState.SPEAKING, testPalette, idleColor) != PartnerGreen)
    }

    @Test
    fun voiceEngineHelpers_deliveryAppBrandStyle_andActiveAppBridge_workReliably() {
        // 1. VoiceEngine TTS sanitization & watchdog bounds
        val sanitized = VoiceEngine.sanitizeForTts("**New order:** `₹85`  •  3.2 km\n  Pickup now!")
        assertEquals("New order: ₹85, 3.2 km Pickup now!", sanitized)
        assertEquals(3_800L, VoiceEngine.estimateWatchdogTimeoutMs("Hi"))
        assertTrue(VoiceEngine.estimateWatchdogTimeoutMs("A".repeat(400)) <= 18_000L)

        // 2. DeliveryAppBrandStyle resolves all major Indian delivery platforms & custom initials
        assertEquals("zomato", DeliveryAppBrandStyle.resolve("Zomato Delivery Partner").brandKey)
        assertEquals("swiggy", DeliveryAppBrandStyle.resolve("Swiggy", "in.swiggy.deliveryapp").brandKey)
        assertEquals("blinkit", DeliveryAppBrandStyle.resolve("Grofers Rider", "com.grofers.rider").brandKey)
        assertEquals("zepto", DeliveryAppBrandStyle.resolve("Zepto Rider").brandKey)
        assertEquals("loadshare", DeliveryAppBrandStyle.resolve("LoadShare", "com.loadshare.deliveryapp").brandKey)
        assertEquals("porter", DeliveryAppBrandStyle.resolve("Porter Partner").brandKey)
        assertEquals("rapido", DeliveryAppBrandStyle.resolve("Rapido Captain").brandKey)
        val custom = DeliveryAppBrandStyle.resolve("Fresh Express", "com.fresh.express")
        assertEquals("custom", custom.brandKey)
        assertEquals("FE", custom.badgeText)

        // 3. ConnectorRuntimeBridge tracks and clears active delivery app label + package
        ConnectorRuntimeBridge.setActiveDeliveryApp("Zomato Delivery", "com.application.zomato.delivery")
        assertEquals("Zomato Delivery", ConnectorRuntimeBridge.activeDeliveryAppLabel.value)
        assertEquals("com.application.zomato.delivery", ConnectorRuntimeBridge.activeDeliveryAppPackage.value)

        ConnectorRuntimeBridge.setActiveDeliveryApp(null)
        assertNull(ConnectorRuntimeBridge.activeDeliveryAppLabel.value)
        assertNull(ConnectorRuntimeBridge.activeDeliveryAppPackage.value)
    }

    @Test
    fun deliveryScreenIntelligence_rejectsBlinkitDashboardAndNumbers_andParsesRealStoreDropOffer() {
        val profile = RiderProfileEntity(
            vehicleMode = VehicleMode.BIKE.name,
            fuelType = FuelType.PETROL.name,
            mileageKmPerUnit = 45.0,
            fuelPricePerUnit = 102.0
        )

        // 1. Blinkit Home / Earnings / Wallet / Cash-in-hand screen must NEVER be treated as an order!
        val blinkitDashboard = RawScreenSnapshot(
            packageName = "com.grofers.rider",
            screenClassName = "HomeDashboardActivity",
            visibleTexts = listOf(
                "You are Online",
                "Searching for orders",
                "Today's Earnings",
                "₹845",
                "Cash in hand ₹1,420",
                "Wallet Balance ₹310",
                "Incentive Target ₹250",
                "12 Completed Orders",
                "Login Hours 6h 20m"
            ),
            clickableLabels = listOf("Go Offline", "My Earnings", "Deposit Cash", "Help")
        )
        val dashboardAnalysis = DeliveryScreenIntelligence.analyzeScreen(blinkitDashboard)
        assertFalse("Blinkit dashboard must not be detected as an offer", dashboardAnalysis.isRealOrderOffer)
        assertEquals(DeliveryScreenType.NON_OFFER_DASHBOARD, dashboardAnalysis.screenType)
        assertNull(DeliveryScreenIntelligence.toOrderRecord(dashboardAnalysis, blinkitDashboard.packageName, profile))

        // 2. Blinkit Active Pickup & Active Drop screens must NOT emit duplicate incoming offers
        val activePickup = RawScreenSnapshot(
            packageName = "com.grofers.rider",
            screenClassName = "ActivePickupActivity",
            visibleTexts = listOf(
                "Blinkit Dark Store HSR Sector 2",
                "Order #BK98231",
                "₹68",
                "2.4 km",
                "Verify items",
                "Reached store"
            ),
            clickableLabels = listOf("Reached Store", "Navigate", "Call Store")
        )
        val pickupAnalysis = DeliveryScreenIntelligence.analyzeScreen(activePickup)
        assertFalse(pickupAnalysis.isRealOrderOffer)
        assertEquals(DeliveryScreenType.ACTIVE_PICKUP, pickupAnalysis.screenType)

        val activeDrop = RawScreenSnapshot(
            packageName = "com.grofers.rider",
            screenClassName = "ActiveDropActivity",
            visibleTexts = listOf(
                "Drop at Koramangala 4th Block",
                "Collect cash ₹450",
                "Ask customer OTP",
                "Mark delivered"
            ),
            clickableLabels = listOf("Slide to Deliver", "Call Customer")
        )
        val dropAnalysis = DeliveryScreenIntelligence.analyzeScreen(activeDrop)
        assertFalse(dropAnalysis.isRealOrderOffer)
        assertEquals(DeliveryScreenType.ACTIVE_DROP, dropAnalysis.screenType)

        // 3. Real Blinkit multi-line incoming offer with COD noise, Today's earnings noise,
        //    Dark Store address, Customer Drop area, split km, and Slide to Accept bar
        val realBlinkitOffer = RawScreenSnapshot(
            packageName = "com.grofers.rider",
            screenClassName = "IncomingOrderOfferActivity",
            visibleTexts = listOf(
                "New Order",
                "00:18",
                "Today's Earnings ₹620",
                "Estimated Earning ₹78",
                "COD Cash to collect ₹540",
                "Order #492817",
                "Pickup from",
                "Blinkit Dark Store HSR",
                "27th Main Road, HSR Layout Sector 1",
                "0.8 km",
                "Drop at",
                "Koramangala 4th Block, Near Sony Signal",
                "2.4 km",
                "16 mins",
                "Slide to Accept"
            ),
            clickableLabels = listOf("Slide to Accept", "Decline")
        )
        val offerAnalysis = DeliveryScreenIntelligence.analyzeScreen(realBlinkitOffer)
        assertTrue("Real Blinkit offer should be recognized", offerAnalysis.isRealOrderOffer)
        assertEquals(DeliveryScreenType.INCOMING_ORDER_OFFER, offerAnalysis.screenType)
        assertEquals(IndianDeliveryPlatform.BLINKIT, offerAnalysis.platform)
        assertEquals(78.0, offerAnalysis.orderPayoutInr ?: 0.0, 0.01)
        assertEquals(3.2, offerAnalysis.totalDistanceKm, 0.05)
        assertEquals(16, offerAnalysis.estimatedMinutes)
        assertTrue("Should detect Blinkit store name", offerAnalysis.storeName.contains("Blinkit", ignoreCase = true))
        assertTrue("Should extract store pickup address", offerAnalysis.storePickupAddress.contains("HSR", ignoreCase = true))
        assertTrue("Should extract customer drop area", offerAnalysis.customerDropArea.contains("Koramangala", ignoreCase = true))
        assertTrue("Should detect Slide to Accept", offerAnalysis.isSlideToAccept)
        assertEquals("Slide to Accept", offerAnalysis.acceptButtonLabel)
        assertEquals("Decline", offerAnalysis.declineButtonLabel)

        val entity = DeliveryScreenIntelligence.toOrderRecord(offerAnalysis, realBlinkitOffer.packageName, profile)
        assertNotNull(entity)
        assertEquals("Blinkit", entity!!.platformName)
        assertEquals(78.0, entity.grossPayInr, 0.01)
        assertTrue(entity.pickupArea.contains("HSR", ignoreCase = true))
        assertTrue(entity.dropArea.contains("Koramangala", ignoreCase = true))
    }

    @Test
    fun deliveryScreenIntelligence_parsesZomatoSwiggyZeptoRapidoPorter_andGeminiScreenJson() {
        // Zomato offer
        val zomatoSnap = RawScreenSnapshot(
            packageName = "com.application.zomato.delivery",
            screenClassName = "OrderOfferDialog",
            visibleTexts = listOf(
                "New Order Alert",
                "Meghana Foods Biryani",
                "Pickup: Indiranagar 100 Feet Road",
                "Drop: Domlur Flyover Layout",
                "Order Pay ₹92",
                "1.1 km + 3.4 km",
                "22 mins",
                "Accept Order"
            ),
            clickableLabels = listOf("Accept Order", "Deny")
        )
        val zomato = DeliveryScreenIntelligence.analyzeScreen(zomatoSnap)
        assertTrue(zomato.isRealOrderOffer)
        assertEquals(IndianDeliveryPlatform.ZOMATO, zomato.platform)
        assertEquals(92.0, zomato.orderPayoutInr ?: 0.0, 0.01)
        assertEquals(4.5, zomato.totalDistanceKm, 0.05)
        assertTrue(zomato.storePickupAddress.contains("Indiranagar", ignoreCase = true))
        assertTrue(zomato.customerDropArea.contains("Domlur", ignoreCase = true))
        assertFalse(zomato.isSlideToAccept)

        // Swiggy / Instamart offer
        val swiggySnap = RawScreenSnapshot(
            packageName = "in.swiggy.deliveryapp",
            screenClassName = "NewOrderActivity",
            visibleTexts = listOf(
                "Incoming Order",
                "Instamart Dark Store BTM",
                "Pickup: BTM 2nd Stage Main Road",
                "Drop: JP Nagar 5th Phase",
                "You earn ₹65",
                "800 m",
                "2.2 km",
                "14 mins",
                "Accept Delivery"
            ),
            clickableLabels = listOf("Accept Delivery", "Reject")
        )
        val swiggy = DeliveryScreenIntelligence.analyzeScreen(swiggySnap)
        assertTrue(swiggy.isRealOrderOffer)
        assertEquals(IndianDeliveryPlatform.SWIGGY, swiggy.platform)
        assertEquals(65.0, swiggy.orderPayoutInr ?: 0.0, 0.01)
        assertEquals(3.0, swiggy.totalDistanceKm, 0.05)

        // Zepto offer
        val zeptoSnap = RawScreenSnapshot(
            packageName = "com.zeptoconsumerapp.rider",
            screenClassName = "TaskOfferScreen",
            visibleTexts = listOf(
                "New Task",
                "Zepto Hub Whitefield",
                "Pickup: ITPL Main Road Whitefield",
                "Drop: Brookefield Mall Road",
                "Expected Earning ₹54",
                "2.6 km",
                "12 mins",
                "Swipe to Accept"
            ),
            clickableLabels = listOf("Swipe to Accept", "Skip")
        )
        val zepto = DeliveryScreenIntelligence.analyzeScreen(zeptoSnap)
        assertTrue(zepto.isRealOrderOffer)
        assertEquals(IndianDeliveryPlatform.ZEPTO, zepto.platform)
        assertTrue(zepto.isSlideToAccept)
        assertEquals(54.0, zepto.orderPayoutInr ?: 0.0, 0.01)

        // Rapido Captain offer
        val rapidoSnap = RawScreenSnapshot(
            packageName = "com.rapido.rider",
            screenClassName = "RideOfferActivity",
            visibleTexts = listOf(
                "New Ride Request",
                "Pickup: Majestic Bus Stand Gate 2",
                "Drop: Malleshwaram 8th Cross",
                "Trip Fare ₹88",
                "4.8 km",
                "18 mins",
                "Accept Ride"
            ),
            clickableLabels = listOf("Accept Ride", "Skip")
        )
        val rapido = DeliveryScreenIntelligence.analyzeScreen(rapidoSnap)
        assertTrue(rapido.isRealOrderOffer)
        assertEquals(IndianDeliveryPlatform.RAPIDO, rapido.platform)
        assertEquals(88.0, rapido.orderPayoutInr ?: 0.0, 0.01)

        // Porter Partner offer
        val porterSnap = RawScreenSnapshot(
            packageName = "com.theporter.android.driverapp",
            screenClassName = "TripOfferActivity",
            visibleTexts = listOf(
                "New Trip Offer",
                "Pickup: Peenya Industrial Area Phase 2",
                "Drop: Yeshwanthpur Market",
                "Trip Fare ₹145",
                "6.2 km",
                "25 mins",
                "Accept Trip"
            ),
            clickableLabels = listOf("Accept Trip", "Reject")
        )
        val porter = DeliveryScreenIntelligence.analyzeScreen(porterSnap)
        assertTrue(porter.isRealOrderOffer)
        assertEquals(IndianDeliveryPlatform.PORTER, porter.platform)
        assertEquals(145.0, porter.orderPayoutInr ?: 0.0, 0.01)
        assertEquals(6.2, porter.totalDistanceKm, 0.05)
    }

    @Test
    fun liveScreenInspector_identifiesBlinkitOfflineNearbyStoresEarnings_andNewVoiceIntents() {
        // 1. Blinkit Offline Home screen with Slide to Go Online toggle
        val blinkitOffline = RawScreenSnapshot(
            packageName = "com.grofers.rider",
            screenClassName = "HomeActivity",
            visibleTexts = listOf(
                "You are offline",
                "Go online to start receiving orders",
                "Slide to Go Online",
                "Blinkit Dark Store HSR Sector 2 · 0.9 km · High Demand"
            ),
            clickableLabels = listOf("Slide to Go Online", "Gigs", "Earnings")
        )
        val offlineCtx = LiveScreenInspector.inspect(blinkitOffline, "Blinkit")
        assertEquals(DeliverySubScreen.HOME_OFFLINE, offlineCtx.subScreen)
        assertEquals(false, offlineCtx.isOnlineStatus)
        assertEquals("Slide to Go Online", offlineCtx.goOnlineButtonLabel)
        assertTrue("Slide toggle should be detected", offlineCtx.isOnlineToggleSlide)
        assertTrue(offlineCtx.nearbyStores.isNotEmpty())
        assertEquals(0.9, offlineCtx.nearbyStores.first().distanceKm ?: 0.0, 0.05)
        assertTrue(offlineCtx.humanScreenSummary.contains("Offline", ignoreCase = true))

        // 2. Blinkit Online Nearby Dark Stores / High-Demand Hotspots screen
        val blinkitHotspots = RawScreenSnapshot(
            packageName = "com.grofers.rider",
            screenClassName = "DemandZonesActivity",
            visibleTexts = listOf(
                "You are Online",
                "Searching for orders",
                "Nearby Stores",
                "Blinkit Dark Store Indiranagar 100ft Rd",
                "1.4 km",
                "Very High Demand",
                "Blinkit Hub Koramangala 4th Block",
                "2.8 km"
            ),
            clickableLabels = listOf("Go Offline", "Navigate")
        )
        val hotspotCtx = LiveScreenInspector.inspect(blinkitHotspots, "Blinkit")
        assertEquals(DeliverySubScreen.NEARBY_STORES_HOTSPOTS, hotspotCtx.subScreen)
        assertEquals(true, hotspotCtx.isOnlineStatus)
        assertEquals("Go Offline", hotspotCtx.goOfflineButtonLabel)
        assertTrue("Should extract at least 2 nearby Blinkit dark stores", hotspotCtx.nearbyStores.size >= 2)
        assertTrue(hotspotCtx.nearbyStores.first().name.contains("Indiranagar", ignoreCase = true))
        assertEquals(1.4, hotspotCtx.nearbyStores.first().distanceKm ?: 0.0, 0.05)
        assertEquals("Very High Demand", hotspotCtx.nearbyStores.first().demandBadge)

        // 3. Screen-aware offline reply in GeminiFallbackClient answers screen & store queries offline
        val screenOfflineReply = GeminiFallbackClient.buildLocalizedOfflineReply(
            language = RiderLanguage.ENGLISH,
            activeOrder = null,
            profile = RiderProfileEntity(assistantName = "Rider Bol"),
            liveScreen = offlineCtx,
            utterance = "which screen is this"
        )
        assertTrue(screenOfflineReply.contains("Offline", ignoreCase = true))

        val storeOfflineReply = GeminiFallbackClient.buildLocalizedOfflineReply(
            language = RiderLanguage.ENGLISH,
            activeOrder = null,
            profile = RiderProfileEntity(assistantName = "Rider Bol"),
            liveScreen = hotspotCtx,
            utterance = "which store is near"
        )
        assertTrue(storeOfflineReply.contains("Indiranagar", ignoreCase = true))

        // 4. Multilingual voice intent routing for live screen, nearby stores, and Go Online / Go Offline
        val router = RiderIntentRouter(emptyMap())
        assertEquals(RiderIntent.DescribeCurrentScreen, router.parse("which screen is this", RiderLanguage.ENGLISH))
        assertEquals(RiderIntent.DescribeCurrentScreen, router.parse("ye konsi screen hai", RiderLanguage.HINDI))
        assertEquals(RiderIntent.FindNearbyStores, router.parse("which store is near me", RiderLanguage.ENGLISH))
        assertEquals(RiderIntent.FindNearbyStores, router.parse("go to nearest blinkit store", RiderLanguage.ENGLISH))
        assertEquals(RiderIntent.GoOnline, router.parse("go online", RiderLanguage.ENGLISH))
        assertEquals(RiderIntent.GoOnline, router.parse("blinkit online karo", RiderLanguage.HINDI))
        assertEquals(RiderIntent.GoOffline, router.parse("go offline", RiderLanguage.ENGLISH))
        assertEquals(RiderIntent.GoOffline, router.parse("duty band karo", RiderLanguage.HINDI))
    }

    @Test
    fun roadNoiseVoiceMatcher_andFuzzyWakeWordMatcher_handleIndianRoadNoise() {
        // 1. Fuzzy road-noise wake-word matching catches common street ASR mishearings
        val misheardWake = WakeWordMatcher.match("radar bol go online", WakeWordMatcher.DEFAULT_WAKE_NAME)
        assertTrue("Expected fuzzy wake match for 'radar bol go online'", misheardWake is WakeWordMatchResult.WakeWithCommand)
        assertEquals("go online", (misheardWake as WakeWordMatchResult.WakeWithCommand).strippedCommand)

        val bestFromNBest = WakeWordMatcher.pickBestCandidate(
            candidates = listOf("random traffic sound", "writer bol which screen is this"),
            assistantName = WakeWordMatcher.DEFAULT_WAKE_NAME
        )
        assertEquals("writer bol which screen is this", bestFromNBest)
        val parsedNBest = WakeWordMatcher.match(bestFromNBest, WakeWordMatcher.DEFAULT_WAKE_NAME)
        assertTrue(parsedNBest is WakeWordMatchResult.WakeWithCommand)
        assertEquals("which screen is this", (parsedNBest as WakeWordMatchResult.WakeWithCommand).strippedCommand)

        // Real-world Google ASR variants in Indian English, Hinglish, Hindi & Kannada scripts
        assertTrue(WakeWordMatcher.match("rider bolo", WakeWordMatcher.DEFAULT_WAKE_NAME) is WakeWordMatchResult.WakeOnly)
        assertTrue(WakeWordMatcher.match("ride a ball", WakeWordMatcher.DEFAULT_WAKE_NAME) is WakeWordMatchResult.WakeOnly)
        assertTrue(WakeWordMatcher.match("rider bo", WakeWordMatcher.DEFAULT_WAKE_NAME) is WakeWordMatchResult.WakeOnly)
        assertTrue(WakeWordMatcher.match("राइडर बॉल", WakeWordMatcher.DEFAULT_WAKE_NAME) is WakeWordMatchResult.WakeOnly)
        assertTrue(WakeWordMatcher.match("ರೈಡರ್ ಬಾಲ್", WakeWordMatcher.DEFAULT_WAKE_NAME) is WakeWordMatchResult.WakeOnly)

        val (_, bestMatch) = WakeWordMatcher.matchBestCandidate(
            candidates = listOf("ride or wall", "rider bol", "rider bol accept order"),
            assistantName = WakeWordMatcher.DEFAULT_WAKE_NAME
        )
        assertTrue("matchBestCandidate should prefer WakeWithCommand over WakeOnly", bestMatch is WakeWordMatchResult.WakeWithCommand)
        assertEquals("accept order", (bestMatch as WakeWordMatchResult.WakeWithCommand).strippedCommand)

        // 2. RoadNoiseVoiceMatcher strips low-frequency bike engine rumble (<100 Hz) while detecting articulated speech
        val matcher = RoadNoiseVoiceMatcher(voiceMatchEnabled = true, noiseSuppressionLevel = 2, initialFloorRms = 400.0)

        // Pure 80 Hz engine vibration rumble (high raw amplitude, very low speech-band pre-emphasized energy & low ZCR)
        val rumbleFrame = ShortArray(640) { i ->
            (3200.0 * kotlin.math.sin(2.0 * Math.PI * 80.0 * i / 16000.0)).toInt().toShort()
        }
        val rumbleMetrics = matcher.analyzeFrame(rumbleFrame, rumbleFrame.size)
        assertFalse("80 Hz engine rumble must be rejected by voice match filter", rumbleMetrics.isLikelyRiderVoice)

        // Articulated speech-band burst (~1.2 kHz formant carrier with syllable envelope -> speech ZCR & crest >= 1.8)
        val speechFrame = ShortArray(640) { i ->
            val env = if (i in 180..360) 1.0 else 0.12
            val wave = kotlin.math.sin(2.0 * Math.PI * 1250.0 * i / 16000.0) +
                0.5 * kotlin.math.sin(2.0 * Math.PI * 2400.0 * i / 16000.0)
            (5200.0 * env * wave).toInt().coerceIn(-32767, 32767).toShort()
        }
        val speechMetrics = matcher.analyzeFrame(speechFrame, speechFrame.size)
        assertTrue(
            "Articulated speech-band waveform should pass voice match (rms=${speechMetrics.speechBandRms}, zcr=${speechMetrics.zeroCrossingRate}, crest=${speechMetrics.crestFactor})",
            speechMetrics.isLikelyRiderVoice
        )
    }
}

