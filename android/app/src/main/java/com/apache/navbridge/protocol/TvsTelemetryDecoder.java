package com.apache.navbridge.protocol;

/**
 * Pure Java decoder for 20-byte 5A ... FF telemetry notifications received on 0x5354.
 */
public final class TvsTelemetryDecoder {

    public static final class TelemetrySnapshot {
        public int speedKmh;
        public int rpm;
        public int fuelBars;
        public int gear;
        public double odoKm;
        public double batteryVolts;
        public int engineTempC;
        public double tripAKm;
        public double tripBKm;
        public int dteKm;
        public int lastFrameType;

        public String formatSummary() {
            return String.format(
                    "Spd: %d km/h | ODO: %.1f km | Gear: %s | Batt: %.1fV",
                    speedKmh,
                    odoKm,
                    gear == 0 ? "N" : String.valueOf(gear),
                    batteryVolts
            );
        }
    }

    private TvsTelemetryDecoder() {}

    /**
     * Decodes a raw 20-byte notification frame and updates [snapshot].
     * Returns true if the frame was a valid 5A ... FF telemetry packet.
     */
    public static boolean decodeInto(byte[] raw, TelemetrySnapshot snapshot) {
        if (raw == null || raw.length != TvsPacketEncoder.FRAME_LENGTH) {
            return false;
        }
        int b0 = raw[0] & 0xFF;
        int b1 = raw[1] & 0xFF;
        if (b0 != 0x5A || (raw[19] & 0xFF) != 0xFF) {
            return false;
        }

        int sum = b0 + b1;
        for (int i = 2; i < 18; i++) {
            sum += (raw[i] ^ TvsPacketEncoder.XOR_KEY) & 0xFF;
        }
        if (((~sum) & 0xFF) != dec(raw, 18)) {
            return false;
        }

        snapshot.lastFrameType = b1;
        switch (b1) {
            case 0x10:
                snapshot.speedKmh = dec(raw, 2);
                snapshot.odoKm = ((dec(raw, 3) << 16) | (dec(raw, 4) << 8) | dec(raw, 5)) / 10.0;
                snapshot.fuelBars = dec(raw, 6);
                snapshot.rpm = (dec(raw, 16) << 8) | dec(raw, 17);
                break;
            case 0x11:
                snapshot.gear = dec(raw, 5) & 0x0F;
                break;
            case 0x12:
                if (snapshot.tripAKm == 0.0) {
                    double t = s16(dec(raw, 8), dec(raw, 9)) / 10.0;
                    if (t > 0) snapshot.tripAKm = t;
                }
                break;
            case 0x18:
                snapshot.engineTempC = dec(raw, 8) - 40;
                snapshot.batteryVolts = dec(raw, 11) / 10.0;
                break;
            case 0x19:
                snapshot.tripAKm = Math.max(0.0, s16(dec(raw, 5), dec(raw, 6)) / 10.0);
                snapshot.tripBKm = Math.max(0.0, s16(dec(raw, 8), dec(raw, 9)) / 10.0);
                snapshot.dteKm = s16(dec(raw, 11), dec(raw, 12));
                break;
            default:
                break;
        }
        return true;
    }

    private static int dec(byte[] raw, int index) {
        return (raw[index] ^ TvsPacketEncoder.XOR_KEY) & 0xFF;
    }

    private static int s16(int hi, int lo) {
        return (short) ((hi << 8) | lo);
    }

    /**
     * Classifies current riding efficiency for the 2025 Apache RTR 160 2V:
     * - "ECO"  : cruising smoothly in 3rd-5th gear in the efficient midrange
     * - "LUG"  : high gear (>= 3) at low RPM while moving (should downshift)
     * - "HIGH" : high-revving (> 6,500 RPM)
     * - "--"   : neutral / stationary / idle
     */
    public static String evaluateEcoZone(int rpm, int gear, int speedKmh) {
        if (gear <= 0 || rpm < 1500) {
            return "--";
        }
        if (rpm > 6500) {
            return "HIGH";
        }
        if (gear >= 3 && speedKmh > 10 && rpm < 2400) {
            return "LUG";
        }
        if ((gear >= 4 && rpm >= 3000 && rpm <= 5500)
                || (gear == 3 && rpm >= 3000 && rpm <= 4800)) {
            return "ECO";
        }
        return "NORM";
    }
}
