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
     * Built-in rider platform entries. Package names are intentionally left blank ("")
     * until verified via real-device Inspector logs or selected from the rider's installed apps
     * so Rider Bol never relies on guessed package names or view IDs.
     */
    val builtInApps: List<RiderAppOption> = listOf(
        RiderAppOption(
            id = "zomato",
            name = "Zomato Delivery",
            packageName = "",
            category = "Food",
            needsInspectorLog = true
        ),
        RiderAppOption(
            id = "swiggy",
            name = "Swiggy Delivery",
            packageName = "",
            category = "Food",
            needsInspectorLog = true
        ),
        RiderAppOption(
            id = "zepto",
            name = "Zepto Rider",
            packageName = "",
            category = "Quick Commerce",
            needsInspectorLog = true
        ),
        RiderAppOption(
            id = "swish",
            name = "Swish Rider",
            packageName = "",
            category = "Quick Commerce",
            needsInspectorLog = true
        ),
        RiderAppOption(
            id = "rapido",
            name = "Rapido Captain",
            packageName = "",
            category = "Bike / Parcel / Auto",
            needsInspectorLog = true
        ),
        RiderAppOption(
            id = "loadshare",
            name = "LoadShare Delivery",
            packageName = "com.loadshare.deliveryapp",
            category = "Hyperlocal / Food",
            needsInspectorLog = false
        ),
        RiderAppOption(
            id = "blinkit",
            name = "Blinkit Partner",
            packageName = "",
            category = "Quick Commerce",
            needsInspectorLog = true
        ),
        RiderAppOption(
            id = "porter",
            name = "Porter Partner",
            packageName = "",
            category = "Parcel / Logistics",
            needsInspectorLog = true
        ),
        RiderAppOption(
            id = "deliveroo",
            name = "Deliveroo Rider",
            packageName = "",
            category = "Food",
            needsInspectorLog = true
        ),
        RiderAppOption(
            id = "choice",
            name = "Choice Delivery",
            packageName = "",
            category = "Food / Grocery",
            needsInspectorLog = true
        ),
        RiderAppOption(
            id = "ola",
            name = "Ola Driver",
            packageName = "",
            category = "Cab / Auto",
            needsInspectorLog = true
        ),
        RiderAppOption(
            id = "uber",
            name = "Uber Driver",
            packageName = "",
            category = "Cab / Auto",
            needsInspectorLog = true
        )
    )

    // No external app is observed by default until the rider explicitly links and ticks it.
    val defaultSelectedPackages: Set<String> = emptySet()

    fun labelForPackage(pkg: String, customApps: List<RiderAppOption> = emptyList()): String {
        if (pkg == "riderbol.test.adapter") return "Test Mode"
        return (builtInApps + customApps)
            .firstOrNull { it.packageName.isNotBlank() && it.packageName.equals(pkg, ignoreCase = true) }
            ?.name ?: pkg.substringAfterLast('.')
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
