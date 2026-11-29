package com.example.orderbrief

import com.example.core.RiderLanguage
import com.example.data.OrderRecordEntity
import com.example.data.OrderStatus
import com.example.data.RiderProfileEntity
import kotlin.math.roundToInt

/**
 * 7-Stage Hands-Free Ride Flow:
 * 1. Launch delivery app (Zomato / Swiggy / Blinkit / Zepto / LoadShare / Porter / Deliveroo / Choice)
 * 2. Spoken localized profit & fuel-range brief
 * 3. Voice Accept ("Haan") or Decline ("Nahi") via Tier 1 Notification / Tier 2 Accessibility
 * 4. Navigate to Restaurant / Store (two-wheeler Google Maps) + Store arrival message
 * 5. Confirm Pickup (or flag Wrong Fill / Wait Delay)
 * 6. Navigate to Customer Drop + Two-Way Translated Customer Message / Call
 * 7. Mark Delivered & Save to Shift Profit/Loss Ledger
 */
enum class RideStage(
    val stepIndex: Int,
    val shortLabel: String,
    val title: String,
    val primaryActionLabel: String
) {
    LAUNCH_APP(0, "Launch", "Open Delivery App", "Open App"),
    PROFIT_BRIEF(1, "Brief", "Profit & Fuel Brief", "Hear Profit Brief"),
    ACCEPT_DECISION(2, "Decide", "Accept or Decline", "Accept Order"),
    HEAD_TO_PICKUP(3, "To Store", "Head to Pickup", "Navigate Pickup"),
    PICKUP_CONFIRM(4, "Pickup", "Confirm Pickup", "Mark Picked Up"),
    HEAD_TO_DROP(5, "To Drop", "Head to Customer", "Navigate Drop"),
    COMPLETE_AND_SAVE(6, "Save", "Deliver & Save Ledger", "Mark Delivered");

    fun next(): RideStage = entries.getOrElse(stepIndex + 1) { COMPLETE_AND_SAVE }
}

data class RideLifecycleSnapshot(
    val stage: RideStage,
    val order: OrderRecordEntity?,
    val fuelWarning: PreAcceptFuelWarning?,
    val localizedProfitBrief: String,
    val storeQuickMessage: String,
    val customerQuickMessage: String
)

object RideLifecycleManager {

    fun deriveStage(order: OrderRecordEntity?, isBriefSpoken: Boolean = false): RideStage {
        if (order == null) return RideStage.LAUNCH_APP
        return when (OrderStatus.fromName(order.status)) {
            OrderStatus.INCOMING -> if (isBriefSpoken) RideStage.ACCEPT_DECISION else RideStage.PROFIT_BRIEF
            OrderStatus.ACCEPTED -> RideStage.HEAD_TO_PICKUP
            OrderStatus.PICKED_UP -> RideStage.HEAD_TO_DROP
            OrderStatus.DELIVERED -> RideStage.COMPLETE_AND_SAVE
            OrderStatus.DECLINED -> RideStage.LAUNCH_APP
        }
    }

    fun buildLocalizedProfitBrief(
        order: OrderRecordEntity,
        profile: RiderProfileEntity,
        language: RiderLanguage,
        fuelWarning: PreAcceptFuelWarning
    ): String {
        val gross = order.grossPayInr.roundToInt()
        val fuel = order.fuelCostInr.roundToInt()
        val net = order.netPayInr.roundToInt()
        val dist = String.format("%.1f", order.distanceKm)
        val warnSuffix = if (fuelWarning.spokenWarning.isNotBlank()) " ${fuelWarning.spokenWarning}" else ""

        return when (language) {
            RiderLanguage.KANNADA ->
                "${order.platformName} ಆರ್ಡರ್ ${order.restaurantName}. ದೂರ $dist ಕಿಲೋಮೀಟರ್, ${order.estimatedMinutes} ನಿಮಿಷ. " +
                    "ಒಟ್ಟು $gross ರೂಪಾಯಿ, ಪೆಟ್ರೋಲ್ $fuel ರೂಪಾಯಿ, ನೆಟ್ ಲಾಭ $net ರೂಪಾಯಿ.$warnSuffix ಒಪ್ಪಿಕೊಳ್ಳಬೇಕಾ? ಹೌದು ಅಥವಾ ಬೇಡ ಹೇಳಿ."
            RiderLanguage.HINDI ->
                "${order.platformName} ऑर्डर ${order.restaurantName}। दूरी $dist किलोमीटर, ${order.estimatedMinutes} मिनट। " +
                    "कुल $gross रुपये, फ्यूल $fuel रुपये, नेट कमाई $net रुपये।$warnSuffix एक्सेप्ट करें? हां या नहीं बोलें।"
            RiderLanguage.TAMIL ->
                "${order.platformName} ஆர்டர் ${order.restaurantName}. தூரம் $dist கிமீ, ${order.estimatedMinutes} நிமிடம். " +
                    "மொத்தம் $gross ரூபாய், எரிபொருள் $fuel ரூபாய், நிகர லாபம் $net ரூபாய்.$warnSuffix ஏற்கலாமா? சரி அல்லது வேண்டாம் சொல்லுங்கள்."
            RiderLanguage.TELUGU ->
                "${order.platformName} ఆర్డర్ ${order.restaurantName}. దూరం $dist కిమీ, ${order.estimatedMinutes} నిమిషాలు. " +
                    "మొత్తం $gross రూపాయలు, ఇంధనం $fuel రూపాయలు, నికర లాభం $net రూపాయలు.$warnSuffix అంగీకరించాలా? అవును లేదా కాదు చెప్పండి."
            else ->
                "${order.platformName} order at ${order.restaurantName}. $dist km, ${order.estimatedMinutes} minutes. " +
                    "Gross ₹$gross, fuel ₹$fuel, net profit ₹$net.$warnSuffix Accept? Say yes or no."
        }
    }

    fun buildSnapshot(
        order: OrderRecordEntity?,
        profile: RiderProfileEntity,
        language: RiderLanguage,
        overrideStage: RideStage? = null
    ): RideLifecycleSnapshot {
        val warning = order?.let { MultiOrderAndShiftLedger.evaluatePreAcceptFuelWarning(it.distanceKm, profile) }
        val stage = overrideStage ?: deriveStage(order)
        val brief = if (order != null && warning != null) {
            buildLocalizedProfitBrief(order, profile, language, warning)
        } else {
            "Open a connected delivery app to start a hands-free 7-stage ride."
        }
        return RideLifecycleSnapshot(
            stage = stage,
            order = order,
            fuelWarning = warning,
            localizedProfitBrief = brief,
            storeQuickMessage = "Reached pickup location — please keep the order ready.",
            customerQuickMessage = if (order != null) {
                "Picked up your ${order.platformName} order from ${order.restaurantName}. Arriving in ~${order.estimatedMinutes} mins."
            } else {
                "On my way to your drop location."
            }
        )
    }
}
