package com.example.connector.adapters

import com.example.connector.ActionDispatchResult
import com.example.core.VehicleEconomics
import com.example.data.OrderRecordEntity
import com.example.data.OrderStatus
import com.example.data.RiderProfileEntity

/**
 * Powers Test Mode ("Test Order") so riders can verify Voice Briefs, Competition scoring,
 * Gemini Q&A, voice confirmations, and customer chat translation without a live rider account.
 */
class TestAdapter(rules: AdapterRuleSet) : RuleDrivenDeliveryAdapter(rules) {

    private var sampleCounter = 0

    override fun accept(): ActionDispatchResult = ActionDispatchResult(
        dispatchedViaAccessibility = false,
        buttonNotFound = false,
        message = "Test mode: Order accepted locally."
    )

    override fun decline(): ActionDispatchResult = ActionDispatchResult(
        dispatchedViaAccessibility = false,
        buttonNotFound = false,
        message = "Test mode: Order declined locally."
    )

    override fun markPickedUp(): ActionDispatchResult = ActionDispatchResult(
        dispatchedViaAccessibility = false,
        buttonNotFound = false,
        message = "Test mode: Order marked picked up."
    )

    override fun markDelivered(): ActionDispatchResult = ActionDispatchResult(
        dispatchedViaAccessibility = false,
        buttonNotFound = false,
        message = "Test mode: Order delivered and earnings logged."
    )

    override fun openCall(): ActionDispatchResult = ActionDispatchResult(
        dispatchedViaAccessibility = false,
        buttonNotFound = false,
        message = "Test mode: Simulated masked Call button (customer phone stays hidden)."
    )

    override fun openChat(): ActionDispatchResult = ActionDispatchResult(
        dispatchedViaAccessibility = false,
        buttonNotFound = false,
        message = "Test mode: Simulated delivery app Chat screen."
    )

    override fun sendChat(text: String): ActionDispatchResult = ActionDispatchResult(
        dispatchedViaAccessibility = false,
        buttonNotFound = false,
        message = "Test mode: Sent customer chat message \"$text\"."
    )

    fun nextTestOrder(profile: RiderProfileEntity): OrderRecordEntity {
        data class Template(
            val platform: String,
            val restaurant: String,
            val pickup: String,
            val drop: String,
            val totalKm: Double,
            val pickupKm: Double,
            val mins: Int,
            val traffic: String,
            val routeSpots: String,
            val grossPay: Double,
            val competing: Int,
            val customerMsg: String
        )

        val templates = listOf(
            Template(
                platform = "Zomato (Test Mode)",
                restaurant = "Meghana Foods Biryani",
                pickup = "Koramangala 5th Block",
                drop = "HSR Layout Sector 2",
                totalKm = 4.6,
                pickupKm = 1.1,
                mins = 19,
                traffic = "Moderate",
                routeSpots = "Empire Hotel, Truffles, A2B Koramangala",
                grossPay = 84.0,
                competing = 3,
                customerMsg = "Please leave it at the security gate and ring the bell once."
            ),
            Template(
                platform = "Swiggy (Test Mode)",
                restaurant = "Rameshwaram Cafe",
                pickup = "Indiranagar 100ft Road",
                drop = "Domlur Flyover Layout",
                totalKm = 3.2,
                pickupKm = 0.8,
                mins = 14,
                traffic = "Light",
                routeSpots = "Third Wave Coffee, Filter Coffee, Leon's",
                grossPay = 66.0,
                competing = 1,
                customerMsg = "Take the left lane after the bank ATM, blue gate."
            ),
            Template(
                platform = "Zepto (Test Mode)",
                restaurant = "Zepto Dark Store - BTM",
                pickup = "BTM 2nd Stage Hub",
                drop = "JP Nagar 6th Phase",
                totalKm = 5.8,
                pickupKm = 2.6,
                mins = 29,
                traffic = "Heavy",
                routeSpots = "Udupi Upahar, Polar Bear, Vega City Mall",
                grossPay = 52.0,
                competing = 5,
                customerMsg = "Call when you reach the main entrance, lift is slow."
            ),
            Template(
                platform = "Rapido (Test Mode)",
                restaurant = "Parcel Pickup - Silk Board",
                pickup = "Madiwala Market",
                drop = "Bellandur Ecospace Gate 3",
                totalKm = 6.4,
                pickupKm = 1.5,
                mins = 24,
                traffic = "Moderate",
                routeSpots = "Iblur Junction, Sarjapur Road Hub",
                grossPay = 112.0,
                competing = 2,
                customerMsg = "Hand over the parcel to reception desk B."
            )
        )

        val t = templates[sampleCounter++ % templates.size]
        val fuelCost = VehicleEconomics.calculateFuelCostInr(
            distanceKm = t.totalKm,
            mileageKmPerUnit = profile.mileageKmPerUnit,
            fuelPricePerUnit = profile.fuelPricePerUnit
        )
        val netPay = VehicleEconomics.calculateNetPayInr(
            grossPayInr = t.grossPay,
            distanceKm = t.totalKm,
            mileageKmPerUnit = profile.mileageKmPerUnit,
            fuelPricePerUnit = profile.fuelPricePerUnit
        )

        val cityAnchor = com.example.core.IndianCityFuelTable.findByCityName(profile.cityName)
        val baseLat = if (profile.homeLat != 0.0) profile.homeLat else cityAnchor.lat
        val baseLon = if (profile.homeLon != 0.0) profile.homeLon else cityAnchor.lon
        val offsetIndex = (sampleCounter - 1) % templates.size
        val pickupLat = baseLat + 0.011 + offsetIndex * 0.004
        val pickupLon = baseLon + 0.009 + offsetIndex * 0.003
        val dropLat = pickupLat + 0.017 - offsetIndex * 0.002
        val dropLon = pickupLon + 0.015 + offsetIndex * 0.002

        return OrderRecordEntity(
            platformName = t.platform,
            packageName = rules.packageName,
            restaurantName = t.restaurant,
            pickupArea = t.pickup,
            dropArea = t.drop,
            distanceKm = t.totalKm,
            estimatedMinutes = t.mins,
            trafficLevel = "${t.traffic} (estimated)",
            restaurantsOnRoute = t.routeSpots,
            grossPayInr = t.grossPay,
            fuelCostInr = fuelCost,
            netPayInr = netPay,
            competingRidersCount = t.competing,
            status = OrderStatus.INCOMING.name,
            isSimulatedSample = true,
            customerLastMessage = t.customerMsg,
            pickupLat = pickupLat,
            pickupLon = pickupLon,
            dropLat = dropLat,
            dropLon = dropLon
        )
    }
}
