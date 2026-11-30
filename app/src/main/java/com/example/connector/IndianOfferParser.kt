package com.example.connector

import com.example.connector.adapters.RawScreenSnapshot
import com.example.core.VehicleEconomics
import com.example.data.OrderRecordEntity
import com.example.data.OrderStatus
import com.example.data.RiderProfileEntity
import com.example.data.RiderRepository
import kotlin.math.roundToInt

enum class IndianDeliveryPlatform(
    val displayName: String,
    val knownPackages: Set<String>,
    val keywords: List<String>
) {
    BLINKIT(
        displayName = "Blinkit",
        knownPackages = setOf(
            "com.grofers.rider",
            "com.blinkit.rider",
            "com.blinkit.delivery",
            "com.blinkit.partner",
            "com.grofers.riderapp",
            "com.grofers.partner"
        ),
        keywords = listOf("blinkit", "grofers")
    ),
    LOADSHARE(
        displayName = "LoadShare",
        knownPackages = setOf("com.loadshare.deliveryapp", "com.loadshare.rider"),
        keywords = listOf("loadshare", "load share")
    ),
    ZOMATO(
        displayName = "Zomato",
        knownPackages = setOf("com.zomato.delivery", "com.application.zomato.delivery", "com.zomato.rider"),
        keywords = listOf("zomato")
    ),
    SWIGGY(
        displayName = "Swiggy",
        knownPackages = setOf("in.swiggy.deliveryapp", "in.swiggy.partner", "in.swiggy.instamart.delivery"),
        keywords = listOf("swiggy", "instamart")
    ),
    ZEPTO(
        displayName = "Zepto",
        knownPackages = setOf("com.zepto.rider", "com.zeptoconsumerapp.rider", "com.zeptonow.rider", "com.zepto.delivery"),
        keywords = listOf("zepto")
    ),
    SWISH(
        displayName = "Swish",
        knownPackages = setOf("com.swish.rider", "in.swish.delivery", "com.swish.delivery"),
        keywords = listOf("swish")
    ),
    PORTER(
        displayName = "Porter",
        knownPackages = setOf("com.theporter.android.driverapp", "in.porter.driver"),
        keywords = listOf("porter")
    ),
    RAPIDO(
        displayName = "Rapido",
        knownPackages = setOf("com.rapido.rider", "com.rapido.captain"),
        keywords = listOf("rapido", "captain")
    ),
    OLA(
        displayName = "Ola",
        knownPackages = setOf("com.olacabs.oladriver", "com.ola.partner"),
        keywords = listOf("oladriver", "olacabs")
    ),
    UBER(
        displayName = "Uber",
        knownPackages = setOf("com.ubercab.driver"),
        keywords = listOf("ubercab", "uber driver")
    ),
    DELIVEROO(
        displayName = "Deliveroo",
        knownPackages = setOf("com.deliveroo.driverapp"),
        keywords = listOf("deliveroo")
    ),
    CHOICE(
        displayName = "Choice",
        knownPackages = setOf("com.choice.delivery", "com.choice.rider"),
        keywords = listOf("choice")
    ),
    OTHER(
        displayName = "Delivery Partner",
        knownPackages = emptySet(),
        keywords = emptyList()
    );

    companion object {
        fun detect(packageName: String, combinedText: String = ""): IndianDeliveryPlatform {
            val pkg = packageName.trim().lowercase()
            entries.firstOrNull { pkg in it.knownPackages }?.let { return it }
            val text = "$pkg ${combinedText.lowercase()}"
            return entries.firstOrNull { platform ->
                platform.keywords.any { kw -> text.contains(kw) }
            } ?: OTHER
        }
    }
}

data class ParsedIndianOffer(
    val platform: IndianDeliveryPlatform,
    val packageName: String,
    val grossPayInr: Double,
    val distanceKm: Double,
    val estimatedMinutes: Int,
    val restaurantOrStore: String,
    val pickupArea: String,
    val dropArea: String,
    val acceptButtonLabel: String? = null,
    val isSlideToAccept: Boolean = false
)

/**
 * Parses live Indian delivery offer text from notifications or accessibility snapshots
 * across Blinkit, LoadShare, Zomato, Swiggy, Zepto, Swish, Porter, Rapido, Ola, Uber,
 * Deliveroo, and Choice.
 *
 * Delegates classification and field extraction to [DeliveryScreenIntelligence] so
 * Home/Earnings/Wallet/Cash-in-hand numbers are never misread as incoming orders.
 */
object IndianOfferParser {

    private val currencyRegex = Regex("""(?:₹|rs\.?|inr)\s*([0-9]+(?:\.[0-9]{1,2})?)""", RegexOption.IGNORE_CASE)
    private val trailingCurrencyRegex = Regex("""([0-9]+(?:\.[0-9]{1,2})?)\s*(?:₹|rs\.?|inr|rupees?)""", RegexOption.IGNORE_CASE)
    private val kmRegex = Regex("""([0-9]+(?:\.[0-9]{1,2})?)\s*(?:km|kms|kilometer|kilometres?)\b""", RegexOption.IGNORE_CASE)
    private val meterRegex = Regex("""([0-9]{2,5})\s*(?:m|mtr|mtrs|meter|meters|metres)\b""", RegexOption.IGNORE_CASE)
    private val etaRegex = Regex("""([0-9]{1,3})\s*(?:min|mins|minute|minutes)\b""", RegexOption.IGNORE_CASE)

    fun isLikelyOffer(packageName: String, title: String, body: String): Boolean {
        val snapshot = RawScreenSnapshot(
            packageName = packageName,
            screenClassName = "Notification",
            visibleTexts = listOf(title, body).filter { it.isNotBlank() },
            clickableLabels = emptyList()
        )
        return DeliveryScreenIntelligence.analyzeScreen(snapshot).isRealOrderOffer
    }

    fun extractPayoutInr(text: String): Double? {
        val primary = currencyRegex.find(text)?.groupValues?.getOrNull(1)?.toDoubleOrNull()
        val secondary = trailingCurrencyRegex.find(text)?.groupValues?.getOrNull(1)?.toDoubleOrNull()
        val value = primary ?: secondary ?: return null
        return value.takeIf { it in 5.0..5000.0 }
    }

    fun extractDistanceKm(text: String): Double? {
        val kmValues = kmRegex.findAll(text)
            .mapNotNull { it.groupValues.getOrNull(1)?.toDoubleOrNull() }
            .filter { it in 0.1..120.0 }
            .toList()
        if (kmValues.isNotEmpty()) {
            val hasPlus = text.contains("+") && kmValues.size == 2
            val total = if (hasPlus) kmValues.sum() else kmValues.max()
            return ((total * 10.0).roundToInt()) / 10.0
        }

        val meters = meterRegex.findAll(text)
            .mapNotNull { it.groupValues.getOrNull(1)?.toDoubleOrNull() }
            .filter { it in 50.0..50_000.0 }
            .maxOrNull() ?: return null
        return (((meters / 1000.0) * 10.0).roundToInt()) / 10.0
    }

    fun extractEtaMinutes(text: String, fallbackDistanceKm: Double): Int {
        val parsed = etaRegex.find(text)?.groupValues?.getOrNull(1)?.toIntOrNull()
        if (parsed != null && parsed in 2..180) return parsed
        return (fallbackDistanceKm * 4.0 + 4.0).roundToInt().coerceIn(6, 75)
    }

    fun parseOffer(
        packageName: String,
        title: String,
        lines: List<String>,
        clickableLabels: List<String> = emptyList(),
        isNotification: Boolean = true
    ): ParsedIndianOffer? {
        val visible = (listOf(title) + lines).filter { it.isNotBlank() }
        val snapshot = RawScreenSnapshot(
            packageName = packageName,
            screenClassName = if (isNotification) "Notification" else "Screen",
            visibleTexts = visible,
            clickableLabels = clickableLabels
        )
        val analysis = DeliveryScreenIntelligence.analyzeScreen(snapshot)
        if (!analysis.isRealOrderOffer) return null
        val payout = analysis.orderPayoutInr ?: return null

        return ParsedIndianOffer(
            platform = analysis.platform,
            packageName = packageName,
            grossPayInr = payout,
            distanceKm = analysis.totalDistanceKm,
            estimatedMinutes = analysis.estimatedMinutes,
            restaurantOrStore = analysis.storeName.take(48),
            pickupArea = analysis.storePickupAddress.take(96),
            dropArea = analysis.customerDropArea.take(96),
            acceptButtonLabel = analysis.acceptButtonLabel,
            isSlideToAccept = analysis.isSlideToAccept
        )
    }

    fun toOrderRecord(
        offer: ParsedIndianOffer,
        profile: RiderProfileEntity,
        fallbackAppLabel: String? = null
    ): OrderRecordEntity {
        val fuelCost = VehicleEconomics.calculateFuelCostInr(
            distanceKm = offer.distanceKm,
            mileageKmPerUnit = profile.mileageKmPerUnit,
            fuelPricePerUnit = profile.fuelPricePerUnit
        )
        val netPay = VehicleEconomics.calculateNetPayInr(
            grossPayInr = offer.grossPayInr,
            distanceKm = offer.distanceKm,
            mileageKmPerUnit = profile.mileageKmPerUnit,
            fuelPricePerUnit = profile.fuelPricePerUnit
        )
        val platformLabel = if (offer.platform == IndianDeliveryPlatform.OTHER && !fallbackAppLabel.isNullOrBlank()) {
            fallbackAppLabel
        } else {
            offer.platform.displayName
        }

        return OrderRecordEntity(
            platformName = platformLabel,
            packageName = offer.packageName,
            restaurantName = offer.restaurantOrStore,
            pickupArea = offer.pickupArea,
            dropArea = RiderRepository.sanitizePersonalInfo(offer.dropArea),
            distanceKm = offer.distanceKm,
            estimatedMinutes = offer.estimatedMinutes,
            trafficLevel = "Moderate (estimated)",
            restaurantsOnRoute = "Captured live via $platformLabel",
            grossPayInr = offer.grossPayInr,
            fuelCostInr = fuelCost,
            netPayInr = netPay,
            competingRidersCount = 2,
            status = OrderStatus.INCOMING.name,
            isSimulatedSample = false
        )
    }
}
