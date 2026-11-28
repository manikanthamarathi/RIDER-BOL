package com.example.connector.adapters

/**
 * Matches visible button text across any app explicitly ticked by the rider in Connector,
 * even before a platform-specific Inspector rule set has been populated.
 */
class GenericAdapter(rules: AdapterRuleSet) : RuleDrivenDeliveryAdapter(rules)
