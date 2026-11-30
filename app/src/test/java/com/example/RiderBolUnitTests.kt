package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.connector.CachedNotificationAction
import com.example.connector.ConnectorRuntimeBridge
import com.example.connector.IndianDeliveryPlatform
import com.example.connector.IndianOfferParser
import com.example.connector.LiveNavigationHelper
import com.example.connector.RiderAppAction
import com.example.connector.Tier1NotificationActionHelper
import com.example.connector.adapters.ActionRule
import com.example.connector.adapters.AdapterRegistry
import com.example.connector.adapters.AdapterRuleSet
import com.example.connector.adapters.RawNotificationData
import com.example.connector.adapters.RawScreenSnapshot
import com.example.connector.adapters.RuleDrivenDeliveryAdapter
import com.example.copilot.CustomerMessageCategory
import com.example.copilot.CustomerMessageClassifier
import com.example.copilot.SituationPlanner
import com.example.copilot.SituationSeverity
import com.example.core.CompetitionScorer
import com.example.core.CompetitionVerdict
import com.example.core.EarningsPeriod
import com.example.core.EarningsTrendAggregator
import com.example.core.FuelType
import com.example.core.IndianCityFuelTable
import com.example.core.MaintenanceUrgency
import com.example.core.NavigationLeg
import com.example.core.NavigationRouteHelper
import com.example.core.RiderLanguage
import com.example.core.VehicleEconomics
import com.example.core.VehicleHealthEngine
import com.example.core.VehicleMode
import androidx.room.Room
import com.example.data.DailyEarningsSummary
import com.example.data.DeliveryCustomerInfoEntity
import com.example.data.DeliveryOrderDetailsEntity
import com.example.data.InspectorLogEntity
import com.example.data.OrderRecordEntity
import com.example.data.OrderStatus
import com.example.data.RiderDatabase
import com.example.data.RiderProfileEntity
import com.example.data.RiderRepository
import kotlinx.coroutines.runBlocking
import com.example.earnings.RideProfitCalculator
import com.example.earnings.RiderSupportTicket
import com.example.earnings.SupportTicketCategory
import com.example.orderbrief.FuelWarningLevel
import com.example.orderbrief.MultiOrderAndShiftLedger
import com.example.orderbrief.OrderRankingStrategy
import com.example.orderbrief.RideLifecycleManager
import com.example.orderbrief.RideStage
import com.example.orderbrief.ShiftLossEntry
import com.example.routing.GeoPointData
import com.example.routing.OsrmRouteProvider
import com.example.telemetry.BatteryTelemetry
import com.example.telemetry.WeatherSnapshot
import com.example.voice.GeminiFallbackClient
import com.example.voice.IntentPhraseBank
import com.example.voice.RiderAiService
import com.example.voice.RiderIntent
import com.example.voice.RiderIntentRouter
import com.example.voice.WakeWordMatchResult
import com.example.voice.WakeWordMatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RiderBolUnitTests {

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    // 1. Fuel cost & net pay calculations
    @Test
    fun fuelCostAndNetPay_calculatesAccuratelyAcrossFuels() {
        // Petrol bike: 5.0 km at 50 km/L and ₹100/L -> ₹10.00 fuel, ₹75 gross -> ₹65 net
        val petrolCost = VehicleEconomics.calculateFuelCostInr(
            distanceKm = 5.0,
            mileageKmPerUnit = 50.0,
            fuelPricePerUnit = 100.0
        )
        assertEquals(10.0, petrolCost, 0.01)

        val petrolNet = VehicleEconomics.calculateNetPayInr(
            grossPayInr = 75.0,
            distanceKm = 5.0,
            mileageKmPerUnit = 50.0,
            fuelPricePerUnit = 100.0
        )
        assertEquals(65.0, petrolNet, 0.01)

        // CNG auto: 6.4 km at 32 km/kg and ₹89/kg -> 0.2 kg * 89 = ₹17.80
        val cngCost = VehicleEconomics.calculateFuelCostInr(
            distanceKm = 6.4,
            mileageKmPerUnit = 32.0,
            fuelPricePerUnit = 89.0
        )
        assertEquals(17.80, cngCost, 0.01)

        // Electric scooter: 8.0 km at 32 km/kWh and ₹8.20/kWh -> 0.25 * 8.20 = ₹2.05
        val evCost = VehicleEconomics.calculateFuelCostInr(
            distanceKm = 8.0,
            mileageKmPerUnit = 32.0,
            fuelPricePerUnit = 8.20
        )
        assertEquals(2.05, evCost, 0.01)

        // Zero or invalid inputs never produce NaN/Infinity
        assertEquals(0.0, VehicleEconomics.calculateFuelCostInr(0.0, 45.0, 102.0), 0.001)
        assertEquals(0.0, VehicleEconomics.calculateFuelCostInr(5.0, 0.0, 102.0), 0.001)
    }

    // 2. Remaining range calculation
    @Test
    fun remainingRange_calculatesFromTankPercentAndMileage() {
        // 11 L tank at 50% = 5.5 L * 48 km/L = 264.0 km
        val rangeHalf = VehicleEconomics.calculateRemainingRangeKm(
            tankCapacityUnits = 11.0,
            currentFuelPercent = 50,
            mileageKmPerUnit = 48.0
        )
        assertEquals(264.0, rangeHalf, 0.1)

        // 0% fuel -> 0 km
        assertEquals(
            0.0,
            VehicleEconomics.calculateRemainingRangeKm(11.0, 0, 48.0),
            0.01
        )

        // Over 100% gets clamped safely to 100%
        val rangeClamped = VehicleEconomics.calculateRemainingRangeKm(
            tankCapacityUnits = 5.5,
            currentFuelPercent = 140,
            mileageKmPerUnit = 40.0
        )
        assertEquals(220.0, rangeClamped, 0.1)
    }

    // 3. Fuel-vs-vehicle validation & per-fuel bounds
    @Test
    fun vehicleFuelRules_enforcesAllowedFuelsAndBounds() {
        // Bike: only Petrol & Electric allowed
        assertTrue(VehicleMode.BIKE.isFuelAllowed(FuelType.PETROL))
        assertTrue(VehicleMode.BIKE.isFuelAllowed(FuelType.ELECTRIC))
        assertFalse(VehicleMode.BIKE.isFuelAllowed(FuelType.DIESEL))
        assertFalse(VehicleMode.BIKE.isFuelAllowed(FuelType.CNG))
        assertFalse(VehicleMode.BIKE.isFuelAllowed(FuelType.LPG))
        assertEquals(FuelType.PETROL, VehicleMode.BIKE.coerceFuel(FuelType.DIESEL))

        // Scooter: only Petrol & Electric allowed
        assertFalse(VehicleMode.SCOOTER.isFuelAllowed(FuelType.CNG))
        assertEquals(FuelType.PETROL, VehicleMode.SCOOTER.coerceFuel(FuelType.CNG))

        // Auto & Car: CNG, LPG, Petrol, Diesel, Electric allowed
        assertTrue(VehicleMode.AUTO.isFuelAllowed(FuelType.CNG))
        assertTrue(VehicleMode.AUTO.isFuelAllowed(FuelType.LPG))
        assertTrue(VehicleMode.CAR.isFuelAllowed(FuelType.DIESEL))
        assertTrue(VehicleMode.CAR.isFuelAllowed(FuelType.ELECTRIC))

        // Per-fuel bounds clamping
        assertEquals(FuelType.PETROL.minMileage, FuelType.PETROL.clampMileage(1.0), 0.01)
        assertEquals(FuelType.PETROL.maxMileage, FuelType.PETROL.clampMileage(250.0), 0.01)
        assertEquals(FuelType.CNG.minTank, FuelType.CNG.clampTank(0.5), 0.01)
        assertEquals(FuelType.ELECTRIC.maxTank, FuelType.ELECTRIC.clampTank(200.0), 0.01)

        // Built-in city fuel table has approximate date label and aliases
        assertEquals("Nov 2026", IndianCityFuelTable.APPROXIMATE_PRICE_AS_OF)
        assertEquals("Bengaluru", IndianCityFuelTable.findByCityName("Bangalore").city)
        assertEquals("Delhi", IndianCityFuelTable.findByCityName("Gurugram").city)
    }

    // 4. Intent routing for EVERY language JSON phrase file (all 12 Indian languages + Hinglish)
    @Test
    fun intentRouter_loadsAndRoutesEveryLanguagePhraseFile() {
        val router = RiderIntentRouter.fromAssets(context)
        val expectedAssetCodes = RiderLanguage.entries.map { it.code } + "hinglish"
        assertEquals(13, expectedAssetCodes.size)

        for (code in expectedAssetCodes) {
            val rawJson = context.assets.open("intents/$code.json")
                .bufferedReader()
                .use { it.readText() }
            val bank = IntentPhraseBank.fromJson(rawJson)
            val lang = RiderLanguage.entries.firstOrNull { it.code == code } ?: RiderLanguage.HINDI

            assertTrue("[$code] accept phrases empty", bank.accept.isNotEmpty())
            assertTrue("[$code] decline phrases empty", bank.decline.isNotEmpty())
            assertTrue("[$code] picked_up phrases empty", bank.pickedUp.isNotEmpty())
            assertTrue("[$code] delivered phrases empty", bank.delivered.isNotEmpty())
            assertTrue("[$code] read_brief phrases empty", bank.readBrief.isNotEmpty())
            assertTrue("[$code] competition phrases empty", bank.competition.isNotEmpty())
            assertTrue("[$code] pre_ride_plan phrases empty", bank.preRidePlan.isNotEmpty())
            assertTrue("[$code] earnings phrases empty", bank.earnings.isNotEmpty())
            assertTrue("[$code] call_customer phrases empty", bank.callCustomer.isNotEmpty())
            assertTrue("[$code] sos phrases empty", bank.sos.isNotEmpty())
            assertTrue("[$code] confirm_yes phrases empty", bank.confirmYes.isNotEmpty())
            assertTrue("[$code] confirm_no phrases empty", bank.confirmNo.isNotEmpty())
            assertTrue("[$code] undo phrases empty", bank.undo.isNotEmpty())
            assertTrue("[$code] navigate phrases empty", bank.navigate.isNotEmpty())
            assertTrue("[$code] ai_support phrases empty", bank.aiSupport.isNotEmpty())
            assertTrue("[$code] leaving_home phrases empty", bank.leavingHome.isNotEmpty())
            assertTrue("[$code] quick_replies empty", bank.quickReplies.isNotEmpty())

            // Route first phrase from every intent bucket through RiderIntentRouter
            assertEquals("[$code] Accept", RiderIntent.AcceptOrder, router.parse(bank.accept.first(), lang))
            assertEquals("[$code] Decline", RiderIntent.DeclineOrder, router.parse(bank.decline.first(), lang))
            assertEquals("[$code] PickedUp", RiderIntent.MarkPickedUp, router.parse(bank.pickedUp.first(), lang))
            assertEquals("[$code] Delivered", RiderIntent.MarkDelivered, router.parse(bank.delivered.first(), lang))
            assertEquals("[$code] ReadBrief", RiderIntent.ReadOrderBrief, router.parse(bank.readBrief.first(), lang))
            assertEquals("[$code] Navigate", RiderIntent.StartNavigation, router.parse(bank.navigate.first(), lang))
            assertEquals("[$code] AiSupportMic", RiderIntent.OpenAiSupportMic, router.parse(bank.aiSupport.first(), lang))
            assertEquals("[$code] LeavingHome", RiderIntent.LeavingHomeBriefing, router.parse(bank.leavingHome.first(), lang))
            assertEquals("[$code] Competition", RiderIntent.CheckCompetition, router.parse(bank.competition.first(), lang))
            assertEquals("[$code] PreRide", RiderIntent.PreRidePlan, router.parse(bank.preRidePlan.first(), lang))
            assertEquals("[$code] Earnings", RiderIntent.EarningsSummary, router.parse(bank.earnings.first(), lang))
            assertEquals("[$code] CallCustomer", RiderIntent.CallCustomer, router.parse(bank.callCustomer.first(), lang))
            assertEquals("[$code] SOS", RiderIntent.TriggerSos, router.parse(bank.sos.first(), lang))
            assertEquals("[$code] Undo", RiderIntent.UndoAction, router.parse(bank.undo.first(), lang))

            // Voice confirmations prioritize yes/no when awaitingConfirmation = true
            assertEquals(
                "[$code] ConfirmYes",
                RiderIntent.ConfirmYes,
                router.parse(bank.confirmYes.first(), lang, awaitingConfirmation = true)
            )
            assertEquals(
                "[$code] ConfirmNo",
                RiderIntent.ConfirmNo,
                router.parse(bank.confirmNo.first(), lang, awaitingConfirmation = true)
            )

            // Quick replies route cleanly
            val (firstQrId, firstQrPhrases) = bank.quickReplies.entries.first()
            val qrResult = router.parse(firstQrPhrases.first(), lang)
            assertTrue("[$code] QuickReply failed for $firstQrId: got $qrResult", qrResult is RiderIntent.QuickReply)
        }
    }

    // 5. Phone, OTP, customer name, address, pincode masking & unverified adapter honesty
    @Test
    fun piiMasking_redactsSensitiveCustomerDataAndAdaptersReportUnverifiedStatus() {
        val raw = "Customer: Ramesh Kumar, Call +91 9876543210 or 8123456789, OTP: 4829, Deliver to Flat 402B Green Enclave, Bengaluru 560034"
        val masked = RiderRepository.sanitizePersonalInfo(raw)

        assertFalse("Phone +91 leaked", masked.contains("9876543210"))
        assertFalse("10-digit phone leaked", masked.contains("8123456789"))
        assertFalse("OTP leaked", masked.contains("4829"))
        assertFalse("Customer name leaked", masked.contains("Ramesh Kumar"))
        assertFalse("Flat address leaked", masked.contains("Flat 402B"))
        assertFalse("Pincode leaked", masked.contains("560034"))
        assertTrue(masked.contains("[REDACTED_PHONE]"))
        assertTrue(masked.contains("[REDACTED_OTP]"))
        assertTrue(masked.contains("[REDACTED_NAME]"))
        assertTrue(masked.contains("[REDACTED_ADDRESS]"))
        assertTrue(masked.contains("[REDACTED_PIN]"))

        // Exported adapter rules draft JSON preserves button structure without PII
        val draftJson = RiderRepository.buildRulesDraftFromLogs(
            listOf(
                InspectorLogEntity(
                    packageName = "com.example.delivery",
                    appLabel = "Sample Partner",
                    sourceType = "ACCESSIBILITY",
                    title = "OrderOfferActivity",
                    bodyText = "Customer: Priya Sharma 9988776655",
                    actionLabels = "Accept Order | Decline",
                    viewHierarchy = "Button#btn_accept_order"
                )
            )
        )
        assertTrue(draftJson.contains("Accept Order"))
        assertTrue(draftJson.contains("btn_accept_order"))
        assertFalse(draftJson.contains("9988776655"))
        assertFalse(draftJson.contains("Priya Sharma"))

        // Trained Indian delivery adapters are active & resolve all major partner package variants
        val registry = AdapterRegistry(context)
        assertFalse(registry.blinkit.rules.needsInspectorLog)
        assertFalse(registry.zomato.rules.needsInspectorLog)
        assertFalse(registry.swiggy.rules.needsInspectorLog)
        assertFalse(registry.zepto.rules.needsInspectorLog)
        assertFalse(registry.rapido.rules.needsInspectorLog)
        assertFalse(registry.porter.rules.needsInspectorLog)
        assertFalse(registry.loadshare.rules.needsInspectorLog)

        assertEquals("blinkit", registry.resolveForPackage("com.grofers.rider", false).appId)
        assertEquals("blinkit", registry.resolveForPackage("com.blinkit.rider", false).appId)
        assertEquals("zomato", registry.resolveForPackage("com.application.zomato.delivery", false).appId)
        assertEquals("swiggy", registry.resolveForPackage("in.swiggy.deliveryapp", false).appId)
        assertEquals("zepto", registry.resolveForPackage("com.zeptoconsumerapp.rider", false).appId)
        assertEquals("porter", registry.resolveForPackage("com.theporter.android.driverapp", false).appId)
        assertEquals("loadshare", registry.resolveForPackage("com.loadshare.deliveryapp", false).appId)

        // Package mismatch still strictly rejected
        assertFalse(
            registry.zomato.detectNewOrder(
                RawNotificationData("com.any.pkg", "New Order", "₹80 3 km")
            )
        )
        // Without Accessibility service attached, accept() safely reports buttonNotFound instead of faking success
        ConnectorRuntimeBridge.accessibilityRuleExecutor = null
        val acceptResult = registry.blinkit.accept()
        assertTrue(acceptResult.buttonNotFound)
    }

    // 6. Deterministic offline competition score
    @Test
    fun competitionScorer_computesDeterministicVerdictsOffline() {
        // Strong order: ₹85 net over 3.5 km (₹24.3/km), short 0.8 km pickup, light traffic, 14 mins
        val strong = CompetitionScorer.evaluate(
            netPayInr = 85.0,
            totalDistanceKm = 3.5,
            pickupDistanceKm = 0.8,
            estimatedMinutes = 14,
            trafficLevel = "Light",
            competingRidersCount = 4,
            minTargetNetPayInr = 45.0
        )
        assertEquals(CompetitionVerdict.ACCEPT_NOW, strong.verdict)
        assertTrue("Expected score >= 80, got ${strong.score}", strong.score >= 80)
        assertTrue(strong.offlineSummary.contains("4 riders", ignoreCase = true))

        // Weak order: ₹24 net over 6.5 km (₹3.7/km), long 4.0 km pickup, heavy traffic, 38 mins
        val weak = CompetitionScorer.evaluate(
            netPayInr = 24.0,
            totalDistanceKm = 6.5,
            pickupDistanceKm = 4.0,
            estimatedMinutes = 38,
            trafficLevel = "Heavy",
            competingRidersCount = 5,
            minTargetNetPayInr = 50.0
        )
        assertEquals(CompetitionVerdict.SKIP_WAIT, weak.verdict)
        assertTrue("Expected score < 46, got ${weak.score}", weak.score < 46)

        // Borderline order: ₹45 net over 4.8 km (~₹9.4/km), 2.2 km pickup, moderate traffic, 25 mins -> 18+12+6+9+3 = 48
        val borderline = CompetitionScorer.evaluate(
            netPayInr = 45.0,
            totalDistanceKm = 4.8,
            pickupDistanceKm = 2.2,
            estimatedMinutes = 25,
            trafficLevel = "Moderate",
            competingRidersCount = 2,
            minTargetNetPayInr = 50.0
        )
        assertEquals(CompetitionVerdict.EVALUATE, borderline.verdict)
        assertTrue("Expected 46..67, got ${borderline.score}", borderline.score in 46..67)
    }

    // 7. Data-driven Daily & Weekly delivery earnings trends aggregation
    @Test
    fun earningsTrendAggregator_bucketsDailyAndWeeklyDeliveredOrdersAccurately() {
        val baseCal = java.util.Calendar.getInstance().apply {
            set(2026, java.util.Calendar.NOVEMBER, 28, 20, 0, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }
        val nowMillis = baseCal.timeInMillis

        fun orderAt(daysAgo: Int, hourOfDay: Int, gross: Double, fuel: Double, dist: Double, status: OrderStatus): OrderRecordEntity {
            val c = java.util.Calendar.getInstance().apply {
                timeInMillis = nowMillis
                add(java.util.Calendar.DAY_OF_YEAR, -daysAgo)
                set(java.util.Calendar.HOUR_OF_DAY, hourOfDay)
                set(java.util.Calendar.MINUTE, 15)
            }
            return OrderRecordEntity(
                platformName = "Test",
                packageName = "test.pkg",
                restaurantName = "Test Kitchen",
                pickupArea = "A",
                dropArea = "B",
                distanceKm = dist,
                estimatedMinutes = 20,
                trafficLevel = "Moderate",
                restaurantsOnRoute = "None",
                grossPayInr = gross,
                fuelCostInr = fuel,
                netPayInr = gross - fuel,
                competingRidersCount = 2,
                status = status.name,
                createdAt = c.timeInMillis,
                completedAt = c.timeInMillis
            )
        }

        val sampleOrders = listOf(
            // Today Lunch (10-14): ₹80 gross, ₹10 fuel = ₹70 net
            orderAt(daysAgo = 0, hourOfDay = 12, gross = 80.0, fuel = 10.0, dist = 4.0, status = OrderStatus.DELIVERED),
            // Today Dinner (18-22): 2 orders totaling ₹190 gross, ₹25 fuel = ₹165 net
            orderAt(daysAgo = 0, hourOfDay = 19, gross = 100.0, fuel = 15.0, dist = 5.0, status = OrderStatus.DELIVERED),
            orderAt(daysAgo = 0, hourOfDay = 20, gross = 90.0, fuel = 10.0, dist = 3.5, status = OrderStatus.DELIVERED),
            // Today Declined order (must be excluded!)
            orderAt(daysAgo = 0, hourOfDay = 19, gross = 150.0, fuel = 20.0, dist = 6.0, status = OrderStatus.DECLINED),
            // 2 days ago: ₹120 gross, ₹20 fuel = ₹100 net
            orderAt(daysAgo = 2, hourOfDay = 13, gross = 120.0, fuel = 20.0, dist = 6.0, status = OrderStatus.DELIVERED),
            // 9 days ago (outside rolling 7-day weekly window — must be excluded!)
            orderAt(daysAgo = 9, hourOfDay = 13, gross = 300.0, fuel = 30.0, dist = 10.0, status = OrderStatus.DELIVERED)
        )

        val daily = EarningsTrendAggregator.buildDailyTrend(sampleOrders, nowMillis)
        assertEquals(EarningsPeriod.DAILY, daily.period)
        assertEquals(6, daily.points.size)
        assertEquals(3, daily.totalTrips)
        assertEquals(235.0, daily.totalNetInr, 0.01)
        assertEquals(35.0, daily.totalFuelInr, 0.01)
        assertEquals("6–10p", daily.bestPoint?.label)
        assertEquals(165.0, daily.bestPoint?.netInr ?: 0.0, 0.01)

        val weekly = EarningsTrendAggregator.buildWeeklyTrend(sampleOrders, nowMillis)
        assertEquals(EarningsPeriod.WEEKLY, weekly.period)
        assertEquals(7, weekly.points.size)
        assertEquals(4, weekly.totalTrips)
        assertEquals(335.0, weekly.totalNetInr, 0.01)
        assertEquals("Today", weekly.points.last().label)
        assertEquals(235.0, weekly.points.last().netInr, 0.01)
        assertEquals(100.0, weekly.points[4].netInr, 0.01)
    }

    // 8. Hands-free Navigation route target resolution & AI support voice inquiry parsing
    @Test
    fun navigationRouteHelper_selectsPickupOrDropBasedOnOrderStatus() {
        val bikeProfile = RiderProfileEntity(cityName = "Bengaluru", vehicleMode = VehicleMode.BIKE.name)
        val autoProfile = RiderProfileEntity(cityName = "Chennai", vehicleMode = VehicleMode.AUTO.name)

        fun sampleOrder(status: OrderStatus) = OrderRecordEntity(
            platformName = "Test",
            packageName = "test.pkg",
            restaurantName = "Meghana Foods",
            pickupArea = "Koramangala",
            dropArea = "HSR Layout",
            distanceKm = 4.2,
            estimatedMinutes = 18,
            trafficLevel = "Moderate",
            restaurantsOnRoute = "Empire",
            grossPayInr = 78.0,
            fuelCostInr = 9.0,
            netPayInr = 69.0,
            competingRidersCount = 2,
            status = status.name
        )

        // Incoming & Accepted -> Pickup with two-wheeler mode ("l") for bike
        val pickupTarget = NavigationRouteHelper.resolveTarget(sampleOrder(OrderStatus.ACCEPTED), bikeProfile)
        assertEquals(NavigationLeg.PICKUP, pickupTarget?.leg)
        assertEquals("l", pickupTarget?.travelModeCode)
        assertTrue(pickupTarget?.destinationQuery?.contains("Meghana Foods") == true)
        assertTrue(pickupTarget?.destinationQuery?.contains("Koramangala") == true)

        // Picked Up -> Drop area with driving mode ("d") for auto
        val dropTarget = NavigationRouteHelper.resolveTarget(sampleOrder(OrderStatus.PICKED_UP), autoProfile)
        assertEquals(NavigationLeg.DROP, dropTarget?.leg)
        assertEquals("d", dropTarget?.travelModeCode)
        assertTrue(dropTarget?.destinationQuery?.contains("HSR Layout") == true)
        assertFalse(dropTarget?.destinationQuery?.contains("Meghana Foods") == true)

        // Delivered, Declined, or null -> no navigation target
        assertNull(NavigationRouteHelper.resolveTarget(sampleOrder(OrderStatus.DELIVERED), bikeProfile))
        assertNull(NavigationRouteHelper.resolveTarget(sampleOrder(OrderStatus.DECLINED), bikeProfile))
        assertNull(NavigationRouteHelper.resolveTarget(null, bikeProfile))

        // Voice AI support prefix + inline question routes directly to AskAiQuestion with clean prompt
        val router = RiderIntentRouter.fromAssets(context)
        val aiInquiry = router.parse("AI support how much petrol for this route", RiderLanguage.ENGLISH)
        assertTrue(aiInquiry is RiderIntent.AskAiQuestion)
        assertEquals("how much petrol for this route", (aiInquiry as RiderIntent.AskAiQuestion).question)
    }

    // 9. Rule-driven Delivery App order parsing, PII stripping, and net-pay calculation
    @Test
    fun deliveryAppAdapter_parsesVerifiedOrderComputesNetPayAndMasksPii() {
        val verifiedRules = AdapterRuleSet(
            appId = "demo_verified",
            displayName = "Demo Verified Partner",
            status = "active",
            verified = true,
            packageName = "com.demo.verified.rider",
            notes = "Verified test fixture",
            notificationPatterns = listOf("new order", "delivery offer"),
            screenClassNames = listOf("OrderOfferActivity"),
            actions = mapOf("accept" to ActionRule(labels = listOf("Accept")))
        )
        val adapter = object : RuleDrivenDeliveryAdapter(verifiedRules) {}

        // 1) Notification detection enforces package match & ₹ pay pattern
        assertTrue(
            adapter.detectNewOrder(
                RawNotificationData(
                    packageName = "com.demo.verified.rider",
                    title = "New Order Offer",
                    body = "Meghana Biryani • 5.0 km • ₹85"
                )
            )
        )
        assertFalse(
            adapter.detectNewOrder(
                RawNotificationData(
                    packageName = "com.other.bank.upi",
                    title = "New Order Offer",
                    body = "₹85 paid"
                )
            )
        )

        // 2) Visible screen parsing extracts restaurant, pickup/drop, distance, ETA, fuel cost & net pay
        val profile = RiderProfileEntity(
            mileageKmPerUnit = 50.0,
            fuelPricePerUnit = 100.0,
            cityName = "Bengaluru"
        )
        val snapshot = RawScreenSnapshot(
            packageName = "com.demo.verified.rider",
            screenClassName = "OrderOfferActivity",
            visibleTexts = listOf(
                "Udupi Grand",
                "Pickup: Indiranagar 100ft Rd",
                "Drop: Koramangala 4th Block, Customer: Arun 9876543210",
                "5.0 km • 22 mins • ₹85"
            ),
            clickableLabels = listOf("Accept", "Decline")
        )
        val parsed = adapter.parseOrder(snapshot, profile)
        assertTrue("Expected parsed order", parsed != null)
        assertEquals("Udupi Grand", parsed!!.restaurantName)
        assertEquals("Indiranagar 100ft Rd", parsed.pickupArea)
        assertFalse("Customer phone leaked into dropArea", parsed.dropArea.contains("9876543210"))
        assertEquals(5.0, parsed.distanceKm, 0.01)
        assertEquals(22, parsed.estimatedMinutes)
        assertEquals(85.0, parsed.grossPayInr, 0.01)
        assertEquals(10.0, parsed.fuelCostInr, 0.01) // 5 km / 50 km/L * ₹100/L = ₹10
        assertEquals(75.0, parsed.netPayInr, 0.01)  // ₹85 - ₹10 = ₹75
        assertTrue(parsed.trafficLevel.contains("estimated", ignoreCase = true))
    }

    // 10. OSRM GeoJSON route parsing & offline Haversine fallback always mark traffic as estimated
    @Test
    fun osrmRouteProvider_parsesGeoJsonAndMarksTrafficEstimated() {
        val sampleOsrmJson = """
            {
              "code": "Ok",
              "routes": [
                {
                  "distance": 4620.0,
                  "duration": 720.0,
                  "geometry": {
                    "type": "LineString",
                    "coordinates": [
                      [77.5946, 12.9716],
                      [77.6101, 12.9610],
                      [77.6245, 12.9352]
                    ]
                  }
                }
              ]
            }
        """.trimIndent()

        val summary = OsrmRouteProvider.parseOsrmResponseJson(sampleOsrmJson, hourOfDay = 19)
        assertTrue("Expected non-null RouteSummary", summary != null)
        assertEquals(3, summary!!.points.size)
        assertEquals(4.6, summary.distanceKm, 0.1)
        assertTrue("Peak hour 19:00 should be Heavy", summary.trafficLevel == "Heavy")
        assertTrue("Traffic must be explicitly marked estimated", summary.isTrafficEstimated)
        assertTrue(summary.trafficDisplayLabel.contains("estimated", ignoreCase = true))

        val offline = OsrmRouteProvider.buildOfflineFallbackRoute(
            listOf(
                GeoPointData(12.9716, 77.5946, "Home"),
                GeoPointData(12.9352, 77.6245, "Pickup")
            ),
            hourOfDay = 14
        )
        assertTrue(offline.distanceKm > 3.0)
        assertTrue(offline.estimatedMinutes >= 5)
        assertTrue(offline.isTrafficEstimated)
        assertTrue(offline.trafficDisplayLabel.contains("estimated", ignoreCase = true))
    }

    // 11. Zero-touch Wake-Word Matcher detects Rider Bol default, custom user names, regional scripts, and daily analysis intents
    @Test
    fun wakeWordMatcher_detectsAssistantNameAndExtractsInlineCommands() {
        val wakeOnly = WakeWordMatcher.match("Hey Rider Bol", WakeWordMatcher.DEFAULT_WAKE_NAME)
        assertTrue("Expected WakeOnly for 'Hey Rider Bol'", wakeOnly is WakeWordMatchResult.WakeOnly)

        val inlineToday = WakeWordMatcher.match("Rider Bol what's today's things", WakeWordMatcher.DEFAULT_WAKE_NAME)
        assertTrue("Expected WakeWithCommand for inline daily query", inlineToday is WakeWordMatchResult.WakeWithCommand)
        assertEquals("what's today's things", (inlineToday as WakeWordMatchResult.WakeWithCommand).strippedCommand)

        val kannadaWake = WakeWordMatcher.match("ರೈಡರ್ ಬೋಲ್ ಓದು", WakeWordMatcher.DEFAULT_WAKE_NAME)
        assertTrue("Expected Kannada script wake match for Rider Bol", kannadaWake is WakeWordMatchResult.WakeWithCommand)

        val customUserWake = WakeWordMatcher.match("Hey Buddy accept order", "Buddy")
        assertTrue("Custom user-chosen wake name must match", customUserWake is WakeWordMatchResult.WakeWithCommand)
        assertEquals("accept order", (customUserWake as WakeWordMatchResult.WakeWithCommand).strippedCommand)

        val universalFallback = WakeWordMatcher.match("Rider Bol decline", "Buddy")
        assertTrue("Universal Rider Bol wake must always match", universalFallback is WakeWordMatchResult.WakeWithCommand)
        assertEquals("decline", (universalFallback as WakeWordMatchResult.WakeWithCommand).strippedCommand)

        val ambientNoise = WakeWordMatcher.match("traffic is heavy near silk board", WakeWordMatcher.DEFAULT_WAKE_NAME)
        assertEquals(WakeWordMatchResult.NoWakeMatch, ambientNoise)

        // Daily Analysis & Live Customer Voice Translation intents route accurately across languages
        val router = RiderIntentRouter.fromAssets(context)
        assertEquals(RiderIntent.DailyAnalysis, router.parse("what's today's things", RiderLanguage.ENGLISH))
        assertEquals(RiderIntent.DailyAnalysis, router.parse("aaj kya hai", RiderLanguage.HINDI))
        assertEquals(RiderIntent.DailyAnalysis, router.parse("ivattu enu", RiderLanguage.KANNADA))
        assertEquals(RiderIntent.CustomerVoiceTranslate, router.parse("translate customer", RiderLanguage.ENGLISH))
    }

    // 12. Vehicle Health Engine evaluates healthy, service-due, and EV battery telemetry accurately
    @Test
    fun vehicleHealthEngine_detectsServiceDueAndEvBatteryHealth() {
        val overdueProfile = RiderProfileEntity(
            vehicleMode = VehicleMode.BIKE.name,
            fuelType = FuelType.PETROL.name,
            odometerKm = 13400.0,
            lastServiceOdometerKm = 10000.0,
            serviceIntervalKm = 3000
        )
        val overdue = VehicleHealthEngine.evaluate(overdueProfile)
        assertEquals(MaintenanceUrgency.SERVICE_DUE, overdue.urgency)
        assertNull(overdue.evBatteryHealthPercent)
        assertTrue(overdue.spokenAlert.contains("overdue", ignoreCase = true))

        val evProfile = RiderProfileEntity(
            vehicleMode = VehicleMode.SCOOTER.name,
            fuelType = FuelType.ELECTRIC.name,
            odometerKm = 4200.0,
            lastServiceOdometerKm = 3000.0,
            serviceIntervalKm = 5000,
            evBatteryHealthPercent = 94
        )
        val evHealth = VehicleHealthEngine.evaluate(evProfile)
        assertEquals(MaintenanceUrgency.HEALTHY, evHealth.urgency)
        assertEquals(94, evHealth.evBatteryHealthPercent)
        assertTrue(evHealth.spokenAlert.contains("94 percent"))
    }

    // 13. Copilot CustomerMessageClassifier & SituationPlanner classify messages and critical alerts
    @Test
    fun copilotClassifierAndSituationPlanner_handleMessagesAndCriticalAlerts() {
        val etaMsg = CustomerMessageClassifier.classify("Bhaiya kitna time lagega?", etaMinutes = 8)
        assertEquals(CustomerMessageCategory.ETA_CHECK, etaMsg.category)
        assertTrue(etaMsg.suggestedReplyText.contains("8"))

        val gateMsg = CustomerMessageClassifier.classify("Please leave at security gate")
        assertEquals(CustomerMessageCategory.LEAVE_AT_GATE, gateMsg.category)

        // Ensure short word 'ok' does not false-match inside 'booked'
        val noFalseOk = CustomerMessageClassifier.classify("I booked this for dinner")
        assertEquals(CustomerMessageCategory.GENERAL, noFalseOk.category)

        val profile = RiderProfileEntity(assistantName = WakeWordMatcher.DEFAULT_WAKE_NAME)
        val health = VehicleHealthEngine.evaluate(profile)
        val lowBatteryPlan = SituationPlanner.evaluate(
            profile = profile,
            activeOrder = null,
            battery = BatteryTelemetry(levelPercent = 14, isCharging = false, temperatureCelsius = 34f),
            weather = null,
            vehicleHealth = health
        )
        assertEquals(SituationSeverity.CRITICAL, lowBatteryPlan.severity)
        assertTrue(lowBatteryPlan.headline.contains("Low Battery"))
    }

    // 14. Structured AI Shift Coach JSON parser, range clamping, and offline fallback prioritization
    @Test
    fun shiftCoach_parsesStructuredJsonClampsBoundsAndBuildsOfflineFallback() {
        val profile = RiderProfileEntity(
            cityName = "Bengaluru",
            autoAcceptMinNetPayInr = 55.0
        )
        val earnings = DailyEarningsSummary(
            completedCount = 5,
            declinedCount = 1,
            totalGrossInr = 450.0,
            totalFuelInr = 70.0,
            totalNetInr = 380.0,
            totalDistanceKm = 25.0,
            totalMinutes = 90
        )
        val healthyBattery = BatteryTelemetry(levelPercent = 76, isCharging = false, temperatureCelsius = 33f)

        val normalFallback = RiderAiService.buildOfflineShiftCoachFallback(
            earnings = earnings,
            profile = profile,
            battery = healthyBattery,
            weather = null,
            rangeKm = 120
        )
        assertTrue(normalFallback.isOfflineFallback)
        assertEquals(55, normalFallback.recommendedMinNetPayInr)
        assertTrue(normalFallback.estimatedHourlyInr in 140..480)
        assertTrue(normalFallback.headline.contains("₹55"))

        val lowBatteryFallback = RiderAiService.buildOfflineShiftCoachFallback(
            earnings = earnings,
            profile = profile,
            battery = BatteryTelemetry(levelPercent = 12, isCharging = false, temperatureCelsius = 35f),
            weather = null,
            rangeKm = 120
        )
        assertTrue(lowBatteryFallback.headline.contains("Charge phone", ignoreCase = true))

        val lowFuelFallback = RiderAiService.buildOfflineShiftCoachFallback(
            earnings = earnings,
            profile = profile,
            battery = healthyBattery,
            weather = null,
            rangeKm = 20
        )
        assertTrue(lowFuelFallback.headline.contains("fuel", ignoreCase = true))

        val weatherFallback = RiderAiService.buildOfflineShiftCoachFallback(
            earnings = earnings,
            profile = profile,
            battery = healthyBattery,
            weather = WeatherSnapshot(
                temperatureC = 27.0,
                rainMm = 6.5,
                windKmh = 18.0,
                conditionLabel = "Heavy Rain",
                alertMessage = "Heavy rain alert in Bengaluru.",
                isLive = true
            ),
            rangeKm = 120
        )
        assertTrue(weatherFallback.headline.contains("weather", ignoreCase = true))

        // Valid JSON parses cleanly and marks isOfflineFallback = false
        val validJson = """
            {
              "headline": "Focus on lunch rush clusters",
              "bestNextAction": "Wait near Indiranagar 100ft Rd for short 2-3 km orders.",
              "recommendedMinNetPayInr": 62,
              "estimatedHourlyInr": 290,
              "spokenCoaching": "Stay near Indiranagar for quick high-net lunch orders."
            }
        """.trimIndent()
        val parsed = RiderAiService.parseShiftCoachJson(validJson, normalFallback)
        assertFalse(parsed.isOfflineFallback)
        assertEquals("Focus on lunch rush clusters", parsed.headline)
        assertEquals(62, parsed.recommendedMinNetPayInr)
        assertEquals(290, parsed.estimatedHourlyInr)

        // Blank fields fall back safely and out-of-range numbers clamp within safe bounds
        val noisyJson = """
            {
              "headline": "",
              "bestNextAction": "   ",
              "recommendedMinNetPayInr": 9999,
              "estimatedHourlyInr": 12,
              "spokenCoaching": ""
            }
        """.trimIndent()
        val clamped = RiderAiService.parseShiftCoachJson(noisyJson, normalFallback)
        assertEquals(normalFallback.headline, clamped.headline)
        assertEquals(normalFallback.bestNextAction, clamped.bestNextAction)
        assertEquals(500, clamped.recommendedMinNetPayInr)
        assertEquals(80, clamped.estimatedHourlyInr)
        assertEquals(normalFallback.spokenCoaching, clamped.spokenCoaching)
    }

    // 15. IndianOfferParser across LoadShare (meters), Zomato, Blinkit, Porter + PII redaction
    @Test
    fun indianOfferParser_parsesLoadShareMetersAndIndianAppsWithPiiStripping() {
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

        // Non-offer chat message must return null
        val chatOnly = IndianOfferParser.parseOffer(
            packageName = "com.whatsapp",
            title = "Mom",
            lines = listOf("Come home for dinner")
        )
        assertNull(chatOnly)
    }

    // 16. MultiOrderAndShiftLedger: 4 ranking strategies, pre-accept fuel warnings, and shift ledger
    @Test
    fun multiOrderAndShiftLedger_ranksOrdersChecksFuelRangeAndBuildsLedger() {
        val bikeProfile = RiderProfileEntity(
            vehicleMode = VehicleMode.BIKE.name,
            fuelType = FuelType.PETROL.name,
            tankCapacityUnits = 10.0,
            currentFuelPercent = 5, // 0.5 L * 40 km/L = 20 km range
            mileageKmPerUnit = 40.0,
            fuelPricePerUnit = 100.0
        )

        // 18 km trip needs 24.3 km with 1.35x buffer > 20 km remaining -> INSUFFICIENT_RANGE
        val lowFuelWarn = MultiOrderAndShiftLedger.evaluatePreAcceptFuelWarning(18.0, bikeProfile)
        assertEquals(FuelWarningLevel.INSUFFICIENT_RANGE, lowFuelWarn.level)
        assertTrue(lowFuelWarn.spokenWarning.contains("Fuel warning", ignoreCase = true))

        // 5 km trip leaves 15 km (< 20 km) -> TIGHT_REFUEL_AFTER
        val tightWarn = MultiOrderAndShiftLedger.evaluatePreAcceptFuelWarning(5.0, bikeProfile)
        assertEquals(FuelWarningLevel.TIGHT_REFUEL_AFTER, tightWarn.level)

        // Cycle mode always SAFE with ₹0 fuel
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

        // Shift ledger report tracks deliveries, net profit, logged losses & wrong fills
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

    // 17. RideLifecycleManager 7-stage derivation & localized Kannada/Hindi/English profit briefs
    @Test
    fun rideLifecycleManager_derivesStagesAndLocalizedProfitBriefs() {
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

        val hiSnapshot = RideLifecycleManager.buildSnapshot(incoming, profile, RiderLanguage.HINDI)
        assertTrue(hiSnapshot.localizedProfitBrief.contains("नेट कमाई"))
    }

    // 18. RideProfitCalculator (Petrol/CNG/EV/Cycle), Support Tickets, Tier1 Helper, Two-Wheeler Nav & GeminiFallbackClient
    @Test
    fun profitCalculatorTier1NavAndGeminiFallback_workReliablyOffline() {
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
        assertTrue(reportText.contains("Swiggy"))
        assertTrue(reportText.contains("₹60"))

        // Tier 1 Notification Action matching & TTL expiry
        Tier1NotificationActionHelper.clearAll()
        val now = 1_000_000L
        Tier1NotificationActionHelper.recordTestActions(
            packageName = "com.loadshare.deliveryapp",
            actions = listOf(
                CachedNotificationAction(label = "Accept Order", pendingIntent = null, postedAtMs = now),
                CachedNotificationAction(label = "Decline", pendingIntent = null, postedAtMs = now)
            )
        )
        val matchedAccept = Tier1NotificationActionHelper.findMatchingAction(
            packageName = "com.loadshare.deliveryapp",
            action = RiderAppAction.ACCEPT,
            nowMs = now + 5_000L
        )
        assertEquals("Accept Order", matchedAccept?.label)
        val expiredAccept = Tier1NotificationActionHelper.findMatchingAction(
            packageName = "com.loadshare.deliveryapp",
            action = RiderAppAction.ACCEPT,
            nowMs = now + 200_000L
        )
        assertNull(expiredAccept)

        // Two-wheeler, Cycle & Auto Google Maps URIs
        assertTrue(LiveNavigationHelper.buildNavigationUri("Koramangala", VehicleMode.BIKE).toString().endsWith("&mode=l"))
        assertTrue(LiveNavigationHelper.buildNavigationUri("Koramangala", VehicleMode.CYCLE).toString().endsWith("&mode=b"))
        assertTrue(LiveNavigationHelper.buildNavigationUri("Koramangala", VehicleMode.AUTO).toString().endsWith("&mode=d"))

        // GeminiFallbackClient TTS cleaner & offline multilingual replies
        assertEquals("Accept now for 70 rupees.", GeminiFallbackClient.cleanForTts("**Accept** now for `70` rupees."))
        val offlineKannada = GeminiFallbackClient.buildLocalizedOfflineReply(
            language = RiderLanguage.KANNADA,
            activeOrder = null,
            profile = RiderProfileEntity(assistantName = "Rider Bol")
        )
        assertTrue(offlineKannada.contains("Rider Bol"))
    }

    @Test
    fun geminiDeliveryScreenAnalysisJson_parsesBlinkitOfferAndRejectsDashboard() {
        val geminiOfferJson = """
            {
              "isRealOrderOffer": true,
              "screenType": "INCOMING_OFFER",
              "storeName": "Blinkit Dark Store Indiranagar",
              "storePickupAddress": "12th Main Indiranagar, Bengaluru",
              "customerDropArea": "Customer: Suresh 9876543210, Domlur Layout",
              "orderPayoutInr": 82.0,
              "totalDistanceKm": 3.4,
              "estimatedMinutes": 15,
              "acceptButtonText": "Slide to Accept",
              "isSlideToAccept": true,
              "declineButtonText": "Decline",
              "confidence": 0.94
            }
        """.trimIndent()
        val parsedGemini = RiderAiService.parseDeliveryScreenAnalysisJson(geminiOfferJson)
        assertTrue("Expected non-null parsed Gemini offer", parsedGemini != null)
        assertTrue(parsedGemini!!.isRealOrderOffer)
        assertEquals("Blinkit Dark Store Indiranagar", parsedGemini.storeName)
        assertEquals("12th Main Indiranagar, Bengaluru", parsedGemini.storePickupAddress)
        assertFalse("Phone must be masked", parsedGemini.customerDropArea.contains("9876543210"))
        assertEquals(82.0, parsedGemini.orderPayoutInr, 0.01)
        assertTrue(parsedGemini.isSlideToAccept)

        val geminiNonOfferJson = """
            {
              "isRealOrderOffer": false,
              "screenType": "DASHBOARD_OR_EARNINGS",
              "storeName": "",
              "storePickupAddress": "",
              "customerDropArea": "",
              "orderPayoutInr": 0.0,
              "totalDistanceKm": 0.0,
              "estimatedMinutes": 0,
              "acceptButtonText": "",
              "isSlideToAccept": false,
              "declineButtonText": "",
              "confidence": 0.98
            }
        """.trimIndent()
        val parsedDashboard = RiderAiService.parseDeliveryScreenAnalysisJson(geminiNonOfferJson)
        assertTrue("Expected non-null parsed dashboard response", parsedDashboard != null)
        assertFalse(parsedDashboard!!.isRealOrderOffer)
        assertEquals("DASHBOARD_OR_EARNINGS", parsedDashboard.screenType)
    }

    // 19. Room v4 offline delivery schema: order details, customer info (PII-sanitized), and delivery status history
    @Test
    fun roomDatabaseV4_storesAndQueriesOrderDetailsCustomerInfoAndStatusHistoryOffline() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, RiderDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repo = RiderRepository(db)
            val order = OrderRecordEntity(
                platformName = "Blinkit",
                packageName = "com.grofers.rider",
                restaurantName = "Blinkit Dark Store HSR",
                pickupArea = "27th Main Road, HSR Layout Sector 1",
                dropArea = "Koramangala 4th Block, Customer: Arun 9876543210",
                distanceKm = 3.2,
                estimatedMinutes = 14,
                trafficLevel = "Moderate",
                restaurantsOnRoute = "Sony Signal",
                grossPayInr = 78.0,
                fuelCostInr = 7.2,
                netPayInr = 70.8,
                competingRidersCount = 3,
                status = OrderStatus.INCOMING.name
            )
            val orderId = repo.saveOrderWithFullDetails(
                order = order,
                details = DeliveryOrderDetailsEntity(
                    orderId = 0L,
                    externalOrderRef = "BK-492817",
                    storeName = "Blinkit Dark Store HSR",
                    storePickupAddress = "27th Main Road, HSR Layout Sector 1",
                    itemCount = 6,
                    isCashOnDelivery = true,
                    codAmountInr = 420.0
                ),
                customerInfo = DeliveryCustomerInfoEntity(
                    orderId = 0L,
                    maskedCustomerAlias = "Customer: Arun Kumar",
                    dropLocality = "Koramangala 4th Block",
                    dropInstructions = "Leave at gate, call 9876543210, OTP 4829",
                    preferredLanguage = "en"
                ),
                source = "ACCESSIBILITY",
                screenType = "INCOMING_ORDER_OFFER",
                statusNote = "Scanned live from Blinkit"
            )
            assertTrue("Expected positive generated orderId", orderId > 0L)

            // Transition order status twice and confirm full status audit trail is persisted offline
            repo.updateOrderStatus(orderId, OrderStatus.ACCEPTED, source = "VOICE", note = "Rider said accept")
            repo.updateOrderStatus(orderId, OrderStatus.PICKED_UP, source = "VOICE", note = "Picked up 6 items")

            val full = repo.getOrderWithDetails(orderId)
            assertTrue("Expected non-null OrderWithFullDetails", full != null)
            assertEquals("Blinkit", full!!.order.platformName)
            assertEquals(OrderStatus.PICKED_UP.name, full.order.status)

            // Verify order details child entity
            val details = full.details
            assertTrue("Expected DeliveryOrderDetailsEntity", details != null)
            assertEquals("BK-492817", details!!.externalOrderRef)
            assertEquals(6, details.itemCount)
            assertTrue(details.isCashOnDelivery)
            assertEquals(420.0, details.codAmountInr, 0.01)

            // Verify customer info child entity sanitizes PII before storing locally
            val customer = full.customerInfo
            assertTrue("Expected DeliveryCustomerInfoEntity", customer != null)
            assertEquals("Koramangala 4th Block", customer!!.dropLocality)
            assertFalse("Phone must be redacted in customerInfo", customer.dropInstructions.contains("9876543210"))
            assertFalse("OTP must be redacted in customerInfo", customer.dropInstructions.contains("4829"))

            // Verify delivery status timeline (INCOMING -> ACCEPTED -> PICKED_UP) & offline sync queue
            assertEquals(3, full.statusHistory.size)
            val statuses = full.statusHistory.map { it.status }
            assertTrue(statuses.contains(OrderStatus.INCOMING.name))
            assertTrue(statuses.contains(OrderStatus.ACCEPTED.name))
            assertTrue(statuses.contains(OrderStatus.PICKED_UP.name))

            val unsynced = repo.getUnsyncedStatusEntries()
            assertEquals(3, unsynced.size)
            repo.markStatusEntrySynced(unsynced.first().statusEntryId)
            assertEquals(2, repo.getUnsyncedStatusEntries().size)
        } finally {
            db.close()
        }
    }
}

