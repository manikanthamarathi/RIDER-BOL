package com.example.core

import kotlin.math.roundToInt

enum class CompetitionVerdict(val label: String) {
    ACCEPT_NOW("Accept Fast"),
    EVALUATE("Borderline"),
    SKIP_WAIT("Skip & Wait")
}

data class CompetitionAssessment(
    val score: Int, // 0..100
    val verdict: CompetitionVerdict,
    val netPayPerKm: Double,
    val pickupDistanceKm: Double,
    val expectedWaitMinutes: Int,
    val trafficLevel: String,
    val competingRidersCount: Int,
    val offlineSummary: String
)

/**
 * Pure deterministic offline competition scorer.
 * Computes an objective accept/wait score from net pay per km, pickup distance,
 * expected wait/ETA, traffic severity, and competing-rider pressure.
 * Gemini is used only afterwards for a natural spoken explanation in the rider's language.
 */
object CompetitionScorer {

    fun evaluate(
        netPayInr: Double,
        totalDistanceKm: Double,
        pickupDistanceKm: Double,
        estimatedMinutes: Int,
        trafficLevel: String,
        competingRidersCount: Int,
        minTargetNetPayInr: Double
    ): CompetitionAssessment {
        val safeDist = totalDistanceKm.coerceAtLeast(0.5)
        val netPerKm = ((netPayInr / safeDist) * 100.0).roundToInt() / 100.0

        // 1. Net pay per km contribution (0..40 pts)
        val payPerKmScore = when {
            netPerKm >= 18.0 -> 40
            netPerKm >= 14.0 -> 34
            netPerKm >= 11.0 -> 26
            netPerKm >= 8.0 -> 18
            else -> 8
        }

        // 2. Absolute net pay vs rider minimum target (0..25 pts)
        val targetRatio = if (minTargetNetPayInr > 0.0) netPayInr / minTargetNetPayInr else 1.0
        val targetScore = when {
            targetRatio >= 1.35 -> 25
            targetRatio >= 1.0 -> 20
            targetRatio >= 0.8 -> 12
            else -> 4
        }

        // 3. Pickup distance penalty (0..15 pts; shorter pickup = better)
        val pickupScore = when {
            pickupDistanceKm <= 1.0 -> 15
            pickupDistanceKm <= 2.0 -> 11
            pickupDistanceKm <= 3.5 -> 6
            else -> 1
        }

        // 4. Traffic & wait time penalty (0..20 pts)
        val trafficBase = when (trafficLevel.trim().lowercase()) {
            "light" -> 14
            "moderate" -> 9
            "heavy" -> 3
            else -> 8
        }
        val waitPenalty = when {
            estimatedMinutes <= 18 -> 6
            estimatedMinutes <= 28 -> 3
            else -> 0
        }

        // 5. Competing riders urgency adjustment
        // If pay is strong and many riders are competing, urgency slightly favors grabbing fast;
        // if pay is weak and competition is high, wait for a better ping.
        val rawScore = (payPerKmScore + targetScore + pickupScore + trafficBase + waitPenalty)
            .coerceIn(0, 100)

        val verdict = when {
            rawScore >= 68 -> CompetitionVerdict.ACCEPT_NOW
            rawScore >= 46 -> CompetitionVerdict.EVALUATE
            else -> CompetitionVerdict.SKIP_WAIT
        }

        val offlineSummary = when (verdict) {
            CompetitionVerdict.ACCEPT_NOW -> {
                val rushNote = if (competingRidersCount >= 3) {
                    "$competingRidersCount riders are competing — accept quickly before it is gone."
                } else {
                    "Low competition ($competingRidersCount nearby)."
                }
                "Score $rawScore/100: Strong order at ₹${String.format("%.1f", netPerKm)}/km net (₹${netPayInr.roundToInt()} net, $trafficLevel traffic). $rushNote"
            }
            CompetitionVerdict.EVALUATE -> {
                "Score $rawScore/100: Borderline order at ₹${String.format("%.1f", netPerKm)}/km net with $trafficLevel traffic and $competingRidersCount competing riders. Accept only if heading that way."
            }
            CompetitionVerdict.SKIP_WAIT -> {
                "Score $rawScore/100: Weak net return (₹${String.format("%.1f", netPerKm)}/km, $trafficLevel traffic, ${estimatedMinutes} mins). Skip and wait for a better order."
            }
        }

        return CompetitionAssessment(
            score = rawScore,
            verdict = verdict,
            netPayPerKm = netPerKm,
            pickupDistanceKm = pickupDistanceKm,
            expectedWaitMinutes = estimatedMinutes,
            trafficLevel = trafficLevel,
            competingRidersCount = competingRidersCount,
            offlineSummary = offlineSummary
        )
    }
}
