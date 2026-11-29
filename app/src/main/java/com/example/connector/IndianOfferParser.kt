package com.example.connector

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
    LOADSHARE(
        displayName = "LoadShare",
        knownPackages = setOf("com.loadshare.deliveryapp"),
        keywords = listOf("loadshare", "load share")
    ),
    ZOMATO(
        displayName = "Zomato",
        knownPackages = setOf("com.zomato.delivery", "com.application.zomato.delivery"),
        keywords = listOf("zomato")
    ),
    SWIGGY(
        displayName = "Swiggy",
        knownPackages = setOf("in.swiggy.deliveryapp", "in.swiggy.partner"),
        keywords = listOf("swiggy", "instamart")
    ),
    ZEPTO(
        displayName = "Zepto",
        knownPackages = setOf("com.zepto.rider", "com.zeptoconsumerapp.rider"),
        keywords = listOf("zepto")
    ),
    BLINKIT(
        displayName = "Blinkit",
        knownPackages = setOf("com.grofers.rider", "com.blinkit.rider"),
        keywords = listOf("blinkit", "grofers")
    ),
    PORTER(
        displayName = "Porter",
        knownPackages = setOf("com.theporter.android.driverapp"),
        keywords = listOf("porter")
    ),
    RAPIDO(
        displayName = "Rapido",
        knownPackages = setOf("com.rapido.rider"),
        keywords = listOf("rapido", "captain")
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
    val dropArea: String
)

/**
 * Parses live Indian delivery offer text from notifications or accessibility snapshots
 * across LoadShare (`com.loadshare.deliveryapp`), Zomato, Swiggy, Zepto, Blinkit,
 * Porter, Rapido, Deliveroo, and Choice.
 *
 * Extracts payout (`₹` / `Rs` / `INR`), distance (`km` / `m` / `meters`), ETA (`min`),
 * pickup/drop area labels, strips PII, and computes fuel & net profit.
 */
object IndianOfferParser {

    private val currencyRegex = Regex("""(?:₹|rs\.?|inr)\s*([0-9]+(?:\.[0-9]{1,2})?)""", RegexOption.IGNORE_CASE)
    private val trailingCurrencyRegex = Regex("""([0-9]+(?:\.[0-9]{1,2})?)\s*(?:₹|rs\.?|inr|rupees?)""", RegexOption.IGNORE_CASE)
    private val kmRegex = Regex("""([0-9]+(?:\.[0-9]{1,2})?)\s*(?:km|kms|kilometer|kilometres?)\b""", RegexOption.IGNORE_CASE)
    private val meterRegex = Regex("""([0-9]{2,5})\s*(?:m|mtr|mtrs|meter|meters|metres)\b""", RegexOption.IGNORE_CASE)
    private val etaRegex = Regex("""([0-9]{1,3})\s*(?:min|mins|minute|minutes)\b""", RegexOption.IGNORE_CASE)
    private val offerSignalRegex = Regex(
        """(new\s+order|delivery\s+offer|order\s+request|trip\s+offer|accept|pickup|drop|payout|earning|order\s+#|new\s+trip|new\s+task)""",
        RegexOption.IGNORE_CASE
    )

    fun isLikelyOffer(packageName: String, title: String, body: String): Boolean {
        val combined = "$title $body"
        val hasPayout = extractPayoutInr(combined) != null
        val hasDistance = extractDistanceKm(combined) != null
        val hasSignal = offerSignalRegex.containsMatchIn(combined)
        val knownPlatform = IndianDeliveryPlatform.detect(packageName, combined) != IndianDeliveryPlatform.OTHER
        return (hasPayout && (hasDistance || hasSignal)) || (knownPlatform && hasSignal && (hasPayout || hasDistance))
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
            // If both pickup km and drop km are listed separately (e.g., "1.2 km + 3.4 km"), sum or pick max sensibly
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
        lines: List<String>
    ): ParsedIndianOffer? {
        val sanitizedLines = lines
            .map { RiderRepository.sanitizePersonalInfo(it).trim() }
            .filter { it.isNotBlank() }
        val safeTitle = RiderRepository.sanitizePersonalInfo(title).trim()
        val combined = (listOf(safeTitle) + sanitizedLines).joinToString(" • ")

        if (!isLikelyOffer(packageName, safeTitle, sanitizedLines.joinToString(" "))) return null

        val payout = extractPayoutInr(combined) ?: return null
        val distanceKm = extractDistanceKm(combined) ?: 2.5
        val etaMin = extractEtaMinutes(combined, distanceKm)
        val platform = IndianDeliveryPlatform.detect(packageName, combined)

        val pickupLine = sanitizedLines.firstOrNull {
            it.contains("pickup", ignoreCase = true) ||
                it.contains("from", ignoreCase = true) ||
                it.contains("store", ignoreCase = true) ||
                it.contains("restaurant", ignoreCase = true)
        }?.substringAfter(":", "")?.trim().orEmpty()

        val dropLine = sanitizedLines.firstOrNull {
            it.contains("drop", ignoreCase = true) ||
                it.contains("deliver", ignoreCase = true) ||
                it.contains("to:", ignoreCase = true)
        }?.substringAfter(":", "")?.trim().orEmpty()

        val storeName = sanitizedLines.firstOrNull { line ->
            line.length in 3..48 &&
                !currencyRegex.containsMatchIn(line) &&
                !kmRegex.containsMatchIn(line) &&
                !line.startsWith("pickup", ignoreCase = true) &&
                !line.startsWith("drop", ignoreCase = true) &&
                !line.equals("accept", ignoreCase = true) &&
                !line.equals("decline", ignoreCase = true)
        } ?: safeTitle.ifBlank { "${platform.displayName} Store" }

        return ParsedIndianOffer(
            platform = platform,
            packageName = packageName,
            grossPayInr = payout,
            distanceKm = distanceKm,
            estimatedMinutes = etaMin,
            restaurantOrStore = storeName.take(44),
            pickupArea = pickupLine.ifBlank { storeName.take(36) },
            dropArea = dropLine.ifBlank { "Customer Drop Zone" }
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
            dropArea = offer.dropArea,
            distanceKm = offer.distanceKm,
            estimatedMinutes = offer.estimatedMinutes,
            trafficLevel = "Moderate (estimated)",
            restaurantsOnRoute = "Captured live via ${platformLabel}",
            grossPayInr = offer.grossPayInr,
            fuelCostInr = fuelCost,
            netPayInr = netPay,
            competingRidersCount = 2,
            status = OrderStatus.INCOMING.name,
            isSimulatedSample = false
        )
    }
}
