package com.example.connector.adapters

import android.content.Context
import android.util.Log

private const val TAG = "AdapterRegistry"

class AdapterRegistry(context: Context) {

    val zomato: ZomatoAdapter
    val swiggy: SwiggyAdapter
    val zepto: ZeptoAdapter
    val swish: SwishAdapter
    val rapido: RapidoAdapter
    val ola: OlaAdapter
    val uber: UberAdapter
    val generic: GenericAdapter
    val test: TestAdapter

    val platformAdapters: List<DeliveryAppAdapter>

    init {
        val assets = context.assets
        fun loadRule(fileName: String, fallbackId: String, fallbackName: String): AdapterRuleSet {
            return try {
                val json = assets.open("adapters/$fileName").bufferedReader().use { it.readText() }
                AdapterRuleSet.fromJson(json)
            } catch (e: Exception) {
                Log.e(TAG, "Failed loading adapter rules $fileName", e)
                AdapterRuleSet(
                    appId = fallbackId,
                    displayName = fallbackName,
                    status = "needs_inspector_log",
                    verified = false,
                    packageName = "",
                    notes = "Rule file missing",
                    notificationPatterns = emptyList(),
                    screenClassNames = emptyList(),
                    actions = emptyMap()
                )
            }
        }

        zomato = ZomatoAdapter(loadRule("zomato.json", "zomato", "Zomato Delivery"))
        swiggy = SwiggyAdapter(loadRule("swiggy.json", "swiggy", "Swiggy Delivery"))
        zepto = ZeptoAdapter(loadRule("zepto.json", "zepto", "Zepto Rider"))
        swish = SwishAdapter(loadRule("swish.json", "swish", "Swish Rider"))
        rapido = RapidoAdapter(loadRule("rapido.json", "rapido", "Rapido Captain"))
        ola = OlaAdapter(loadRule("ola.json", "ola", "Ola Driver"))
        uber = UberAdapter(loadRule("uber.json", "uber", "Uber Driver"))
        generic = GenericAdapter(loadRule("generic.json", "generic", "Generic Visible-Text Adapter"))
        test = TestAdapter(loadRule("test.json", "test", "Rider Bol Test Adapter"))

        platformAdapters = listOf(zomato, swiggy, zepto, swish, rapido, ola, uber)
    }

    fun resolveForPackage(packageName: String, isSimulatedSample: Boolean = false): DeliveryAppAdapter {
        if (isSimulatedSample || packageName == test.rules.packageName) return test
        val exact = platformAdapters.firstOrNull { adapter ->
            adapter.rules.packageName.isNotBlank() &&
                adapter.rules.packageName.equals(packageName, ignoreCase = true)
        }
        return exact ?: generic
    }
}
