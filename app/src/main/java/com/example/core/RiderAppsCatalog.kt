package com.example.core

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager

data class RiderAppOption(
    val id: String,
    val name: String,
    val packageName: String,
    val category: String,
    val isBuiltIn: Boolean = true,
    val needsInspectorLog: Boolean = false
)

data class InstalledLauncherApp(
    val label: String,
    val packageName: String
)

object RiderAppsCatalog {
    /**
     * Built-in trained Indian delivery partner platforms.
     * Riders can toggle any app directly or also link a regional/variant build from their
     * installed apps list in Connector.
     */
    val builtInApps: List<RiderAppOption> = listOf(
        RiderAppOption(
            id = "blinkit",
            name = "Blinkit Partner",
            packageName = "com.grofers.rider",
            category = "Quick Commerce",
            needsInspectorLog = false
        ),
        RiderAppOption(
            id = "zomato",
            name = "Zomato Delivery",
            packageName = "com.application.zomato.delivery",
            category = "Food",
            needsInspectorLog = false
        ),
        RiderAppOption(
            id = "swiggy",
            name = "Swiggy Delivery",
            packageName = "in.swiggy.deliveryapp",
            category = "Food / Instamart",
            needsInspectorLog = false
        ),
        RiderAppOption(
            id = "zepto",
            name = "Zepto Rider",
            packageName = "com.zepto.rider",
            category = "Quick Commerce",
            needsInspectorLog = false
        ),
        RiderAppOption(
            id = "swish",
            name = "Swish Rider",
            packageName = "com.swish.rider",
            category = "Quick Commerce",
            needsInspectorLog = false
        ),
        RiderAppOption(
            id = "rapido",
            name = "Rapido Captain",
            packageName = "com.rapido.rider",
            category = "Bike / Parcel / Auto",
            needsInspectorLog = false
        ),
        RiderAppOption(
            id = "loadshare",
            name = "LoadShare Delivery",
            packageName = "com.loadshare.deliveryapp",
            category = "Hyperlocal / Food",
            needsInspectorLog = false
        ),
        RiderAppOption(
            id = "porter",
            name = "Porter Partner",
            packageName = "com.theporter.android.driverapp",
            category = "Parcel / Logistics",
            needsInspectorLog = false
        ),
        RiderAppOption(
            id = "ola",
            name = "Ola Driver",
            packageName = "com.olacabs.oladriver",
            category = "Cab / Auto",
            needsInspectorLog = false
        ),
        RiderAppOption(
            id = "uber",
            name = "Uber Driver",
            packageName = "com.ubercab.driver",
            category = "Cab / Delivery",
            needsInspectorLog = false
        )
    )

    // No external app is observed by default until the rider explicitly links and ticks it.
    val defaultSelectedPackages: Set<String> = emptySet()

    fun labelForPackage(pkg: String, customApps: List<RiderAppOption> = emptyList()): String {
        if (pkg == "riderbol.test.adapter") return "Test Mode"
        val lower = pkg.lowercase()
        (builtInApps + customApps)
            .firstOrNull { it.packageName.isNotBlank() && it.packageName.equals(pkg, ignoreCase = true) }
            ?.let { return it.name }
        return when {
            lower.contains("blinkit") || lower.contains("grofers") -> "Blinkit Partner"
            lower.contains("zomato") -> "Zomato Delivery"
            lower.contains("swiggy") -> "Swiggy Delivery"
            lower.contains("zepto") -> "Zepto Rider"
            lower.contains("swish") -> "Swish Rider"
            lower.contains("rapido") -> "Rapido Captain"
            lower.contains("porter") -> "Porter Partner"
            lower.contains("loadshare") -> "LoadShare Delivery"
            lower.contains("oladriver") || lower.contains("olacabs") -> "Ola Driver"
            lower.contains("ubercab") -> "Uber Driver"
            else -> pkg.substringAfterLast('.')
        }
    }

    /**
     * Queries launcher-visible installed apps via standard ACTION_MAIN/CATEGORY_LAUNCHER intent
     * (compliant with Play policy — does not require QUERY_ALL_PACKAGES).
     */
    fun queryInstalledLauncherApps(context: Context): List<InstalledLauncherApp> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = runCatching {
            pm.queryIntentActivities(intent, PackageManager.MATCH_ALL)
        }.getOrDefault(emptyList())

        return resolved
            .mapNotNull { info ->
                val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
                if (pkg == context.packageName) return@mapNotNull null
                val label = info.loadLabel(pm)?.toString()?.trim().orEmpty().ifBlank { pkg }
                InstalledLauncherApp(label = label, packageName = pkg)
            }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase() }
    }
}
