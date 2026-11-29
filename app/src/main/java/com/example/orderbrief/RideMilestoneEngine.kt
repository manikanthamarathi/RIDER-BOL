package com.example.orderbrief

import com.example.core.InstalledLauncherApp
import com.example.core.RiderAppOption
import com.example.core.RiderAppsCatalog
import com.example.core.RiderLanguage
import com.example.data.OrderRecordEntity
import com.example.data.OrderStatus
import com.example.data.RiderProfileEntity
import com.example.routing.GeoPointData
import com.example.routing.OsrmRouteProvider
import kotlin.math.roundToInt

/**
 * Hands-free customer communication milestones where Rider Bol ALWAYS asks the rider's
 * explicit permission before messaging or calling the customer.
 */
enum class DeliveryMilestoneStage(
    val shortTitle: String,
    val badge: String
) {
    ARRIVED_AT_RESTAURANT("Reached Hotel", "Stage 1 · Pickup"),
    LEAVING_RESTAURANT("Leaving Hotel", "Stage 2 · On The Way"),
    NEAR_CUSTOMER("Near Customer", "Stage 3 · Arriving & Call"),
    CUSTOMER_CALL_HANDOFF("Customer Call", "Call Transfer")
}

data class MilestonePermissionPrompt(
    val stage: DeliveryMilestoneStage,
    val orderId: Long,
    val restaurantName: String,
    val platformName: String,
    val spokenQuestion: String,
    val defaultCustomerMessage: String,
    val offerCallCustomer: Boolean = false,
    val isCallTransfer: Boolean = false
)

data class AvailableDeliveriesBriefing(
    val totalAvailableCount: Int,
    val nearestOrder: OrderRecordEntity?,
    val pickupDistanceFromRiderKm: Double,
    val pickupToDropDistanceKm: Double,
    val trafficLevel: String,
    val competitionAdvice: String,
    val spokenBriefing: String
)

data class ResolvedDeliveryAppTarget(
    val packageName: String,
    val displayName: String,
    val matchedFromInstalled: Boolean
)

/**
 * Core pure-Kotlin intelligence for:
 * 1. Voice-triggered delivery app launching ("open Zomato delivery partner app").
 * 2. Live available deliveries briefing (total count, nearest restaurant, rider->pickup km,
 *    pickup->drop km, road traffic, first-to-accept competition warning).
 * 3. 3-Milestone permission-based customer messaging & call handoff:
 *    - Reached restaurant/hotel -> ask permission to send parcel-pickup message or custom message
 *    - Leaving restaurant/hotel -> ask permission to send leaving + ETA message
 *    - Near customer drop -> ask permission to send near/reached message AND call customer
 *    - Customer wants to speak -> announce call transfer to delivery partner
 */
object RideMilestoneEngine {

    fun buildMilestonePrompt(
        stage: DeliveryMilestoneStage,
        order: OrderRecordEntity,
        language: RiderLanguage
    ): MilestonePermissionPrompt {
        val hotel = order.restaurantName.ifBlank { "the restaurant" }
        val etaMins = order.estimatedMinutes.coerceAtLeast(5)
        return when (stage) {
            DeliveryMilestoneStage.ARRIVED_AT_RESTAURANT -> {
                val defaultMsg = "Hi, I have reached $hotel and am collecting your ${order.platformName} parcel now."
                val question = when (language) {
                    RiderLanguage.KANNADA ->
                        "ನೀವು $hotel ತಲುಪಿದ್ದೀರಿ. ಕಸ್ಟಮರ್‌ಗೆ ಹೋಟೆಲ್ ತಲುಪಿ ಪಾರ್ಸೆಲ್ ತೆಗೆದುಕೊಳ್ಳುತ್ತಿದ್ದೇನೆ ಎಂದು ಮೆಸೇಜ್ ಕಳುಹಿಸಲಾ, ಅಥವಾ ನಿಮ್ಮ ಸ್ವಂತ ಮೆಸೇಜ್ ಹೇಳುತ್ತೀರಾ?"
                    RiderLanguage.HINDI ->
                        "आप $hotel पहुँच गए हैं। क्या मैं कस्टमर को मैसेज भेज दूँ कि मैं होटल पहुँच गया हूँ और पार्सल ले रहा हूँ, या आप कोई कस्टम मैसेज भेजना चाहते हैं?"
                    else ->
                        "You reached $hotel. Can I message the customer that you reached the hotel and are taking their parcel, or would you like to send a custom message?"
                }
                MilestonePermissionPrompt(
                    stage = stage,
                    orderId = order.id,
                    restaurantName = hotel,
                    platformName = order.platformName,
                    spokenQuestion = question,
                    defaultCustomerMessage = defaultMsg,
                    offerCallCustomer = false
                )
            }

            DeliveryMilestoneStage.LEAVING_RESTAURANT -> {
                val defaultMsg = "Hi, I am leaving from $hotel with your ${order.platformName} order and will arrive in about $etaMins minutes."
                val question = when (language) {
                    RiderLanguage.KANNADA ->
                        "$hotel ನಿಂದ ಹೊರಡುತ್ತಿದ್ದೀರಿ. ಕಸ್ಟಮರ್‌ಗೆ ನಾನು ಹೋಟೆಲ್‌ನಿಂದ ಹೊರಟಿದ್ದೇನೆ, ಸುಮಾರು $etaMins ನಿಮಿಷದಲ್ಲಿ ತಲುಪುತ್ತೇನೆ ಎಂದು ಮೆಸೇಜ್ ಕಳುಹಿಸಲಾ?"
                    RiderLanguage.HINDI ->
                        "आप $hotel से निकल रहे हैं। क्या मैं कस्टमर को मैसेज कर दूँ कि मैं होटल से निकल रहा हूँ और लगभग $etaMins मिनट में पहुँच जाऊँगा?"
                    else ->
                        "Leaving $hotel. Can I message the customer that you are leaving from the hotel and will reach in about $etaMins minutes?"
                }
                MilestonePermissionPrompt(
                    stage = stage,
                    orderId = order.id,
                    restaurantName = hotel,
                    platformName = order.platformName,
                    spokenQuestion = question,
                    defaultCustomerMessage = defaultMsg,
                    offerCallCustomer = false
                )
            }

            DeliveryMilestoneStage.NEAR_CUSTOMER -> {
                val defaultMsg = "Hi, I have reached near your delivery location with your ${order.platformName} order. Please be ready to collect it."
                val question = when (language) {
                    RiderLanguage.KANNADA ->
                        "ನೀವು ಕಸ್ಟಮರ್ ಲೊಕೇಶನ್ ಹತ್ತಿರ ಬಂದಿದ್ದೀರಿ. 'ನಾನು ನಿಮ್ಮ ಲೊಕೇಶನ್ ಹತ್ತಿರ ತಲುಪಿದ್ದೇನೆ' ಎಂದು ಮೆಸೇಜ್ ಕಳುಹಿಸಿ, ಕಸ್ಟಮರ್‌ಗೆ ಅಲರ್ಟ್ ಕಾಲ್ ಮಾಡಲಾ?"
                    RiderLanguage.HINDI ->
                        "आप कस्टमर की लोकेशन के पास पहुँच गए हैं। क्या मैं 'मैं आपकी लोकेशन के पास पहुँच गया हूँ' मैसेज भेज दूँ और कस्टमर को ऑर्डर अलर्ट के लिए कॉल करूँ?"
                    else ->
                        "You are near the customer's location. Can I send 'I have reached near your location' to the customer, and can I call them to alert them about their order?"
                }
                MilestonePermissionPrompt(
                    stage = stage,
                    orderId = order.id,
                    restaurantName = hotel,
                    platformName = order.platformName,
                    spokenQuestion = question,
                    defaultCustomerMessage = defaultMsg,
                    offerCallCustomer = true
                )
            }

            DeliveryMilestoneStage.CUSTOMER_CALL_HANDOFF -> {
                val question = when (language) {
                    RiderLanguage.KANNADA ->
                        "ಕಸ್ಟಮರ್ ನಿಮ್ಮೊಂದಿಗೆ ನೇರವಾಗಿ ಮಾತನಾಡಲು ಬಯಸುತ್ತಾರೆ, ಆದ್ದರಿಂದ ಈ ಕಾಲ್ ಅನ್ನು ಈಗ ನಿಮಗೆ ಟ್ರಾನ್ಸ್‌ಫರ್ ಮಾಡುತ್ತಿದ್ದೇನೆ."
                    RiderLanguage.HINDI ->
                        "कस्टमर आपसे सीधे बात करना चाहते हैं, इसलिए मैं यह कॉल अभी आपको ट्रांसफर कर रहा हूँ।"
                    else ->
                        "The customer wants to speak with you directly, so I am transferring the call to you now."
                }
                MilestonePermissionPrompt(
                    stage = stage,
                    orderId = order.id,
                    restaurantName = hotel,
                    platformName = order.platformName,
                    spokenQuestion = question,
                    defaultCustomerMessage = "",
                    offerCallCustomer = true,
                    isCallTransfer = true
                )
            }
        }
    }

    fun buildAvailableDeliveriesBriefing(
        allOrders: List<OrderRecordEntity>,
        riderPosition: GeoPointData,
        language: RiderLanguage
    ): AvailableDeliveriesBriefing {
        val available = allOrders.filter {
            val status = OrderStatus.fromName(it.status)
            status == OrderStatus.INCOMING || status == OrderStatus.ACCEPTED
        }
        if (available.isEmpty()) {
            val emptySpoken = when (language) {
                RiderLanguage.KANNADA ->
                    "ಪ್ರಸ್ತುತ ಯಾವುದೇ ಲೈವ್ ಆರ್ಡರ್‌ಗಳು ಕಾಣುತ್ತಿಲ್ಲ. ನಿಮ್ಮ ಡೆಲಿವರಿ ಆ್ಯಪ್ ತೆರೆಯಿರಿ, ಹೊಸ ಆರ್ಡರ್ ಬಂದ ತಕ್ಷಣ ನಾನು ಹೇಳುತ್ತೇನೆ."
                RiderLanguage.HINDI ->
                    "अभी कोई लाइव डिलीवरी ऑर्डर उपलब्ध नहीं है। अपना डिलीवरी ऐप खोलें, नया ऑर्डर आते ही मैं आपको बता दूँगा।"
                else ->
                    "There are 0 live available orders right now. Open your connected delivery app and I will announce new orders immediately."
            }
            return AvailableDeliveriesBriefing(
                totalAvailableCount = 0,
                nearestOrder = null,
                pickupDistanceFromRiderKm = 0.0,
                pickupToDropDistanceKm = 0.0,
                trafficLevel = "Unknown",
                competitionAdvice = "Open a connected app to listen for live orders.",
                spokenBriefing = emptySpoken
            )
        }

        val withPickupDist = available.map { order ->
            val pickupKm = estimatePickupDistanceKm(order, riderPosition)
            order to pickupKm
        }.sortedWith(compareBy<Pair<OrderRecordEntity, Double>> { it.second }.thenByDescending { it.first.netPayInr })

        val (nearest, pickupKm) = withPickupDist.first()
        val pickupToDropKm = (nearest.distanceKm - pickupKm).coerceAtLeast(
            if (nearest.distanceKm > 0.8) nearest.distanceKm * 0.65 else nearest.distanceKm
        ).let { (it * 10.0).roundToInt() / 10.0 }

        val competitionAdvice = when {
            nearest.competingRidersCount >= 5 ->
                "High rider competition (${nearest.competingRidersCount} riders nearby) — accept fast because whoever accepts first gets this order."
            nearest.competingRidersCount >= 2 ->
                "${nearest.competingRidersCount} competing riders nearby — first rider to tap accept wins it."
            else ->
                "Low competition right now (${nearest.competingRidersCount} nearby) — good chance to lock it in."
        }

        val net = nearest.netPayInr.roundToInt()
        val pKmStr = String.format("%.1f", pickupKm)
        val dKmStr = String.format("%.1f", pickupToDropKm)

        val spoken = when (language) {
            RiderLanguage.KANNADA ->
                "ಒಟ್ಟು ${available.size} ಆರ್ಡರ್‌ಗಳು ಲಭ್ಯವಿವೆ. ಅತ್ಯಂತ ಹತ್ತಿರದ ಆರ್ಡರ್ ${nearest.platformName} ನಲ್ಲಿ ${nearest.restaurantName}. " +
                    "ನಿಮ್ಮ ಸ್ಥಳದಿಂದ ಹೋಟೆಲ್ $pKmStr ಕಿಲೋಮೀಟರ್, ಹೋಟೆಲ್‌ನಿಂದ ಕಸ್ಟಮರ್ $dKmStr ಕಿಲೋಮೀಟರ್, ಟ್ರಾಫಿಕ್ ${nearest.trafficLevel}. " +
                    "ನೆಟ್ ಲಾಭ $net ರೂಪಾಯಿ. ${nearest.competingRidersCount} ರೈಡರ್‌ಗಳು ಹತ್ತಿರದಲ್ಲಿದ್ದಾರೆ, ಮೊದಲು ಒಪ್ಪಿಕೊಂಡವರಿಗೆ ಆರ್ಡರ್ ಸಿಗುತ್ತದೆ. ಬೇರೆ ರೂಟ್ ಬೇಕಾ?"
            RiderLanguage.HINDI ->
                "अभी कुल ${available.size} डिलीवरी ऑर्डर उपलब्ध हैं। सबसे नज़दीकी ऑर्डर ${nearest.platformName} पर ${nearest.restaurantName} से है। " +
                    "आपसे होटल $pKmStr किलोमीटर दूर है, होटल से कस्टमर $dKmStr किलोमीटर है, और ट्रैफिक ${nearest.trafficLevel} है। " +
                    "नेट कमाई $net रुपये है। आसपास ${nearest.competingRidersCount} राइडर कॉम्पिटिशन में हैं, जो पहले एक्सेप्ट करेगा उसी को ऑर्डर मिलेगा।"
            else ->
                "There are ${available.size} available orders right now. Nearest is ${nearest.platformName} at ${nearest.restaurantName}. " +
                    "Pickup is $pKmStr km from you, hotel to drop is $dKmStr km, road traffic is ${nearest.trafficLevel}, net profit ₹$net. " +
                    "$competitionAdvice Ask 'is there any other route' or 'high price low distance' anytime."
        }

        return AvailableDeliveriesBriefing(
            totalAvailableCount = available.size,
            nearestOrder = nearest,
            pickupDistanceFromRiderKm = pickupKm,
            pickupToDropDistanceKm = pickupToDropKm,
            trafficLevel = nearest.trafficLevel,
            competitionAdvice = competitionAdvice,
            spokenBriefing = spoken
        )
    }

    fun estimatePickupDistanceKm(
        order: OrderRecordEntity,
        riderPosition: GeoPointData
    ): Double {
        if (riderPosition.isValid && order.pickupLat != 0.0 && order.pickupLon != 0.0) {
            val straight = OsrmRouteProvider.haversineKm(
                riderPosition,
                GeoPointData(order.pickupLat, order.pickupLon)
            )
            return (((straight * 1.25).coerceIn(0.2, 25.0)) * 10.0).roundToInt() / 10.0
        }
        return (((order.distanceKm * 0.30).coerceIn(0.4, 3.5)) * 10.0).roundToInt() / 10.0
    }

    /**
     * Resolves a spoken app launch request ("open Zomato delivery partner app", "open Swiggy",
     * "launch Blinkit", etc.) against installed apps, custom connected apps, and the built-in catalog.
     */
    fun resolveRequestedDeliveryApp(
        spokenAppQuery: String,
        profile: RiderProfileEntity,
        installedApps: List<InstalledLauncherApp>
    ): ResolvedDeliveryAppTarget? {
        val normalized = spokenAppQuery
            .lowercase()
            .replace("delivery partner", "")
            .replace("delivery app", "")
            .replace("partner app", "")
            .replace("delivery", "")
            .replace("partner", "")
            .replace("app", "")
            .trim()
        if (normalized.length < 2) return null

        val tokens = normalized.split(Regex("\\s+")).filter { it.length >= 2 }

        // 1. Check installed apps first for exact/real package match on this device
        installedApps.firstOrNull { app ->
            val label = app.label.lowercase()
            val pkg = app.packageName.lowercase()
            label.contains(normalized) || pkg.contains(normalized) ||
                tokens.any { tok -> label.contains(tok) || pkg.contains(tok) }
        }?.let { match ->
            return ResolvedDeliveryAppTarget(
                packageName = match.packageName,
                displayName = match.label,
                matchedFromInstalled = true
            )
        }

        // 2. Check custom + built-in catalog apps
        val catalogApps: List<RiderAppOption> =
            com.example.data.RiderRepository.parseCustomApps(profile.customAppsSerialized) +
                RiderAppsCatalog.builtInApps
        catalogApps.firstOrNull { opt ->
            val name = opt.name.lowercase()
            val pkg = opt.packageName.lowercase()
            opt.packageName.isNotBlank() && (
                name.contains(normalized) || pkg.contains(normalized) ||
                    tokens.any { tok -> name.contains(tok) || pkg.contains(tok) }
                )
        }?.let { match ->
            return ResolvedDeliveryAppTarget(
                packageName = match.packageName,
                displayName = match.name,
                matchedFromInstalled = false
            )
        }

        return null
    }
}
