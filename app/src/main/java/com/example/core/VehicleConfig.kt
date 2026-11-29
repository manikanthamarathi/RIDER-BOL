package com.example.core

import kotlin.math.roundToInt

enum class FuelType(
    val label: String,
    val unitLabel: String,
    val mileageUnit: String,
    val minMileage: Double,
    val maxMileage: Double,
    val minTank: Double,
    val maxTank: Double
) {
    PETROL("Petrol", "L", "km/L", minMileage = 8.0, maxMileage = 95.0, minTank = 2.0, maxTank = 70.0),
    DIESEL("Diesel", "L", "km/L", minMileage = 10.0, maxMileage = 40.0, minTank = 10.0, maxTank = 80.0),
    CNG("CNG", "kg", "km/kg", minMileage = 14.0, maxMileage = 45.0, minTank = 4.0, maxTank = 20.0),
    LPG("LPG", "L", "km/L", minMileage = 10.0, maxMileage = 35.0, minTank = 5.0, maxTank = 45.0),
    ELECTRIC("Electric", "kWh", "km/kWh", minMileage = 5.0, maxMileage = 45.0, minTank = 1.5, maxTank = 80.0),
    NONE("No Fuel (Pedal)", "km", "km", minMileage = 1.0, maxMileage = 999.0, minTank = 1.0, maxTank = 999.0);

    fun clampMileage(value: Double): Double = value.coerceIn(minMileage, maxMileage)
    fun clampTank(value: Double): Double = value.coerceIn(minTank, maxTank)

    companion object {
        fun fromName(name: String): FuelType =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: PETROL
    }
}

enum class VehicleMode(
    val label: String,
    val allowedFuels: List<FuelType>,
    val defaultMileage: Double,
    val defaultTankCapacity: Double
) {
    BIKE(
        label = "Bike",
        allowedFuels = listOf(FuelType.PETROL, FuelType.ELECTRIC),
        defaultMileage = 48.0,
        defaultTankCapacity = 11.0
    ),
    SCOOTER(
        label = "Scooter",
        allowedFuels = listOf(FuelType.PETROL, FuelType.ELECTRIC),
        defaultMileage = 42.0,
        defaultTankCapacity = 5.5
    ),
    AUTO(
        label = "Auto",
        allowedFuels = listOf(FuelType.CNG, FuelType.LPG, FuelType.PETROL, FuelType.ELECTRIC, FuelType.DIESEL),
        defaultMileage = 32.0,
        defaultTankCapacity = 8.0
    ),
    CAR(
        label = "Car",
        allowedFuels = listOf(FuelType.PETROL, FuelType.DIESEL, FuelType.CNG, FuelType.LPG, FuelType.ELECTRIC),
        defaultMileage = 18.0,
        defaultTankCapacity = 37.0
    ),
    CYCLE(
        label = "Cycle",
        allowedFuels = listOf(FuelType.NONE),
        defaultMileage = 100.0,
        defaultTankCapacity = 100.0
    );

    fun isFuelAllowed(fuel: FuelType): Boolean = fuel in allowedFuels

    fun coerceFuel(fuel: FuelType): FuelType =
        if (fuel in allowedFuels) fuel else allowedFuels.first()

    fun defaultMileageFor(fuel: FuelType): Double = when {
        fuel == FuelType.ELECTRIC && (this == BIKE || this == SCOOTER) -> 32.0
        fuel == FuelType.ELECTRIC && this == AUTO -> 18.0
        fuel == FuelType.ELECTRIC && this == CAR -> 8.0
        else -> fuel.clampMileage(defaultMileage)
    }

    fun defaultTankFor(fuel: FuelType): Double = when {
        fuel == FuelType.ELECTRIC && (this == BIKE || this == SCOOTER) -> 3.5
        fuel == FuelType.ELECTRIC && this == AUTO -> 8.0
        fuel == FuelType.ELECTRIC && this == CAR -> 35.0
        else -> fuel.clampTank(defaultTankCapacity)
    }

    companion object {
        fun fromName(name: String): VehicleMode =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: BIKE
    }
}

object VehicleEconomics {
    fun calculateFuelCostInr(
        distanceKm: Double,
        mileageKmPerUnit: Double,
        fuelPricePerUnit: Double
    ): Double {
        if (distanceKm <= 0.0 || mileageKmPerUnit <= 0.0 || fuelPricePerUnit <= 0.0) return 0.0
        val unitsUsed = distanceKm / mileageKmPerUnit
        return ((unitsUsed * fuelPricePerUnit) * 100.0).roundToInt() / 100.0
    }

    fun calculateNetPayInr(
        grossPayInr: Double,
        distanceKm: Double,
        mileageKmPerUnit: Double,
        fuelPricePerUnit: Double
    ): Double {
        val fuelCost = calculateFuelCostInr(distanceKm, mileageKmPerUnit, fuelPricePerUnit)
        return ((grossPayInr - fuelCost) * 100.0).roundToInt() / 100.0
    }

    fun calculateRemainingRangeKm(
        tankCapacityUnits: Double,
        currentFuelPercent: Int,
        mileageKmPerUnit: Double
    ): Double {
        val clampedPct = currentFuelPercent.coerceIn(0, 100)
        if (tankCapacityUnits <= 0.0 || mileageKmPerUnit <= 0.0) return 0.0
        val remainingUnits = tankCapacityUnits * (clampedPct / 100.0)
        return ((remainingUnits * mileageKmPerUnit) * 10.0).roundToInt() / 10.0
    }
}

data class CityFuelRates(
    val city: String,
    val state: String,
    val lat: Double,
    val lon: Double,
    val petrol: Double,
    val diesel: Double,
    val cng: Double,
    val lpg: Double,
    val electric: Double = 8.5
) {
    fun priceFor(fuel: FuelType): Double = when (fuel) {
        FuelType.PETROL -> petrol
        FuelType.DIESEL -> diesel
        FuelType.CNG -> cng
        FuelType.LPG -> lpg
        FuelType.ELECTRIC -> electric
        FuelType.NONE -> 0.0
    }
}

object IndianCityFuelTable {
    const val APPROXIMATE_PRICE_AS_OF = "Nov 2026"

    val cities: List<CityFuelRates> = listOf(
        CityFuelRates("Bengaluru", "Karnataka", 12.9716, 77.5946, petrol = 102.92, diesel = 88.99, cng = 89.00, lpg = 64.50, electric = 8.20),
        CityFuelRates("Chennai", "Tamil Nadu", 13.0827, 80.2707, petrol = 100.80, diesel = 92.39, cng = 91.50, lpg = 63.80, electric = 8.00),
        CityFuelRates("Hyderabad", "Telangana", 17.3850, 78.4867, petrol = 107.46, diesel = 95.70, cng = 94.00, lpg = 65.20, electric = 8.50),
        CityFuelRates("Kochi", "Kerala", 9.9312, 76.2673, petrol = 105.61, diesel = 94.59, cng = 92.00, lpg = 66.10, electric = 7.90),
        CityFuelRates("Thiruvananthapuram", "Kerala", 8.5241, 76.9366, petrol = 107.48, diesel = 96.48, cng = 93.00, lpg = 66.50, electric = 7.90),
        CityFuelRates("Delhi", "Delhi NCR", 28.6139, 77.2090, petrol = 94.77, diesel = 87.67, cng = 75.09, lpg = 59.50, electric = 8.00),
        CityFuelRates("Mumbai", "Maharashtra", 19.0760, 72.8777, petrol = 103.50, diesel = 90.03, cng = 77.00, lpg = 61.80, electric = 9.50),
        CityFuelRates("Pune", "Maharashtra", 18.5204, 73.8567, petrol = 104.08, diesel = 90.61, cng = 87.00, lpg = 62.50, electric = 9.00),
        CityFuelRates("Kolkata", "West Bengal", 22.5726, 88.3639, petrol = 105.01, diesel = 91.82, cng = 89.00, lpg = 64.00, electric = 8.40),
        CityFuelRates("Mysuru", "Karnataka", 12.2958, 76.6394, petrol = 102.45, diesel = 88.58, cng = 89.00, lpg = 64.00, electric = 8.20),
        CityFuelRates("Coimbatore", "Tamil Nadu", 11.0168, 76.9558, petrol = 101.20, diesel = 92.75, cng = 91.50, lpg = 64.10, electric = 8.00),
        CityFuelRates("Visakhapatnam", "Andhra Pradesh", 17.6868, 83.2185, petrol = 108.35, diesel = 96.22, cng = 93.50, lpg = 65.80, electric = 8.30),
        CityFuelRates("Ahmedabad", "Gujarat", 23.0225, 72.5714, petrol = 94.49, diesel = 90.17, cng = 79.56, lpg = 60.40, electric = 7.80),
        CityFuelRates("Jaipur", "Rajasthan", 26.9124, 75.7873, petrol = 104.72, diesel = 90.21, cng = 91.40, lpg = 63.00, electric = 8.40),
        CityFuelRates("Lucknow", "Uttar Pradesh", 26.8467, 80.9462, petrol = 94.69, diesel = 87.81, cng = 94.00, lpg = 62.20, electric = 8.10),
        CityFuelRates("Chandigarh", "Chandigarh", 30.7333, 76.7794, petrol = 94.30, diesel = 82.45, cng = 89.20, lpg = 61.00, electric = 7.50)
    )

    fun findByCityName(rawCity: String?): CityFuelRates {
        if (rawCity.isNullOrBlank()) return cities.first()
        val normalized = rawCity.trim().lowercase()
        val alias = when {
            normalized.contains("bangalore") || normalized.contains("bengaluru") -> "bengaluru"
            normalized.contains("madras") || normalized.contains("chennai") -> "chennai"
            normalized.contains("cochin") || normalized.contains("kochi") || normalized.contains("ernakulam") -> "kochi"
            normalized.contains("trivandrum") || normalized.contains("thiruvananthapuram") -> "thiruvananthapuram"
            normalized.contains("mysore") || normalized.contains("mysuru") -> "mysuru"
            normalized.contains("bombay") || normalized.contains("mumbai") -> "mumbai"
            normalized.contains("calcutta") || normalized.contains("kolkata") -> "kolkata"
            normalized.contains("vizag") || normalized.contains("visakhapatnam") -> "visakhapatnam"
            normalized.contains("new delhi") || normalized.contains("noida") || normalized.contains("gurugram") || normalized.contains("gurgaon") -> "delhi"
            else -> normalized
        }
        return cities.firstOrNull {
            it.city.lowercase() == alias || alias.contains(it.city.lowercase())
        } ?: cities.first()
    }

    fun findNearest(lat: Double, lon: Double): CityFuelRates {
        return cities.minByOrNull { city ->
            val dLat = city.lat - lat
            val dLon = city.lon - lon
            dLat * dLat + dLon * dLon
        } ?: cities.first()
    }
}
