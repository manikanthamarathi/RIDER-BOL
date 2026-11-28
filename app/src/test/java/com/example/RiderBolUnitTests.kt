package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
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
import com.example.data.InspectorLogEntity
import com.example.data.OrderRecordEntity
import com.example.data.OrderStatus
import com.example.data.RiderProfileEntity
import com.example.data.RiderRepository
import com.example.routing.GeoPointData
import com.example.routing.OsrmRouteProvider
import com.example.telemetry.BatteryTelemetry
import com.example.voice.IntentPhraseBank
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

        // Unverified platform adapters explicitly require Inspector logs and do not fake connections
        val registry = AdapterRegistry(context)
        assertTrue(registry.zomato.rules.needsInspectorLog)
        assertTrue(registry.swiggy.rules.needsInspectorLog)
        assertFalse(
            registry.zomato.detectNewOrder(
                RawNotificationData("com.any.pkg", "New Order", "₹80 3 km")
            )
        )
        val acceptResult = registry.zomato.accept()
        assertTrue(acceptResult.buttonNotFound)
        assertTrue(acceptResult.message.contains("not connected yet", ignoreCase = true))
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

    // 11. Zero-touch Wake-Word Matcher detects assistant name, regional scripts, and inline Accept/Decline commands
    @Test
    fun wakeWordMatcher_detectsAssistantNameAndExtractsInlineCommands() {
        val wakeOnly = WakeWordMatcher.match("Hey Diya", "Diya")
        assertTrue("Expected WakeOnly for 'Hey Diya'", wakeOnly is WakeWordMatchResult.WakeOnly)

        val inlineAccept = WakeWordMatcher.match("Hey Diya accept order", "Diya")
        assertTrue("Expected WakeWithCommand for inline accept", inlineAccept is WakeWordMatchResult.WakeWithCommand)
        assertEquals("accept order", (inlineAccept as WakeWordMatchResult.WakeWithCommand).strippedCommand)

        val kannadaWake = WakeWordMatcher.match("ದಿಯಾ ಓದು", "Diya")
        assertTrue("Expected Kannada script wake match", kannadaWake is WakeWordMatchResult.WakeWithCommand)

        val universalFallback = WakeWordMatcher.match("Rider Bol decline", "Kavya")
        assertTrue("Universal Rider Bol wake must always match", universalFallback is WakeWordMatchResult.WakeWithCommand)
        assertEquals("decline", (universalFallback as WakeWordMatchResult.WakeWithCommand).strippedCommand)

        val ambientNoise = WakeWordMatcher.match("traffic is heavy near silk board", "Diya")
        assertEquals(WakeWordMatchResult.NoWakeMatch, ambientNoise)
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

        val profile = RiderProfileEntity(assistantName = "Diya")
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
}
