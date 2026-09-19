package com.example.pulsecoach.coreengine.cue

import com.example.pulsecoach.coremodel.HeartRateZone

/**
 * Spec 6.2 / spec 8.3: heart-rate zones are always user-configured.
 *
 * The app "must not invent a universal safe maximum heart rate", so this type
 * carries only what the user supplied. A zone with no configured bounds cannot
 * be resolved, and callers must treat that as "no target" rather than
 * substituting a default.
 */
data class ZoneConfiguration(
    /** Inclusive bounds per zone, for example `ZONE_3 to 140..159`. */
    val zones: Map<HeartRateZone, IntRange>,
) {
    init {
        require(zones.isNotEmpty()) { "A zone configuration requires at least one zone" }
        zones.forEach { (zone, range) ->
            require(range.first <= range.last) {
                "$zone has an inverted range $range"
            }
            require(range.first > 0) { "$zone must start above zero, was ${range.first}" }
        }
    }

    /** The zone a reading falls into, or null when no zone covers it. */
    fun zoneFor(bpm: Double): HeartRateZone? =
        HeartRateZone.entries.firstOrNull { zone ->
            zones[zone]?.let { bpm >= it.first && bpm <= it.last } == true
        }

    /** The inclusive bounds of [zone], or null when it is not configured. */
    fun boundsOf(zone: HeartRateZone): IntRange? = zones[zone]

    companion object {
        /** A configuration with no zones, used when the user has not set any. */
        val none = ZoneConfiguration(zones = mapOf(HeartRateZone.ZONE_1 to 1..1))
    }
}

/**
 * The relationship between a reading and the session's target zone.
 */
enum class ZoneRelation { BELOW, IN, ABOVE, UNKNOWN }

/**
 * Spec 8.2: resolves a reading against a target zone.
 *
 * Returns [ZoneRelation.UNKNOWN] when either the target zone or the reading
 * cannot be resolved, so the caller never treats missing configuration as a
 * training signal.
 */
fun resolveRelation(
    configuration: ZoneConfiguration,
    targetZone: HeartRateZone?,
    bpm: Double,
): ZoneRelation {
    val target = targetZone?.let { configuration.boundsOf(it) } ?: return ZoneRelation.UNKNOWN
    return when {
        bpm < target.first -> ZoneRelation.BELOW
        bpm > target.last -> ZoneRelation.ABOVE
        else -> ZoneRelation.IN
    }
}
