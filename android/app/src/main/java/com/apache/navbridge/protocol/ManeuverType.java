package com.apache.navbridge.protocol;

/**
 * Turn-arrow opcodes for byte[9] of the 5A 4E navigation metrics frame,
 * aligned with TVS Connect v8.14.1 ManeuverUtils and verified against the
 * 2025 Apache RTR 160 2V live capture (RIGHT = 0x03).
 */
public enum ManeuverType {
    LEFT(0x00, "Turn left"),
    SHARP_LEFT(0x01, "Sharp left"),
    SLIGHT_LEFT(0x02, "Slight left"),
    RIGHT(0x03, "Turn right"),
    SHARP_RIGHT(0x04, "Sharp right"),
    SLIGHT_RIGHT(0x05, "Slight right"),
    UTURN(0x06, "Make a U-turn"),
    STRAIGHT(0x07, "Continue"),
    DESTINATION(0x08, "Arrive"),
    ROUNDABOUT(0x42, "Roundabout");

    private final int opcode;
    private final String defaultLabel;

    ManeuverType(int opcode, String defaultLabel) {
        this.opcode = opcode;
        this.defaultLabel = defaultLabel;
    }

    public int getOpcode() {
        return opcode;
    }

    public String getDefaultLabel() {
        return defaultLabel;
    }

    /**
     * Maps a Google Maps instruction string to a ManeuverType.
     * Returns null if no turn keyword is found so the caller can fall back
     * to bitmap icon classification.
     */
    public static ManeuverType fromInstructionOrNull(String instruction) {
        if (instruction == null || instruction.isEmpty()) {
            return null;
        }
        String lower = instruction.toLowerCase();
        if (lower.contains("destination") || lower.contains("arrive")) {
            return DESTINATION;
        }
        if (lower.contains("u-turn") || lower.contains("uturn") || lower.contains("make a u")) {
            return UTURN;
        }
        if (lower.contains("roundabout") || lower.contains("rotary")) {
            return ROUNDABOUT;
        }
        if (lower.contains("sharp left")) {
            return SHARP_LEFT;
        }
        if (lower.contains("sharp right")) {
            return SHARP_RIGHT;
        }
        if (lower.contains("slight left") || lower.contains("keep left") || lower.contains("bear left")) {
            return SLIGHT_LEFT;
        }
        if (lower.contains("slight right") || lower.contains("keep right") || lower.contains("bear right")) {
            return SLIGHT_RIGHT;
        }
        if (lower.contains("left")) {
            return LEFT;
        }
        if (lower.contains("right")) {
            return RIGHT;
        }
        if (lower.contains("straight") || lower.contains("continue") || lower.contains("head ")) {
            return STRAIGHT;
        }
        return null;
    }

    public static ManeuverType fromInstruction(String instruction) {
        ManeuverType match = fromInstructionOrNull(instruction);
        return match != null ? match : STRAIGHT;
    }
}
