package com.example.connector

import com.example.connector.adapters.RawScreenSnapshot
import com.example.data.RiderRepository

enum class DeliverySubScreen(val humanTitle: String) {
    HOME_OFFLINE("Home (Offline)"),
    HOME_ONLINE_SEARCHING("Home (Online — Searching for Orders)"),
    INCOMING_ORDER_OFFER("Incoming Order Offer"),
    ACTIVE_PICKUP("Active Pickup — Heading to Store"),
    ACTIVE_DROP("Active Delivery — Heading to Customer"),
    EARNINGS_AND_WALLET("Earnings, Wallet & Cash-in-Hand"),
    GIGS_AND_SLOTS("Gigs & Shift Slots"),
    NEARBY_STORES_HOTSPOTS("Nearby Stores & High-Demand Zones"),
    CUSTOMER_CHAT("Customer / Support Chat"),
    PROFILE_OR_SETTINGS("Profile & App Settings"),
    UNKNOWN("Delivery App Screen")
}

data class NearbyStoreHint(
    val name: String,
    val area: String = "",
    val distanceKm: Double? = null,
    val demandBadge: String = ""
) {
    fun toSpokenPhrase(): String = buildString {
        append(name)
        if (area.isNotBlank() && !name.contains(area, ignoreCase = true)) {
            append(", ").append(area)
        }
        if (distanceKm != null) {
            append(" (${String.format("%.1f", distanceKm)} km away)")
        }
        if (demandBadge.isNotBlank()) {
            append(" — ").append(demandBadge)
        }
    }
}

/**
 * Rich, real-time understanding of whichever screen is currently open in Blinkit, Zomato,
 * Swiggy, Zepto, Rapido, Porter, LoadShare, Ola, or Uber.
 * Powers natural voice questions like:
 * - "Which screen is this?"
 * - "Which store is near?"
 * - "Tell me about this order"
 * - "Go online" / "Go offline"
 */
data class LiveDeliveryScreenContext(
    val packageName: String,
    val appLabel: String,
    val platform: IndianDeliveryPlatform,
    val screenClassName: String,
    val subScreen: DeliverySubScreen,
    val offerAnalysis: DeliveryScreenAnalysis,
    val isOnlineStatus: Boolean?,
    val goOnlineButtonLabel: String?,
    val goOfflineButtonLabel: String?,
    val isOnlineToggleSlide: Boolean,
    val nearbyStores: List<NearbyStoreHint>,
    val visibleTexts: List<String>,
    val clickableLabels: List<String>,
    val detectedCodAmountInr: Double? = null,
    val detectedItemCount: Int = 0,
    val humanScreenSummary: String,
    val capturedAtMs: Long = System.currentTimeMillis()
)

object LiveScreenInspector {

    private val goOnlineButtonKeywords = listOf(
        "slide to go online", "swipe to go online", "slide to start", "swipe to start",
        "go online", "start duty", "start shift", "start gig", "resume duty",
        "turn online", "switch online", "login to start", "online"
    )

    private val goOfflineButtonKeywords = listOf(
        "slide to go offline", "swipe to go offline", "go offline", "end shift",
        "stop duty", "end duty", "take a break", "pause orders", "offline"
    )

    private val offlineStateSignals = listOf(
        "you are offline", "you're offline", "currently offline", "offline mode",
        "go online to receive", "go online to get orders", "go online to start",
        "slide to go online", "swipe to go online", "start your shift", "duty is off",
        "not receiving orders", "shift not started"
    )

    private val onlineStateSignals = listOf(
        "you are online", "you're online", "currently online", "searching for orders",
        "looking for orders", "waiting for orders", "finding orders", "ready for orders",
        "on duty", "duty is on", "go offline", "receiving orders", "stay online"
    )

    private val earningsSignals = listOf(
        "today's earning", "todays earning", "today earning", "weekly earning", "my earnings",
        "payout history", "payout summary", "cash in hand", "floating cash", "deposit cash",
        "wallet balance", "pocket balance", "my pocket", "rate card", "incentive"
    )

    private val gigsSlotsSignals = listOf(
        "book gig", "book slot", "my gigs", "my shifts", "available gigs", "upcoming shifts",
        "slot booking", "shift timings", "minimum guarantee", "login target"
    )

    private val nearbyStoreSignals = listOf(
        "blinkit store", "dark store", "darkstore", "blinkit hub", "zepto hub", "instamart",
        "store near", "nearby store", "nearest store", "high demand", "busy zone", "hot zone",
        "hotspot", "surge zone", "demand zone", "hub ", "fc ", "fc-", "store -", "store:"
    )

    private val chatSignals = listOf(
        "type a message", "send message", "chat with customer", "chat with support",
        "live support", "help chat", "customer chat"
    )

    private val profileSignals = listOf(
        "my profile", "account settings", "vehicle details", "bank details",
        "documents", "id card", "refer & earn", "app settings", "help center"
    )

    private val kmRegex = Regex("""([0-9]+(?:\.[0-9]{1,2})?)\s*(?:km|kms)\b""", RegexOption.IGNORE_CASE)
    private val meterRegex = Regex("""([0-9]{2,5})\s*(?:m|mtr|meters?)\b""", RegexOption.IGNORE_CASE)
    private val codRegex = Regex(
        """(?:cod|cash\s*to\s*collect|collect\s*cash|cash\s*on\s*delivery)[^₹0-9]{0,12}(?:₹|rs\.?|inr)?\s*([0-9]{1,4}(?:,[0-9]{2,3})*)""",
        RegexOption.IGNORE_CASE
    )
    private val itemCountRegex = Regex("""\b([0-9]{1,2})\s*(?:items?|bags?|products?|units?)\b""", RegexOption.IGNORE_CASE)

    fun inspect(
        snapshot: RawScreenSnapshot,
        appLabel: String? = null
    ): LiveDeliveryScreenContext {
        val safeTexts = snapshot.visibleTexts
            .map { RiderRepository.sanitizePersonalInfo(it).replace(Regex("\\s+"), " ").trim() }
            .filter { it.isNotBlank() }
        val safeButtons = snapshot.clickableLabels
            .map { RiderRepository.sanitizePersonalInfo(it).replace(Regex("\\s+"), " ").trim() }
            .filter { it.isNotBlank() }

        val offerAnalysis = DeliveryScreenIntelligence.analyzeScreen(snapshot)
        val platform = offerAnalysis.platform
        val resolvedAppLabel = appLabel?.takeIf { it.isNotBlank() } ?: platform.displayName
        val combinedLower = (safeTexts + safeButtons).joinToString(" | ").lowercase()

        val goOnlineBtn = findControl(safeButtons, safeTexts, goOnlineButtonKeywords, excludeWord = "offline")
        val goOfflineBtn = findControl(safeButtons, safeTexts, goOfflineButtonKeywords, excludeWord = "online")
        val isOnlineSlide = (goOnlineBtn?.contains("slide", ignoreCase = true) == true) ||
            (goOnlineBtn?.contains("swipe", ignoreCase = true) == true) ||
            combinedLower.contains("slide to go online") ||
            combinedLower.contains("swipe to go online")

        val hasOfflineSignal = offlineStateSignals.any { combinedLower.contains(it) } ||
            (goOnlineBtn != null && !goOnlineBtn.equals("online", ignoreCase = true))
        val hasOnlineSignal = onlineStateSignals.any { combinedLower.contains(it) }

        val isOnlineStatus: Boolean? = when {
            offerAnalysis.isRealOrderOffer ||
                offerAnalysis.screenType == DeliveryScreenType.ACTIVE_PICKUP ||
                offerAnalysis.screenType == DeliveryScreenType.ACTIVE_DROP -> true
            hasOfflineSignal && !combinedLower.contains("you are online") -> false
            hasOnlineSignal -> true
            else -> null
        }

        val nearbyStores = extractNearbyStores(safeTexts, platform)
        val codAmount = codRegex.find(combinedLower)?.groupValues?.getOrNull(1)
            ?.replace(",", "")?.toDoubleOrNull()
        val itemCount = itemCountRegex.find(combinedLower)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0

        val subScreen = classifySubScreen(
            offerAnalysis = offerAnalysis,
            combinedLower = combinedLower,
            isOnlineStatus = isOnlineStatus,
            nearbyStores = nearbyStores
        )

        val summary = buildHumanScreenSummary(
            appLabel = resolvedAppLabel,
            subScreen = subScreen,
            offerAnalysis = offerAnalysis,
            isOnlineStatus = isOnlineStatus,
            goOnlineBtn = goOnlineBtn,
            nearbyStores = nearbyStores,
            visibleTexts = safeTexts
        )

        return LiveDeliveryScreenContext(
            packageName = snapshot.packageName,
            appLabel = resolvedAppLabel,
            platform = platform,
            screenClassName = snapshot.screenClassName,
            subScreen = subScreen,
            offerAnalysis = offerAnalysis,
            isOnlineStatus = isOnlineStatus,
            goOnlineButtonLabel = goOnlineBtn,
            goOfflineButtonLabel = goOfflineBtn,
            isOnlineToggleSlide = isOnlineSlide,
            nearbyStores = nearbyStores,
            visibleTexts = safeTexts.take(36),
            clickableLabels = safeButtons.take(24),
            detectedCodAmountInr = codAmount,
            detectedItemCount = itemCount,
            humanScreenSummary = summary
        )
    }

    private fun classifySubScreen(
        offerAnalysis: DeliveryScreenAnalysis,
        combinedLower: String,
        isOnlineStatus: Boolean?,
        nearbyStores: List<NearbyStoreHint>
    ): DeliverySubScreen {
        if (offerAnalysis.isRealOrderOffer) return DeliverySubScreen.INCOMING_ORDER_OFFER
        if (offerAnalysis.screenType == DeliveryScreenType.ACTIVE_PICKUP) return DeliverySubScreen.ACTIVE_PICKUP
        if (offerAnalysis.screenType == DeliveryScreenType.ACTIVE_DROP) return DeliverySubScreen.ACTIVE_DROP
        if (chatSignals.any { combinedLower.contains(it) }) return DeliverySubScreen.CUSTOMER_CHAT
        if (gigsSlotsSignals.count { combinedLower.contains(it) } >= 1) return DeliverySubScreen.GIGS_AND_SLOTS
        if (earningsSignals.count { combinedLower.contains(it) } >= 2 && isOnlineStatus != false) {
            return DeliverySubScreen.EARNINGS_AND_WALLET
        }
        if (isOnlineStatus == false) return DeliverySubScreen.HOME_OFFLINE
        if (isOnlineStatus == true && nearbyStores.isNotEmpty() &&
            (combinedLower.contains("high demand") || combinedLower.contains("nearby store") || combinedLower.contains("dark store"))
        ) {
            return DeliverySubScreen.NEARBY_STORES_HOTSPOTS
        }
        if (isOnlineStatus == true) return DeliverySubScreen.HOME_ONLINE_SEARCHING
        if (nearbyStores.isNotEmpty()) return DeliverySubScreen.NEARBY_STORES_HOTSPOTS
        if (earningsSignals.any { combinedLower.contains(it) }) return DeliverySubScreen.EARNINGS_AND_WALLET
        if (profileSignals.any { combinedLower.contains(it) }) return DeliverySubScreen.PROFILE_OR_SETTINGS
        return DeliverySubScreen.UNKNOWN
    }

    private fun extractNearbyStores(
        lines: List<String>,
        platform: IndianDeliveryPlatform
    ): List<NearbyStoreHint> {
        val results = mutableListOf<NearbyStoreHint>()
        val seenNames = mutableSetOf<String>()

        for (i in lines.indices) {
            val line = lines[i]
            val lower = line.lowercase()
            val matchesStore = nearbyStoreSignals.any { lower.contains(it) }
            if (!matchesStore) continue
            if (lower in setOf("nearby stores", "high demand", "high demand zones", "dark store", "blinkit store")) {
                // Header line — check the next line for the actual store name!
                val next = lines.getOrNull(i + 1).orEmpty().trim()
                if (next.length in 3..72 && seenNames.add(next.lowercase())) {
                    val dist = extractDistanceFromWindow(lines, i + 1)
                    val badge = extractDemandBadge(lines, i + 1)
                    results.add(NearbyStoreHint(name = next, distanceKm = dist, demandBadge = badge))
                }
                continue
            }
            if (line.length in 4..84 && seenNames.add(lower)) {
                val dist = extractDistanceFromWindow(lines, i)
                val badge = extractDemandBadge(lines, i)
                val cleanName = line
                    .replace(kmRegex, "")
                    .replace(meterRegex, "")
                    .replace(Regex("\\b(high demand|very high demand|busy zone|surge)\\b", RegexOption.IGNORE_CASE), "")
                    .trim(' ', '-', '•', '·', ',', '|')
                if (cleanName.length >= 3) {
                    val nextLine = lines.getOrNull(i + 1).orEmpty().trim()
                    val area = if (nextLine.length in 4..64 &&
                        !nextLine.contains("₹") &&
                        (nextLine.contains(",") || nextLine.contains("road", ignoreCase = true) ||
                            nextLine.contains("sector", ignoreCase = true) || nextLine.contains("layout", ignoreCase = true) ||
                            nextLine.contains("block", ignoreCase = true) || nextLine.contains("nagar", ignoreCase = true))
                    ) {
                        nextLine.replace(kmRegex, "").trim(' ', '-', '•', '·', ',')
                    } else {
                        ""
                    }
                    results.add(
                        NearbyStoreHint(
                            name = cleanName,
                            area = area,
                            distanceKm = dist,
                            demandBadge = badge
                        )
                    )
                }
            }
        }
        return results
            .sortedBy { it.distanceKm ?: 99.0 }
            .take(5)
    }

    private fun extractDistanceFromWindow(lines: List<String>, index: Int): Double? {
        val window = listOfNotNull(
            lines.getOrNull(index),
            lines.getOrNull(index + 1),
            lines.getOrNull(index + 2)?.takeIf { !isStoreHeaderOrName(it) }
        ).joinToString(" ")
        kmRegex.find(window)?.groupValues?.getOrNull(1)?.toDoubleOrNull()?.let {
            if (it in 0.05..40.0) return it
        }
        meterRegex.find(window)?.groupValues?.getOrNull(1)?.toDoubleOrNull()?.let { m ->
            if (m in 50.0..25000.0) return m / 1000.0
        }
        return null
    }

    private fun extractDemandBadge(lines: List<String>, index: Int): String {
        val window = listOfNotNull(
            lines.getOrNull(index - 1),
            lines.getOrNull(index),
            lines.getOrNull(index + 1),
            lines.getOrNull(index + 2)?.takeIf { !isStoreHeaderOrName(it) }
        ).joinToString(" ").lowercase()
        return when {
            window.contains("very high demand") -> "Very High Demand"
            window.contains("high demand") -> "High Demand"
            window.contains("surge") -> "Surge Active"
            window.contains("busy") -> "Busy Zone"
            else -> ""
        }
    }

    private fun isStoreHeaderOrName(line: String): Boolean {
        val l = line.lowercase()
        return l.contains("blinkit") || l.contains("dark store") || l.contains("zepto") || l.contains("instamart") || l.contains("hub ")
    }

    private fun findControl(
        clickable: List<String>,
        allTexts: List<String>,
        keywords: List<String>,
        excludeWord: String
    ): String? {
        for (kw in keywords) {
            clickable.firstOrNull { label ->
                val l = label.lowercase()
                l.contains(kw) && !l.contains(excludeWord) && label.length <= 42
            }?.let { return it }
        }
        for (kw in keywords.filter { it.length >= 6 }) {
            allTexts.firstOrNull { label ->
                val l = label.lowercase()
                l.contains(kw) && !l.contains(excludeWord) && label.length <= 42
            }?.let { return it }
        }
        return null
    }

    private fun buildHumanScreenSummary(
        appLabel: String,
        subScreen: DeliverySubScreen,
        offerAnalysis: DeliveryScreenAnalysis,
        isOnlineStatus: Boolean?,
        goOnlineBtn: String?,
        nearbyStores: List<NearbyStoreHint>,
        visibleTexts: List<String>
    ): String {
        return when (subScreen) {
            DeliverySubScreen.INCOMING_ORDER_OFFER -> {
                val pay = offerAnalysis.orderPayoutInr?.toInt()?.let { "₹$it pay, " } ?: ""
                "You have a live $appLabel incoming order from ${offerAnalysis.storeName} (${offerAnalysis.storePickupAddress}) to ${offerAnalysis.customerDropArea}, ${pay}${String.format("%.1f", offerAnalysis.totalDistanceKm)} km. Say Accept or Skip."
            }
            DeliverySubScreen.HOME_OFFLINE -> {
                val btnHint = goOnlineBtn?.let { " I see the $it button — just say Go Online and I'll turn it on for you." }
                    ?: " Say Go Online whenever you're ready to start your shift."
                "You're on the $appLabel Home screen and currently Offline.$btnHint"
            }
            DeliverySubScreen.HOME_ONLINE_SEARCHING -> {
                val storeHint = nearbyStores.firstOrNull()?.let { " Nearest visible hub is ${it.toSpokenPhrase()}." } ?: ""
                "You're Online on $appLabel and searching for new orders.$storeHint"
            }
            DeliverySubScreen.NEARBY_STORES_HOTSPOTS -> {
                val top = nearbyStores.take(2).joinToString(" and ") { it.toSpokenPhrase() }
                if (top.isNotBlank()) {
                    "You're on $appLabel's nearby stores screen. Closest hubs shown are $top."
                } else {
                    "You're on $appLabel's demand zone screen."
                }
            }
            DeliverySubScreen.ACTIVE_PICKUP -> {
                "You're on an active $appLabel pickup screen heading to the store. Say Reached Store or Picked Up when ready."
            }
            DeliverySubScreen.ACTIVE_DROP -> {
                "You're on an active $appLabel customer drop screen. Say Near Customer, Call Customer, or Delivered when done."
            }
            DeliverySubScreen.EARNINGS_AND_WALLET -> {
                val snippet = visibleTexts.firstOrNull { it.contains("₹") }?.let { " Showing $it." } ?: ""
                "You're on the $appLabel Earnings and Wallet screen.$snippet"
            }
            DeliverySubScreen.GIGS_AND_SLOTS -> {
                "You're on the $appLabel Gigs and Shift Booking screen."
            }
            DeliverySubScreen.CUSTOMER_CHAT -> {
                "You're inside the $appLabel Chat screen. Tell me what you want to reply and I'll translate it."
            }
            DeliverySubScreen.PROFILE_OR_SETTINGS -> {
                "You're on the $appLabel Profile and Settings screen."
            }
            DeliverySubScreen.UNKNOWN -> {
                val statusHint = when (isOnlineStatus) {
                    true -> " You appear to be Online."
                    false -> " You appear to be Offline."
                    null -> ""
                }
                val topLines = visibleTexts.take(3).joinToString(", ")
                if (topLines.isNotBlank()) {
                    "You're in $appLabel.$statusHint On screen I see: $topLines."
                } else {
                    "You're currently inside $appLabel.$statusHint"
                }
            }
        }
    }
}
