package com.apache.navbridge.nav;

import com.apache.navbridge.protocol.ManeuverType;

/**
 * Immutable representation of a parsed Google Maps turn-by-turn navigation update.
 */
public final class NavUpdate {
    public final String instruction;
    public final int distanceMeters;
    public final String distanceText;
    public final String etaText;
    public final int etaMinutes;
    public final int totalRemainingMeters;
    public final ManeuverType maneuver;

    public NavUpdate(
            String instruction,
            int distanceMeters,
            String distanceText,
            String etaText,
            int etaMinutes,
            int totalRemainingMeters,
            ManeuverType maneuver
    ) {
        this.instruction = instruction;
        this.distanceMeters = distanceMeters;
        this.distanceText = distanceText;
        this.etaText = etaText;
        this.etaMinutes = etaMinutes;
        this.totalRemainingMeters = totalRemainingMeters;
        this.maneuver = maneuver;
    }
}
