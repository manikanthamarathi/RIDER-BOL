package com.example.connector.adapters

import android.content.Context
import android.util.Log

private const val TAG = "AdapterRegistry"

class AdapterRegistry(context: Context) {

    val blinkit: BlinkitAdapter
    val zomato: ZomatoAdapter
    val swiggy: SwiggyAdapter
    val zepto: ZeptoAdapter
    val swish: SwishAdapter
    val rapido: RapidoAdapter
    val porter: PorterAdapter
    val loadshare: LoadShareAdapter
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

        blinkit = BlinkitAdapter(loadRule("blinkit.json", "blinkit", "Blinkit Partner"))
        zomato = ZomatoAdapter(loadRule("zomato.json", "zomato", "Zomato Delivery"))
        swiggy = SwiggyAdapter(loadRule("swiggy.json", "swiggy", "Swiggy Delivery"))
        zepto = ZeptoAdapter(loadRule("zepto.json", "zepto", "Zepto Rider"))
        swish = SwishAdapter(loadRule("swish.json", "swish", "Swish Rider"))
        rapido = RapidoAdapter(loadRule("rapido.json", "rapido", "Rapido Captain"))
        porter = PorterAdapter(loadRule("porter.json", "porter", "Porter Partner"))
        loadshare = LoadShareAdapter(loadRule("loadshare.json", "loadshare", "LoadShare Delivery"))
        ola = OlaAdapter(loadRule("ola.json", "ola", "Ola Driver"))
        uber = UberAdapter(loadRule("uber.json", "uber", "Uber Driver"))
        generic = GenericAdapter(loadRule("generic.json", "generic", "Generic Visible-Text Adapter"))
        test = TestAdapter(loadRule("test.json", "test", "Rider Bol Test Adapter"))

        platformAdapters = listOf(blinkit, zomato, swiggy, zepto, swish, rapido, porter, loadshare, ola, uber)
    }

    fun resolveForPackage(packageName: String, isSimulatedSample: Boolean = false): DeliveryAppAdapter {
        if (isSimulatedSample || packageName == test.rules.packageName) return test
        val exact = platformAdapters.firstOrNull { adapter ->
            adapter.rules.matchesPackage(packageName)
        }
        return exact ?: generic
    }
}
