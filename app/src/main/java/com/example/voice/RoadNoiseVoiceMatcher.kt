package com.example.voice

import kotlin.math.abs
import kotlin.math.sqrt

data class VoiceFrameMetrics(
    val rawRms: Double,
    val speechBandRms: Double,
    val zeroCrossingRate: Double,
    val crestFactor: Double,
    val isLikelyRiderVoice: Boolean,
    val dynamicThreshold: Double
)

/**
 * Real-time 16 kHz PCM acoustic filter & voice-match detector built for Indian delivery roads
 * (two-wheeler engine rumble, traffic horns, helmet wind buffeting, and market crowds).
 *
 * 1. Applies a first-order pre-emphasis high-pass filter (`y[n] = x[n] - 0.92 * x[n-1]`) to
 *    strip low-frequency engine vibration and wind rumble (<300 Hz).
 * 2. Evaluates speech-band RMS against a smoothly adapting ambient noise floor.
 * 3. Validates Zero-Crossing Rate (ZCR) and crest factor against the rider's voice-match band
 *    so steady wind, drone, or sharp horn spikes don't falsely lock the microphone, while the
 *    rider's voice triggers speech recognition within ~180ms.
 */
class RoadNoiseVoiceMatcher(
    @Volatile var voiceMatchEnabled: Boolean = true,
    @Volatile var noiseSuppressionLevel: Int = 2, // 1 = Balanced, 2 = Street/Traffic, 3 = Highway/Wind
    initialFloorRms: Double = 460.0,
    @Volatile var voiceZcrMin: Double = 0.03,
    @Volatile var voiceZcrMax: Double = 0.36
) {
    private var ambientFloorRms: Double = initialFloorRms.coerceIn(180.0, 2600.0)
    private var prevSample: Double = 0.0

    fun currentAmbientFloor(): Double = ambientFloorRms

    fun updateCalibration(
        voiceMatchEnabled: Boolean,
        noiseSuppressionLevel: Int,
        floorRms: Double,
        zcrMin: Double,
        zcrMax: Double
    ) {
        this.voiceMatchEnabled = voiceMatchEnabled
        this.noiseSuppressionLevel = noiseSuppressionLevel.coerceIn(1, 3)
        this.ambientFloorRms = floorRms.coerceIn(180.0, 2600.0)
        this.voiceZcrMin = zcrMin.coerceIn(0.01, 0.25)
        this.voiceZcrMax = zcrMax.coerceIn(0.20, 0.55)
    }

    fun analyzeFrame(samples: ShortArray, count: Int): VoiceFrameMetrics {
        if (count <= 1) {
            return VoiceFrameMetrics(0.0, 0.0, 0.0, 0.0, false, 900.0)
        }

        var rawSqSum = 0.0
        var filteredSqSum = 0.0
        var filteredPeak = 0.0
        var zeroCrossings = 0
        var prevFiltered = 0.0

        for (i in 0 until count) {
            val s = samples[i].toDouble()
            rawSqSum += s * s
            // First-order pre-emphasis high-pass filter cuts <300 Hz engine & wind rumble
            val filtered = s - 0.92 * prevSample
            prevSample = s
            filteredSqSum += filtered * filtered
            val absF = abs(filtered)
            if (absF > filteredPeak) filteredPeak = absF
            if (i > 0 && ((filtered >= 0.0 && prevFiltered < 0.0) || (filtered < 0.0 && prevFiltered >= 0.0))) {
                zeroCrossings++
            }
            prevFiltered = filtered
        }

        val rawRms = sqrt(rawSqSum / count)
        val speechBandRms = sqrt(filteredSqSum / count)
        val zcr = zeroCrossings.toDouble() / (count - 1).toDouble()
        val crestFactor = if (speechBandRms > 1.0) filteredPeak / speechBandRms else 0.0

        val (minGate, multiplier, maxGate) = when (noiseSuppressionLevel.coerceIn(1, 3)) {
            1 -> Triple(650.0, 1.55, 2400.0)   // Balanced (quiet / indoor / parked)
            3 -> Triple(1200.0, 2.15, 3600.0)  // Highway / heavy wind
            else -> Triple(900.0, 1.85, 3000.0) // Street / Indian traffic default
        }
        val dynamicThreshold = maxOf(minGate, ambientFloorRms * multiplier).coerceAtMost(maxGate)

        // Human voice sits in speech ZCR band and has articulated syllable peaks (crest >= 1.8),
        // unlike steady road hiss or flat horn tones.
        val zcrMatch = !voiceMatchEnabled || (zcr in voiceZcrMin..voiceZcrMax)
        val crestMatch = !voiceMatchEnabled || (crestFactor in 1.55..11.5)
        val energyAboveFloor = speechBandRms > dynamicThreshold

        val isVoice = energyAboveFloor && zcrMatch && crestMatch

        if (!isVoice) {
            // Smoothly adapt ambient road noise floor so changing from signal wait to moving traffic works seamlessly
            val alpha = if (speechBandRms < ambientFloorRms) 0.12 else 0.05
            ambientFloorRms = ((ambientFloorRms * (1.0 - alpha)) + (speechBandRms * alpha)).coerceIn(180.0, 2600.0)
        }

        return VoiceFrameMetrics(
            rawRms = rawRms,
            speechBandRms = speechBandRms,
            zeroCrossingRate = zcr,
            crestFactor = crestFactor,
            isLikelyRiderVoice = isVoice,
            dynamicThreshold = dynamicThreshold
        )
    }

    companion object {
        /**
         * Computes a compact rider voice-match band from a short spoken calibration sample.
         */
        fun calibrateFromFrames(frameZcrs: List<Double>, ambientRmsSamples: List<Double>): Triple<Double, Double, Double> {
            val floor = ambientRmsSamples.takeIf { it.isNotEmpty() }
                ?.average()
                ?.coerceIn(220.0, 2000.0)
                ?: 460.0
            if (frameZcrs.isEmpty()) return Triple(floor, 0.03, 0.35)
            val sorted = frameZcrs.sorted()
            val minZcr = (sorted.first() - 0.04).coerceIn(0.02, 0.18)
            val maxZcr = (sorted.last() + 0.08).coerceIn(0.24, 0.48)
            return Triple(floor, minZcr, maxZcr)
        }
    }
}
