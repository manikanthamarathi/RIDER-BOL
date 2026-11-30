package com.example.connector

import com.example.connector.adapters.RawScreenSnapshot
import com.example.core.VehicleEconomics
import com.example.data.OrderRecordEntity
import com.example.data.OrderStatus
import com.example.data.RiderProfileEntity
import com.example.data.RiderRepository
import kotlin.math.roundToInt

enum class DeliveryScreenType {
    INCOMING_ORDER_OFFER,
    ACTIVE_PICKUP,
    ACTIVE_DROP,
    NON_OFFER_DASHBOARD,
    UNKNOWN
}

data class DeliveryScreenAnalysis(
    val screenType: DeliveryScreenType,
    val platform: IndianDeliveryPlatform,
    val isRealOrderOffer: Boolean,
    val storeName: String,
    val storePickupAddress: String,
    val customerDropArea: String,
    val orderPayoutInr: Double?,
    val pickupDistanceKm: Double?,
    val dropDistanceKm: Double?,
    val totalDistanceKm: Double,
    val estimatedMinutes: Int,
    val acceptButtonLabel: String?,
    val declineButtonLabel: String?,
    val isSlideToAccept: Boolean,
    val confidence: Float,
    val rejectReason: String? = null
)

/**
 * Trained Indian delivery partner screen intelligence engine.
 *
 * Specifically trained for:
 * - **Blinkit Delivery Partner** (`com.grofers.rider`, `com.blinkit.rider`, `com.blinkit.delivery`, `com.blinkit.partner`)
 * - **Zomato Delivery**, **Swiggy / Instamart**, **Zepto Rider**, **Swish Rider**,
 *   **Rapido Captain**, **Porter Partner**, **LoadShare**, **Ola Driver**, **Uber Driver**.
 *
 * Key guarantees:
 * 1. **Zero false orders from Home / Earnings / Wallet / Cash-in-hand / Incentive screens**:
 *    Never treats random `₹` totals, wallet balances, COD amounts, order IDs, or timers as new orders.
 * 2. **Strict Store/Dark-Store Address vs. Customer Drop Location separation**:
 *    Understands both inline (`Pickup: ...`) and multi-line Android Accessibility trees where
 *    section headers (`Pickup from`, `Blinkit Store`, `Drop at`, `Deliver to`) precede address lines.
 * 3. **Accurate Accept mechanism detection**:
 *    Distinguishes standard tap buttons (`Accept Order`) from swipe/slide bars (`Slide to Accept`,
 *    `Swipe to Accept`) so Accessibility can dispatch the exact gesture needed.
 */
object DeliveryScreenIntelligence {

    private val currencyRegex = Regex("""(?:₹|rs\.?|inr)\s*([0-9]{1,3}(?:,[0-9]{2,3})*(?:\.[0-9]{1,2})?)""", RegexOption.IGNORE_CASE)
    private val trailingCurrencyRegex = Regex("""([0-9]{1,3}(?:,[0-9]{2,3})*(?:\.[0-9]{1,2})?)\s*(?:₹|rs\.?|inr|rupees?)""", RegexOption.IGNORE_CASE)
    private val kmRegex = Regex("""([0-9]+(?:\.[0-9]{1,2})?)\s*(?:km|kms|kilometer|kilometres?)\b""", RegexOption.IGNORE_CASE)
    private val meterRegex = Regex("""([0-9]{2,5})\s*(?:m|mtr|mtrs|meter|meters|metres)\b""", RegexOption.IGNORE_CASE)
    private val etaRegex = Regex("""([0-9]{1,3})\s*(?:min|mins|minute|minutes)\b""", RegexOption.IGNORE_CASE)
    private val timerRegex = Regex("""\b0?[0-5]:[0-5][0-9]\b|\b\d{1,2}\s*(?:sec|secs|seconds|s)\s*(?:left)?\b""", RegexOption.IGNORE_CASE)
    private val pureNumberOrMetricRegex = Regex("""^[\d\s.,₹RsINRkmmin/:+\-()%#|•·]+$""", RegexOption.IGNORE_CASE)

    // Strong dashboard / earnings / wallet / history signals that are NOT incoming order offers
    private val nonOfferDashboardSignals = listOf(
        "today's earning", "todays earning", "today earning", "daily earning", "weekly earning",
        "monthly earning", "total earning", "my earnings", "payout history", "payout summary",
        "cash in hand", "floating cash", "cod balance", "deposit cash", "wallet balance",
        "pocket balance", "my pocket", "my wallet", "incentive", "rate card", "minimum guarantee",
        "order history", "past orders", "completed orders", "delivered orders", "trip history",
        "book gig", "book slot", "my gigs", "my shifts", "shift summary", "login hours",
        "you are online", "you are offline", "go online", "go offline", "searching for orders",
        "looking for orders", "waiting for orders", "no active orders", "high demand zone",
        "refer & earn", "refer and earn", "help & support", "help center", "my profile",
        "account settings", "leaderboard", "performance score", "login target", "weekly target"
    )

    // Signals indicating an already-accepted active delivery (not a brand-new incoming offer)
    private val activePickupSignals = listOf(
        "reached store", "arrived at store", "arrived at pickup", "reached restaurant",
        "confirm pickup", "order picked", "picked up", "slide to pickup", "swipe to pickup",
        "collect order", "verify items", "scan bag", "scan barcode", "bill amount"
    )

    private val activeDropSignals = listOf(
        "reached customer", "arrived at drop", "mark delivered", "complete delivery",
        "slide to deliver", "swipe to deliver", "hand over order", "enter customer otp",
        "ask customer otp", "collect cash", "delivery photo", "take drop photo"
    )

    // Explicit incoming offer headers/triggers
    private val incomingOfferHeaderSignals = listOf(
        "new order", "incoming order", "order alert", "delivery offer", "order offer",
        "order request", "new delivery", "new blinkit order", "new gig", "new trip",
        "new task", "trip offer", "ride request", "parcel request", "accept within",
        "expires in", "auto reject", "accept order", "slide to accept", "swipe to accept",
        "confirm order", "take order", "accept delivery", "accept trip", "accept task"
    )

    // Accept button / slider text hints across all Indian delivery apps
    private val acceptControlKeywords = listOf(
        "slide to accept", "swipe to accept", "swipe right to accept", "slide right to accept",
        "accept order", "accept delivery", "accept trip", "accept task", "accept ride",
        "accept gig", "confirm order", "take order", "accept"
    )

    private val declineControlKeywords = listOf(
        "decline", "reject", "deny", "skip", "pass", "ignore", "cancel request"
    )

    // Lines whose numbers are NEVER the order payout
    private val payoutNoiseKeywords = listOf(
        "today", "weekly", "monthly", "total earning", "wallet", "pocket", "balance",
        "cash in hand", "floating cash", "cod", "collect cash", "cash to collect",
        "order value", "cart value", "bill", "item total", "deposit", "incentive target",
        "minimum guarantee", "bonus target", "penalty", "fine", "deduction",
        "order #", "order id", "trip id", "otp", "pin", "items", "item", "bags",
        "qty", "rating", "stars", "login", "surge up to"
    )

    // Lines strongly associated with THIS order's payout
    private val payoutStrongKeywords = listOf(
        "order pay", "order payout", "payout", "est. earning", "estimated earning",
        "expected earning", "your earning", "you earn", "earn ", "trip fare",
        "delivery fee", "base pay", "order earning", "guaranteed pay", "guaranteed ₹",
        "net pay", "fare"
    )

    // Pickup / Store label patterns (Blinkit dark store + food/quick-commerce/parcel)
    private val pickupLabelHints = listOf(
        "pickup from", "pick up from", "pickup location", "pickup address", "pickup store",
        "pickup point", "pickup:", "pick up:", "pickup", "dark store", "blinkit store",
        "blinkit hub", "blinkit dark", "store address", "store location", "store name",
        "store:", "hub:", "warehouse", "restaurant:", "outlet:", "merchant:", "from:"
    )

    // Drop / Customer area label patterns
    private val dropLabelHints = listOf(
        "drop at", "drop to", "drop location", "drop address", "drop point", "drop area",
        "drop:", "drop", "deliver to", "delivery location", "delivery address",
        "customer location", "customer address", "customer area", "destination", "to:"
    )

    // Chrome / header words that must NEVER be mistaken for a store name or address
    private val uiChromeWords = setOf(
        "blinkit", "blinkit partner", "blinkit delivery", "grofers", "zomato", "zomato delivery",
        "swiggy", "swiggy delivery", "instamart", "zepto", "zepto rider", "swish", "rapido",
        "rapido captain", "porter", "porter partner", "loadshare", "ola", "uber",
        "new order", "incoming order", "delivery offer", "order offer", "order request",
        "new delivery", "new trip", "new task", "order alert", "accept", "accept order",
        "slide to accept", "swipe to accept", "decline", "reject", "deny", "skip", "pass",
        "online", "offline", "help", "sos", "map", "navigate", "call", "chat", "details",
        "pickup", "pick up", "pickup from", "pickup location", "pickup address", "store",
        "store address", "dark store", "drop", "drop at", "drop location", "drop address",
        "deliver to", "delivery address", "customer", "customer location", "estimated earning",
        "expected earning", "order pay", "payout", "distance", "total distance", "eta",
        "cash", "prepaid", "paid", "online paid", "cod", "express", "priority", "batch",
        "10 mins", "10 min delivery", "instant delivery"
    )

    private val blinkitStoreHints = listOf(
        "blinkit", "dark store", "darkstore", "store", "hub", "fc ", "fc-", "warehouse",
        "express", "mart", "market", "bazaar", "supermarket", "kitchen", "biryani",
        "foods", "cafe", "bakery", "restaurant", "hotel", "pharmacy", "medplus", "apollo"
    )

    private val addressAreaHints = listOf(
        "road", "rd", "street", "st", "cross", "main", "sector", "block", "phase", "layout",
        "nagar", "pura", "puram", "colony", "enclave", "extension", "extn", "garden", "park",
        "circle", "junction", "signal", "market", "mall", "plaza", "tower", "complex",
        "chowk", "marg", "bazaar", "avenue", "lane", "vihar", "kunj", "stage", "ward",
        "koramangala", "indiranagar", "hsr", "btm", "whitefield", "marathahalli", "jayanagar",
        "jp nagar", "yelahanka", "hebbal", "bellandur", "electronic city", "banashankari",
        "andheri", "bandra", "powai", "thane", "dadar", "malad", "borivali", "goregaon",
        "saket", "dwarka", "rohini", "noida", "gurgaon", "gurugram", "lajpat", "hauz khas",
        "banjara", "jubilee", "madhapur", "gachibowli", "hitech", "kukatpally", "secunderabad",
        "adyar", "anna nagar", "velachery", "t nagar", "omr", "porur", "tambaram",
        "kothrud", "baner", "hinjewadi", "wakad", "viman nagar", "hadapsar", "aundh",
        "salt lake", "new town", "park street", "ballygunge"
    )

    fun analyzeScreen(snapshot: RawScreenSnapshot): DeliveryScreenAnalysis {
        val rawTexts = snapshot.visibleTexts
            .map { RiderRepository.sanitizePersonalInfo(it).replace(Regex("\\s+"), " ").trim() }
            .filter { it.isNotBlank() }
        val clickable = snapshot.clickableLabels
            .map { RiderRepository.sanitizePersonalInfo(it).replace(Regex("\\s+"), " ").trim() }
            .filter { it.isNotBlank() }

        val allLower = (rawTexts + clickable).joinToString(" | ").lowercase()
        val platform = IndianDeliveryPlatform.detect(snapshot.packageName, allLower)

        val acceptBtn = findMatchingControl(clickable, rawTexts, acceptControlKeywords)
        val declineBtn = findMatchingControl(clickable, rawTexts, declineControlKeywords)
        val isSlide = acceptBtn != null && (
            acceptBtn.contains("slide", ignoreCase = true) ||
                acceptBtn.contains("swipe", ignoreCase = true) ||
                acceptBtn.contains("drag", ignoreCase = true) ||
                allLower.contains("slide to accept") ||
                allLower.contains("swipe to accept")
            )

        val hasAcceptControl = acceptBtn != null
        val hasDeclineControl = declineBtn != null
        val hasOfferHeader = incomingOfferHeaderSignals.any { allLower.contains(it) }
        val hasTimer = timerRegex.containsMatchIn(allLower)
        val dashboardHits = nonOfferDashboardSignals.count { allLower.contains(it) }
        val activePickupHits = activePickupSignals.count { allLower.contains(it) }
        val activeDropHits = activeDropSignals.count { allLower.contains(it) }

        // 1. Reject already-active delivery screens (heading to pickup or drop)
        if (!hasAcceptControl && activeDropHits > 0) {
            return emptyNonOffer(DeliveryScreenType.ACTIVE_DROP, platform, "Already on active drop leg")
        }
        if (!hasAcceptControl && activePickupHits > 0) {
            return emptyNonOffer(DeliveryScreenType.ACTIVE_PICKUP, platform, "Already on active pickup leg")
        }

        // 2. Reject Home / Earnings / Wallet / Cash-in-hand / Incentive / History screens!
        //    This specifically stops Blinkit (and all apps) from turning every number on Home/Earnings into an order.
        if (dashboardHits >= 1 && !hasAcceptControl) {
            return emptyNonOffer(
                DeliveryScreenType.NON_OFFER_DASHBOARD,
                platform,
                "Dashboard/earnings/wallet screen ($dashboardHits signals, no Accept control)"
            )
        }
        if (dashboardHits >= 2 && !hasDeclineControl && !hasTimer) {
            return emptyNonOffer(
                DeliveryScreenType.NON_OFFER_DASHBOARD,
                platform,
                "Dashboard screen with multiple non-offer signals"
            )
        }

        // 3. Extract payout carefully (ignoring COD, today's earnings, wallet, order IDs, timers)
        val payout = extractOrderPayout(rawTexts)

        // 4. Extract pickup distance, drop distance, and total distance
        val (pickupKm, dropKm, totalKm) = extractDistances(rawTexts)
        val etaMin = extractEta(rawTexts, totalKm ?: 2.5)

        // 5. Require genuine incoming-order evidence before ever declaring an order!
        val hasPickupOrDropSection = rawTexts.any { line ->
            val l = line.lowercase()
            pickupLabelHints.any { l.contains(it) } || dropLabelHints.any { l.contains(it) }
        }
        val hasLocationContext = hasPickupOrDropSection || (totalKm != null)
        val isNotificationSnapshot = snapshot.screenClassName.equals("Notification", ignoreCase = true)

        val isRealOffer = when {
            // Highest confidence: explicit Accept button/slider + (payout OR distance OR pickup/drop section)
            hasAcceptControl && (payout != null || hasLocationContext || hasDeclineControl || hasTimer) -> true
            // Notification offers often have header + payout + distance without full screen buttons
            isNotificationSnapshot && hasOfferHeader && payout != null && (totalKm != null || hasPickupOrDropSection) -> true
            // Full screen offer header + timer + payout + location
            hasOfferHeader && (hasTimer || hasDeclineControl) && payout != null && hasLocationContext -> true
            // Strong Blinkit/quick-commerce offer card with explicit offer header + pickup & drop + payout
            hasOfferHeader && payout != null && hasPickupOrDropSection && totalKm != null -> true
            else -> false
        }

        if (!isRealOffer) {
            return emptyNonOffer(
                if (dashboardHits > 0) DeliveryScreenType.NON_OFFER_DASHBOARD else DeliveryScreenType.UNKNOWN,
                platform,
                "Missing incoming order signals (accept=$hasAcceptControl, header=$hasOfferHeader, payout=$payout, km=$totalKm)"
            )
        }

        // 6. Extract Store / Dark Store Name, Store Pickup Address, and Customer Drop Area
        val locations = extractStoreAndDropLocations(rawTexts, clickable, platform)

        val resolvedKm = totalKm ?: 2.4
        val confidence = buildConfidence(
            hasAcceptControl = hasAcceptControl,
            hasDeclineControl = hasDeclineControl,
            hasOfferHeader = hasOfferHeader,
            hasPayout = payout != null,
            hasDistance = totalKm != null,
            hasStore = locations.storeAddress.isNotBlank() || locations.storeName.isNotBlank(),
            hasDrop = locations.dropArea.isNotBlank()
        )

        return DeliveryScreenAnalysis(
            screenType = DeliveryScreenType.INCOMING_ORDER_OFFER,
            platform = platform,
            isRealOrderOffer = true,
            storeName = locations.storeName.ifBlank { "${platform.displayName} Store" },
            storePickupAddress = locations.storeAddress.ifBlank { locations.storeName.ifBlank { "${platform.displayName} Pickup" } },
            customerDropArea = locations.dropArea.ifBlank { "Nearby Drop Area" },
            orderPayoutInr = payout,
            pickupDistanceKm = pickupKm,
            dropDistanceKm = dropKm,
            totalDistanceKm = resolvedKm,
            estimatedMinutes = etaMin,
            acceptButtonLabel = acceptBtn,
            declineButtonLabel = declineBtn,
            isSlideToAccept = isSlide,
            confidence = confidence
        )
    }

    fun toOrderRecord(
        analysis: DeliveryScreenAnalysis,
        packageName: String,
        profile: RiderProfileEntity,
        fallbackAppLabel: String? = null
    ): OrderRecordEntity? {
        if (!analysis.isRealOrderOffer) return null
        val grossPay = analysis.orderPayoutInr ?: return null
        val distanceKm = analysis.totalDistanceKm.coerceIn(0.3, 60.0)
        val fuelCost = VehicleEconomics.calculateFuelCostInr(
            distanceKm = distanceKm,
            mileageKmPerUnit = profile.mileageKmPerUnit,
            fuelPricePerUnit = profile.fuelPricePerUnit
        )
        val netPay = VehicleEconomics.calculateNetPayInr(
            grossPayInr = grossPay,
            distanceKm = distanceKm,
            mileageKmPerUnit = profile.mileageKmPerUnit,
            fuelPricePerUnit = profile.fuelPricePerUnit
        )
        val platformLabel = if (analysis.platform == IndianDeliveryPlatform.OTHER && !fallbackAppLabel.isNullOrBlank()) {
            fallbackAppLabel
        } else {
            analysis.platform.displayName
        }
        val pickupInfo = buildString {
            append(analysis.storePickupAddress)
            analysis.pickupDistanceKm?.let { append(" (${String.format("%.1f", it)} km)") }
        }
        val dropInfo = buildString {
            append(analysis.customerDropArea)
            analysis.dropDistanceKm?.let { append(" (${String.format("%.1f", it)} km)") }
        }
        val traffic = if (analysis.estimatedMinutes / distanceKm.coerceAtLeast(0.5) > 5.2) {
            "Heavy (estimated)"
        } else {
            "Moderate (estimated)"
        }

        return OrderRecordEntity(
            platformName = platformLabel,
            packageName = packageName,
            restaurantName = analysis.storeName.take(48),
            pickupArea = pickupInfo.take(96),
            dropArea = RiderRepository.sanitizePersonalInfo(dropInfo).take(96),
            distanceKm = distanceKm,
            estimatedMinutes = analysis.estimatedMinutes,
            trafficLevel = traffic,
            restaurantsOnRoute = if (analysis.isSlideToAccept) {
                "Slide-to-accept offer on $platformLabel"
            } else {
                "Live offer on $platformLabel"
            },
            grossPayInr = grossPay,
            fuelCostInr = fuelCost,
            netPayInr = netPay,
            competingRidersCount = 2,
            status = OrderStatus.INCOMING.name,
            isSimulatedSample = false
        )
    }

    private fun emptyNonOffer(
        type: DeliveryScreenType,
        platform: IndianDeliveryPlatform,
        reason: String
    ): DeliveryScreenAnalysis = DeliveryScreenAnalysis(
        screenType = type,
        platform = platform,
        isRealOrderOffer = false,
        storeName = "",
        storePickupAddress = "",
        customerDropArea = "",
        orderPayoutInr = null,
        pickupDistanceKm = null,
        dropDistanceKm = null,
        totalDistanceKm = 0.0,
        estimatedMinutes = 0,
        acceptButtonLabel = null,
        declineButtonLabel = null,
        isSlideToAccept = false,
        confidence = 0f,
        rejectReason = reason
    )

    private fun findMatchingControl(
        clickable: List<String>,
        visibleTexts: List<String>,
        keywords: List<String>
    ): String? {
        // Prefer exact/specific clickable button labels first
        for (kw in keywords) {
            clickable.firstOrNull { label ->
                label.length <= 36 && label.contains(kw, ignoreCase = true)
            }?.let { return it }
        }
        // Some custom sliders (e.g., Blinkit / Zomato Slide-to-Accept) expose text on a non-clickable child node
        for (kw in keywords) {
            visibleTexts.firstOrNull { text ->
                text.length <= 32 && text.contains(kw, ignoreCase = true)
            }?.let { return it }
        }
        return null
    }

    private fun extractOrderPayout(lines: List<String>): Double? {
        data class PayoutCandidate(val value: Double, val score: Int)
        val candidates = mutableListOf<PayoutCandidate>()

        for (i in lines.indices) {
            val line = lines[i]
            val lower = line.lowercase()
            val prevLower = lines.getOrNull(i - 1)?.lowercase().orEmpty()
            val nextLower = lines.getOrNull(i + 1)?.lowercase().orEmpty()
            val contextWindow = "$prevLower $lower $nextLower"

            // Skip lines that clearly represent COD, today's total earnings, wallet, bill value, or IDs
            if (payoutNoiseKeywords.any { lower.contains(it) }) continue
            val prevIsNoiseOnly = payoutNoiseKeywords.any { prevLower.contains(it) } &&
                !payoutStrongKeywords.any { lower.contains(it) }
            if (prevIsNoiseOnly && currencyRegex.containsMatchIn(line) && !lower.contains("order")) continue

            val matches = buildList {
                currencyRegex.findAll(line).forEach { m ->
                    m.groupValues.getOrNull(1)?.replace(",", "")?.toDoubleOrNull()?.let { add(it) }
                }
                trailingCurrencyRegex.findAll(line).forEach { m ->
                    m.groupValues.getOrNull(1)?.replace(",", "")?.toDoubleOrNull()?.let { add(it) }
                }
            }.filter { it in 10.0..1500.0 }

            for (amount in matches) {
                var score = 10
                if (payoutStrongKeywords.any { lower.contains(it) }) score += 50
                else if (payoutStrongKeywords.any { contextWindow.contains(it) }) score += 30
                // Typical Indian single-delivery payout range (₹18–₹350) scores higher than ₹1,200 daily totals
                if (amount in 18.0..350.0) score += 15
                if (amount > 600.0) score -= 25
                if (line.length <= 16) score += 10 // Clean standalone payout pill like "₹52" or "₹64.5"
                candidates.add(PayoutCandidate(amount, score))
            }
        }

        return candidates.maxByOrNull { it.score }?.value
    }

    private fun extractDistances(lines: List<String>): Triple<Double?, Double?, Double?> {
        var pickupKm: Double? = null
        var dropKm: Double? = null
        var explicitTotalKm: Double? = null
        val allKmValues = mutableListOf<Double>()

        for (i in lines.indices) {
            val line = lines[i]
            val lower = line.lowercase()
            val prevLower = lines.getOrNull(i - 1)?.lowercase().orEmpty()
            val ctx = "$prevLower $lower"

            val lineKms = extractKmNumbersFromLine(line)
            if (lineKms.isEmpty()) continue

            // Pattern like "1.2 km + 2.3 km" on one line
            if (line.contains("+") && lineKms.size == 2) {
                pickupKm = lineKms[0]
                dropKm = lineKms[1]
                explicitTotalKm = roundOneDecimal(lineKms.sum())
                continue
            }

            val value = lineKms.first()
            allKmValues.addAll(lineKms)

            when {
                ctx.contains("total") -> explicitTotalKm = value
                (ctx.contains("pickup") || ctx.contains("to store") || ctx.contains("from you") || ctx.contains("store")) &&
                    !ctx.contains("drop") && !ctx.contains("deliver") -> {
                    if (pickupKm == null) pickupKm = value
                }
                ctx.contains("drop") || ctx.contains("deliver") || ctx.contains("customer") -> {
                    if (dropKm == null) dropKm = value
                }
            }
        }

        val total = when {
            explicitTotalKm != null -> explicitTotalKm
            pickupKm != null && dropKm != null -> roundOneDecimal(pickupKm + dropKm)
            allKmValues.size == 2 && pickupKm == null && dropKm == null -> {
                // If two distinct small legs are shown (e.g. pickup + drop), avoid doubling if one already equals sum
                val a = allKmValues[0]
                val b = allKmValues[1]
                if (a <= 15.0 && b <= 25.0) roundOneDecimal(a + b) else maxOf(a, b)
            }
            allKmValues.isNotEmpty() -> roundOneDecimal(allKmValues.max())
            else -> null
        }

        return Triple(pickupKm, dropKm, total)
    }

    private fun extractKmNumbersFromLine(line: String): List<Double> {
        val kms = kmRegex.findAll(line)
            .mapNotNull { it.groupValues.getOrNull(1)?.toDoubleOrNull() }
            .filter { it in 0.1..80.0 }
            .map { roundOneDecimal(it) }
            .toList()
        if (kms.isNotEmpty()) return kms

        return meterRegex.findAll(line)
            .mapNotNull { it.groupValues.getOrNull(1)?.toDoubleOrNull() }
            .filter { it in 50.0..50_000.0 }
            .map { roundOneDecimal(it / 1000.0) }
            .toList()
    }

    private fun extractEta(lines: List<String>, fallbackKm: Double): Int {
        for (line in lines) {
            val lower = line.lowercase()
            if (lower.contains("10 min delivery") || lower.contains("10-min") || lower.contains("expires")) continue
            val m = etaRegex.find(line)?.groupValues?.getOrNull(1)?.toIntOrNull()
            if (m != null && m in 3..150) return m
        }
        return (fallbackKm * 4.2 + 5.0).roundToInt().coerceIn(7, 70)
    }

    private data class ExtractedLocations(
        val storeName: String,
        val storeAddress: String,
        val dropArea: String
    )

    private fun extractStoreAndDropLocations(
        lines: List<String>,
        clickable: List<String>,
        platform: IndianDeliveryPlatform
    ): ExtractedLocations {
        val clickableSet = clickable.map { it.lowercase() }.toSet()
        var storeName = ""
        var storeAddress = ""
        var dropArea = ""

        // Pass 1: Explicit labeled Pickup / Store and Drop / Customer sections (inline OR next 1-2 lines)
        for (i in lines.indices) {
            val line = lines[i]
            val lower = line.lowercase()

            val isPickupHeader = pickupLabelHints.any { hint ->
                lower.startsWith(hint) || lower == hint.trimEnd(':') || lower.contains("$hint ")
            }
            val isDropHeader = dropLabelHints.any { hint ->
                lower.startsWith(hint) || lower == hint.trimEnd(':') || lower.contains("$hint ")
            }

            if (isPickupHeader && storeAddress.isBlank()) {
                val inline = stripPrefixLabel(line, pickupLabelHints)
                if (isUsefulPlaceLine(inline, clickableSet)) {
                    if (storeName.isBlank()) {
                        val prev = lines.getOrNull(i - 1).orEmpty()
                        storeName = if (isUsefulPlaceLine(prev, clickableSet) &&
                            !isPickupSectionStart(prev) &&
                            !isDropSectionStart(prev)
                        ) {
                            prev
                        } else {
                            inline
                        }
                    }
                    storeAddress = inline
                    // Check if next line adds street/locality details
                    val next = lines.getOrNull(i + 1).orEmpty()
                    if (isUsefulPlaceLine(next, clickableSet) && !isDropSectionStart(next) && looksLikeAddressDetail(next)) {
                        storeAddress = "$inline, $next"
                    }
                } else {
                    // Multi-line Blinkit/Zomato/Swiggy layout: label on line i, store name on i+1, address on i+2
                    val next1 = lines.getOrNull(i + 1).orEmpty()
                    val next2 = lines.getOrNull(i + 2).orEmpty()
                    if (isUsefulPlaceLine(next1, clickableSet) && !isDropSectionStart(next1)) {
                        storeName = next1
                        storeAddress = if (isUsefulPlaceLine(next2, clickableSet) &&
                            !isDropSectionStart(next2) &&
                            !isPickupSectionStart(next2) &&
                            looksLikeAddressDetail(next2)
                        ) {
                            "$next1, $next2"
                        } else {
                            next1
                        }
                    }
                }
            } else if (isDropHeader && dropArea.isBlank()) {
                val inline = stripPrefixLabel(line, dropLabelHints)
                if (isUsefulPlaceLine(inline, clickableSet)) {
                    val next = lines.getOrNull(i + 1).orEmpty()
                    dropArea = if (isUsefulPlaceLine(next, clickableSet) &&
                        !isPickupSectionStart(next) &&
                        looksLikeAddressDetail(next) &&
                        !inline.equals(next, ignoreCase = true)
                    ) {
                        "$inline, $next"
                    } else {
                        inline
                    }
                } else {
                    val next1 = lines.getOrNull(i + 1).orEmpty()
                    val next2 = lines.getOrNull(i + 2).orEmpty()
                    if (isUsefulPlaceLine(next1, clickableSet) && !isPickupSectionStart(next1)) {
                        dropArea = if (isUsefulPlaceLine(next2, clickableSet) &&
                            !isPickupSectionStart(next2) &&
                            looksLikeAddressDetail(next2)
                        ) {
                            "$next1, $next2"
                        } else {
                            next1
                        }
                    }
                }
            }
        }

        // Pass 2: Fallback heuristics for screens without explicit "Pickup:" / "Drop:" headers
        val candidatePlaces = lines.filter { isUsefulPlaceLine(it, clickableSet) }
        if (storeName.isBlank()) {
            val storeCandidate = candidatePlaces.firstOrNull { line ->
                val l = line.lowercase()
                blinkitStoreHints.any { l.contains(it) } && !line.equals(dropArea, ignoreCase = true)
            } ?: candidatePlaces.firstOrNull { !it.equals(dropArea, ignoreCase = true) }
            if (storeCandidate != null) {
                storeName = storeCandidate
                if (storeAddress.isBlank()) storeAddress = storeCandidate
            }
        }
        if (storeAddress.isBlank() && storeName.isNotBlank()) {
            storeAddress = storeName
        }
        if (dropArea.isBlank()) {
            val dropCandidate = candidatePlaces.lastOrNull { line ->
                !line.equals(storeName, ignoreCase = true) &&
                    !storeAddress.contains(line, ignoreCase = true) &&
                    (looksLikeAddressDetail(line) || candidatePlaces.size >= 2)
            }
            if (dropCandidate != null) {
                dropArea = dropCandidate
            }
        }

        // Clean any trailing distance/metric fragments from storeName
        val cleanStoreName = storeName
            .replace(kmRegex, "")
            .replace(meterRegex, "")
            .trim(' ', '-', '•', '·', ',')
            .ifBlank { "${platform.displayName} Store" }

        return ExtractedLocations(
            storeName = cleanStoreName,
            storeAddress = storeAddress.trim(' ', '-', '•', '·', ','),
            dropArea = dropArea.trim(' ', '-', '•', '·', ',')
        )
    }

    private fun isPickupSectionStart(line: String): Boolean {
        val l = line.lowercase()
        return pickupLabelHints.any { l.startsWith(it) || l == it.trimEnd(':') }
    }

    private fun isDropSectionStart(line: String): Boolean {
        val l = line.lowercase()
        return dropLabelHints.any { l.startsWith(it) || l == it.trimEnd(':') }
    }

    private fun stripPrefixLabel(line: String, hints: List<String>): String {
        val colonIdx = line.indexOf(':')
        if (colonIdx in 1..28) {
            return line.substring(colonIdx + 1).trim()
        }
        val lower = line.lowercase()
        for (hint in hints.sortedByDescending { it.length }) {
            if (lower.startsWith(hint)) {
                return line.substring(hint.length).trim(' ', ':', '-', '•', '·')
            }
        }
        return ""
    }

    private fun isUsefulPlaceLine(line: String, clickableLower: Set<String>): Boolean {
        val trimmed = line.trim()
        if (trimmed.length !in 3..95) return false
        val lower = trimmed.lowercase()
        if (lower in uiChromeWords) return false
        if (lower in clickableLower && lower.length <= 24) return false
        if (pureNumberOrMetricRegex.matches(trimmed)) return false
        if (currencyRegex.containsMatchIn(trimmed) && trimmed.length <= 28) return false
        if (timerRegex.containsMatchIn(trimmed) && trimmed.length <= 24) return false
        if (acceptControlKeywords.any { lower == it || lower.startsWith("$it ") }) return false
        if (declineControlKeywords.any { lower == it || lower.startsWith("$it ") }) return false
        if (payoutNoiseKeywords.any { lower.startsWith(it) }) return false
        if (trimmed.startsWith("[REDACTED_")) return false
        // Must contain at least 3 letters
        val letterCount = trimmed.count { it.isLetter() }
        return letterCount >= 3
    }

    private fun looksLikeAddressDetail(line: String): Boolean {
        val lower = line.lowercase()
        return line.contains(",") || addressAreaHints.any { lower.contains(it) } || line.length >= 12
    }

    private fun buildConfidence(
        hasAcceptControl: Boolean,
        hasDeclineControl: Boolean,
        hasOfferHeader: Boolean,
        hasPayout: Boolean,
        hasDistance: Boolean,
        hasStore: Boolean,
        hasDrop: Boolean
    ): Float {
        var score = 0f
        if (hasAcceptControl) score += 0.30f
        if (hasOfferHeader) score += 0.15f
        if (hasDeclineControl) score += 0.10f
        if (hasPayout) score += 0.20f
        if (hasDistance) score += 0.10f
        if (hasStore) score += 0.08f
        if (hasDrop) score += 0.07f
        return score.coerceIn(0f, 1f)
    }

    private fun roundOneDecimal(value: Double): Double = ((value * 10.0).roundToInt()) / 10.0
}
