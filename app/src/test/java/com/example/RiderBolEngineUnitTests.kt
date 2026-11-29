package com.example

import com.example.connector.CachedNotificationAction
import com.example.connector.ConnectorRuntimeBridge
import com.example.connector.IndianDeliveryPlatform
import com.example.connector.IndianOfferParser
import com.example.connector.LiveNavigationHelper
import com.example.connector.RiderAppAction
import com.example.connector.Tier1NotificationActionHelper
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
import com.example.voice.RiderIntent
import com.example.voice.RiderIntentRouter
import com.example.voice.VoiceEngine
import com.example.voice.VoiceState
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
}
