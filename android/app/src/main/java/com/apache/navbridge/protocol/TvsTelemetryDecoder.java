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
        if ((raw[0] & 0xFF) != 0x5A || (raw[19] & 0xFF) != 0xFF) {
            return false;
        }

        int[] u = new int[20];
        u[0] = raw[0] & 0xFF;
        u[1] = raw[1] & 0xFF;
        for (int i = 2; i <= 18; i++) {
            u[i] = (raw[i] ^ TvsPacketEncoder.XOR_KEY) & 0xFF;
        }
        u[19] = raw[19] & 0xFF;

        int sum = 0;
        for (int i = 0; i < 18; i++) {
            sum += u[i];
        }
        if (((~sum) & 0xFF) != u[18]) {
            return false;
        }

        snapshot.lastFrameType = u[1];
        switch (u[1]) {
            case 0x10:
                snapshot.speedKmh = u[2];
                snapshot.odoKm = ((u[3] << 16) | (u[4] << 8) | u[5]) / 10.0;
                snapshot.fuelBars = u[6];
                snapshot.rpm = (u[16] << 8) | u[17];
                break;
            case 0x11:
                snapshot.gear = u[5] & 0x0F;
                break;
            case 0x12:
                if (snapshot.tripAKm == 0.0) {
                    double t = s16(u[8], u[9]) / 10.0;
                    if (t > 0) snapshot.tripAKm = t;
                }
                break;
            case 0x18:
                snapshot.engineTempC = u[8] - 40;
                snapshot.batteryVolts = u[11] / 10.0;
                break;
            case 0x19:
                snapshot.tripAKm = Math.max(0.0, s16(u[5], u[6]) / 10.0);
                snapshot.tripBKm = Math.max(0.0, s16(u[8], u[9]) / 10.0);
                snapshot.dteKm = s16(u[11], u[12]);
                break;
            default:
                break;
        }
        return true;
    }

    private static int s16(int hi, int lo) {
        return (short) ((hi << 8) | lo);
    }
}
